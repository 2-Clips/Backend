package com.eclipse.baseline;
import com.eclipse.domain.post.file.PostFileCleanup;

import com.eclipse.domain.post.entity.Post;
import com.eclipse.domain.post.repository.jpa.PostRepository;
import com.eclipse.domain.s3.service.S3AsyncService;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.*;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletionException;

/** UUID 키를 재사용하지 않는 게시글 이미지 전용 정리 저널. */


public class LockedPostFileCleanup extends PostFileCleanup {
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(LockedPostFileCleanup.class);
    private final JdbcTemplate jdbc;
    private final S3AsyncService storage;
    private final PostRepository posts;
    private final TransactionTemplate isolated;

    public LockedPostFileCleanup(JdbcTemplate jdbc, S3AsyncService storage, PostRepository posts,
                           PlatformTransactionManager transactionManager) {
        super(jdbc, storage, posts, transactionManager);
        this.jdbc = jdbc;
        this.storage = storage;
        this.posts = posts;
        this.isolated = new TransactionTemplate(transactionManager);
        this.isolated.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public String prepareUpload(String key) {
        requireWriteTransaction();
        String id = UUID.randomUUID().toString();
        isolated.executeWithoutResult(status -> insert(id, key, storage.publicUrlForKey(key), null));
        // 워커가 먼저 처리했다면 PUT을 시작하지 않는다. 이후에는 본 TX가 행 잠금을 보유한다.
        if (lock(id).isEmpty()) throw new IllegalStateException("업로드 정리 의도가 이미 처리되었습니다");
        onCompletion(id);
        return id;
    }

    public void adoptUploads(List<String> taskIds) {
        requireWriteTransaction();
        for (String id : taskIds) jdbc.update("delete from file_cleanup_task where id = ?", id);
    }

    public void retire(Post owner, Collection<String> urls) {
        requireWriteTransaction();
        if (owner.getS3Id() == null || owner.getS3Id().isBlank()) {
            if (!urls.isEmpty()) log.warn("파일 소유 식별자 없음: postId={}", owner.getId());
            return;
        }
        for (String url : new HashSet<>(urls)) {
            Optional<String> key = storage.ownedPostKey(url, owner.getS3Id());
            if (key.isEmpty()) {
                log.warn("소유권 검증 실패로 자동 삭제 제외: postId={}", owner.getId());
                continue;
            }
            String id = UUID.randomUUID().toString();
            insert(id, key.get(), url, owner.getId());
            onCompletion(id);
        }
    }

    private void insert(String id, String key, String url, Long postId) {
        jdbc.update("insert into file_cleanup_task (id, object_key, url, post_id, attempts, state, next_attempt_at) values (?, ?, ?, ?, 0, 'READY', ?)",
                id, key, url, postId, Timestamp.from(Instant.now()));
    }

    private List<Map<String, Object>> lock(String id) {
        return jdbc.queryForList("select * from file_cleanup_task where id = ? for update", id);
    }

    private void onCompletion(String id) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) {
                if (status != STATUS_UNKNOWN) process(id);
            }
        });
    }

    /** 커밋 결과를 파일 삭제 실패로 덮어쓰지 않는다. 실패 기록도 실패하면 원래 행을 보존한다. */
    public void process(String id) {
        try {
            isolated.executeWithoutResult(status -> {
                // 실행 중 업로드나 다른 워커가 보유한 행은 다음 주기에 처리한다.
                var rows = jdbc.queryForList("select * from file_cleanup_task where id = ? for update skip locked", id);
                if (rows.isEmpty()) return;
                var task = rows.getFirst();
                if (!"READY".equals(task.get("state"))) return;
                String url = (String) task.get("url");
                Number postId = (Number) task.get("post_id");
                if (postId != null && posts.findById(postId.longValue())
                        .map(post -> post.getMediaItems().contains(url)).orElse(false)) {
                    jdbc.update("update file_cleanup_task set next_attempt_at = ? where id = ?",
                            Timestamp.from(Instant.now().plusSeconds(3600)), id);
                    return;
                }
                storage.deleteFiles(List.of((String) task.get("object_key"))).join();
                jdbc.update("delete from file_cleanup_task where id = ?", id);
            });
        } catch (Exception failure) {
            log.warn("파일 정리 실패, 작업 유지: taskId={}, type={}", id, failure.getClass().getSimpleName());
            try {
                isolated.executeWithoutResult(status -> {
                    var rows = lock(id);
                    if (rows.isEmpty()) return;
                    int attempts = ((Number) rows.getFirst().get("attempts")).intValue() + 1;
                    Throwable cause = failure;
                    while (cause instanceof CompletionException && cause.getCause() != null) cause = cause.getCause();
                    boolean blocked = cause instanceof S3Exception s3 &&
                            (s3.statusCode() == 400 || s3.statusCode() == 401 || s3.statusCode() == 403);
                    long delay = Math.min(3600L, 60L * (1L << Math.min(attempts - 1, 6)));
                    jdbc.update("update file_cleanup_task set attempts = ?, state = ?, next_attempt_at = ?, last_error = ? where id = ?",
                            attempts, blocked ? "BLOCKED" : "READY", Timestamp.from(Instant.now().plusSeconds(delay)),
                            cause.getClass().getSimpleName(), id);
                });
            } catch (Exception recordFailure) {
                log.error("정리 실패 기록 불가, 기존 작업으로 후속 복구: taskId={}", id, recordFailure);
            }
        }
    }

    public void recoverDue() {
        List<String> ids = jdbc.queryForList("select id from file_cleanup_task where state = 'READY' and next_attempt_at <= ? order by next_attempt_at limit 100",
                String.class, Timestamp.from(Instant.now()));
        ids.forEach(this::process);
    }

    private void requireWriteTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive() ||
                TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("파일 변경은 쓰기 트랜잭션이 필요합니다");
        }
    }
}
