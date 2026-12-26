package com.eclipse.domain.post.file;

import com.eclipse.domain.post.entity.Post;
import com.eclipse.domain.post.repository.jpa.PostRepository;
import com.eclipse.domain.s3.service.S3AsyncService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

/** 짧은 상태 전이 TX -> 연결 반환 -> 외부 DELETE -> 짧은 결과 TX. */
@Slf4j
@Service
public class PostFileCleanup {
    public record UploadTicket(String id, String key, String url, String token) { }
    public record Claim(String id, String key, String token, Instant verifyUntil) { }

    private final JdbcTemplate jdbc;
    private final S3AsyncService storage;
    private final PostRepository posts;
    private final TransactionTemplate transaction;
    private final FileOperationPolicy policy;

    @Autowired
    public PostFileCleanup(JdbcTemplate jdbc, S3AsyncService storage, PostRepository posts,
                           PlatformTransactionManager manager, FileOperationPolicy policy) {
        this.jdbc = jdbc;
        this.storage = storage;
        this.posts = posts;
        this.transaction = new TransactionTemplate(manager);
        this.policy = policy;
        policy.validate();
    }

    public PostFileCleanup(JdbcTemplate jdbc, S3AsyncService storage, PostRepository posts, PlatformTransactionManager manager) {
        this(jdbc, storage, posts, manager, new FileOperationPolicy());
    }

    public FileOperationPolicy policy() { return policy; }

    /** 호출자의 짧은 DB TX에 참여한다. PUT은 이 TX 종료 후에만 시작한다. */
    public UploadTicket addUpload(String key, String token, Instant now) {
        requireTransaction();
        String id = UUID.randomUUID().toString();
        String url = storage.publicUrlForKey(key);
        Instant lease = now.plusMillis(policy.getUploadTimeoutMs() + policy.getUploadGraceMs());
        jdbc.update("insert into file_cleanup_task(id,object_key,url,attempts,state,next_attempt_at,owner_token,lease_until,verify_until) " +
                        "values (?,?,?,0,'UPLOADING',?,?,?,?)", id, key, url, Timestamp.from(lease), token,
                Timestamp.from(lease), Timestamp.from(lease.plusMillis(policy.getTombstoneRetentionMs())));
        return new UploadTicket(id, key, url, token);
    }

    /** 상태 확인·제거와 게시글 참조 저장은 같은 TX다. 워커가 먼저 선점하면 채택할 수 없다. */
    public void adopt(List<UploadTicket> tickets) {
        requireTransaction();
        for (UploadTicket ticket : tickets.stream().sorted(Comparator.comparing(UploadTicket::id)).toList()) {
            var rows = jdbc.queryForList("select id from file_cleanup_task where id=? and state='UPLOADING' " +
                            "and owner_token=? and lease_until>clock_timestamp() for update", ticket.id(), ticket.token());
            if (rows.isEmpty()) throw new org.springframework.dao.OptimisticLockingFailureException("업로드 소유권이 만료되거나 정리 작업으로 전환되었습니다");
            jdbc.update("delete from file_cleanup_task where id=?", ticket.id());
        }
    }

    public void retire(Post owner, Collection<String> urls) { retireTasks(owner, urls); }

    public List<String> retireTasks(Post owner, Collection<String> urls) {
        requireTransaction();
        List<String> ids = new ArrayList<>();
        for (String url : new HashSet<>(urls)) {
            Optional<String> key = storage.ownedPostKey(url, owner.getS3Id());
            if (key.isEmpty()) {
                log.warn("소유권 검증 실패로 자동 삭제 제외: postId={}", owner.getId());
                continue;
            }
            String id = UUID.randomUUID().toString();
            jdbc.update("insert into file_cleanup_task(id,object_key,url,post_id,attempts,state,next_attempt_at) " +
                    "values (?,?,?,?,0,'READY',clock_timestamp())", id, key.get(), url, owner.getId());
            ids.add(id);
        }
        return ids;
    }

    /** 모호한 커밋 실패에도 이미 채택된 티켓은 존재하지 않으므로 건드리지 않는다. */
    public void abandon(List<UploadTicket> tickets) {
        requireNoTransaction();
        try {
            transaction.executeWithoutResult(status -> {
                for (UploadTicket ticket : tickets) jdbc.update("update file_cleanup_task set state='READY',owner_token=null,lease_until=null," +
                        "next_attempt_at=clock_timestamp() where id=? and state='UPLOADING' and owner_token=?", ticket.id(), ticket.token());
            });
            tickets.forEach(ticket -> process(ticket.id()));
        } catch (Exception failure) {
            // 사전에 커밋한 UPLOADING 행이 만료 후 복구 기준으로 남는다.
            log.warn("업로드 중단 기록 실패, 만료 후 복구: type={}", failure.getClass().getSimpleName());
        }
    }

    public Claim claim(String id) {
        requireNoTransaction();
        return transaction.execute(status -> {
            var rows = jdbc.queryForList("select * from file_cleanup_task where id=? for update skip locked", id);
            if (rows.isEmpty()) return null;
            var task = rows.getFirst();
            String state = (String) task.get("state");
            Instant now = now();
            Instant lease = instant(task.get("lease_until"));
            Instant next = instant(task.get("next_attempt_at"));
            boolean eligible = "READY".equals(state) && !next.isAfter(now) ||
                    ("UPLOADING".equals(state) || "PROCESSING".equals(state)) && lease != null && !lease.isAfter(now);
            if (!eligible) return null;
            if (posts.referencesMedia((String) task.get("url"))) {
                jdbc.update("update file_cleanup_task set state='BLOCKED',owner_token=null,lease_until=null,last_error='REFERENCED' where id=?", id);
                return null;
            }
            String token = UUID.randomUUID().toString();
            jdbc.update("update file_cleanup_task set state='PROCESSING',owner_token=?,lease_until=? where id=?", token,
                    Timestamp.from(now.plusMillis(policy.getProcessingLeaseMs())), id);
            return new Claim(id, (String) task.get("object_key"), token, instant(task.get("verify_until")));
        });
    }

    public void complete(Claim claim) {
        requireNoTransaction();
        transaction.executeWithoutResult(status -> {
            Instant now = now();
            if (claim.verifyUntil() != null && claim.verifyUntil().isAfter(now)) {
                Instant next = now.plusMillis(policy.getRecheckDelayMs());
                if (next.isAfter(claim.verifyUntil())) next = claim.verifyUntil();
                jdbc.update("update file_cleanup_task set state='READY',owner_token=null,lease_until=null,next_attempt_at=? " +
                        "where id=? and state='PROCESSING' and owner_token=? and lease_until>clock_timestamp()",
                        Timestamp.from(next), claim.id(), claim.token());
            } else {
                jdbc.update("delete from file_cleanup_task where id=? and state='PROCESSING' and owner_token=? " +
                        "and lease_until>clock_timestamp()", claim.id(), claim.token());
            }
        });
    }

    public void fail(Claim claim, Throwable failure) {
        requireNoTransaction();
        transaction.executeWithoutResult(status -> {
            var rows = jdbc.queryForList("select attempts from file_cleanup_task where id=? and state='PROCESSING' " +
                    "and owner_token=? and lease_until>clock_timestamp() for update", claim.id(), claim.token());
            if (rows.isEmpty()) return;
            int attempts = ((Number) rows.getFirst().get("attempts")).intValue() + 1;
            Throwable cause = failure;
            while ((cause instanceof CompletionException || cause instanceof ExecutionException) && cause.getCause() != null) cause = cause.getCause();
            boolean blocked = cause instanceof S3Exception s3 && (s3.statusCode() == 400 || s3.statusCode() == 401 || s3.statusCode() == 403);
            long delay = Math.min(3600L, 60L * (1L << Math.min(attempts - 1, 6)));
            jdbc.update("update file_cleanup_task set state=?,attempts=?,next_attempt_at=?,last_error=?,owner_token=null,lease_until=null " +
                    "where id=? and state='PROCESSING' and owner_token=?", blocked ? "BLOCKED" : "READY", attempts,
                    Timestamp.from(now().plusSeconds(delay)), cause.getClass().getSimpleName(), claim.id(), claim.token());
        });
    }

    public void process(String id) {
        requireNoTransaction();
        Claim claim = null;
        try {
            claim = claim(id);
            if (claim == null) return;
            storage.deleteFiles(List.of(claim.key())).get(policy.getDeleteTimeoutMs(), TimeUnit.MILLISECONDS);
            complete(claim);
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            log.warn("파일 정리 실패, 작업 유지: taskId={}, type={}", id, failure.getClass().getSimpleName());
            if (claim != null) try { fail(claim, failure); }
            catch (Exception recordFailure) { log.error("정리 결과 기록 실패, 처리 lease 만료 후 복구: taskId={}", id, recordFailure); }
        }
    }

    public void recoverDue() {
        requireNoTransaction();
        List<String> ids = transaction.execute(status -> jdbc.queryForList("select id from file_cleanup_task where " +
                "(state='READY' and next_attempt_at<=clock_timestamp()) or (state in ('UPLOADING','PROCESSING') and lease_until<=clock_timestamp()) " +
                "order by next_attempt_at limit 100", String.class));
        if (ids != null) ids.forEach(this::process);
    }

    public Instant now() { return jdbc.queryForObject("select clock_timestamp()", Timestamp.class).toInstant(); }
    private static Instant instant(Object value) {
        if (value == null) return null;
        if (value instanceof Timestamp timestamp) return timestamp.toInstant();
        return ((java.time.OffsetDateTime) value).toInstant();
    }
    public static void requireNoTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive() || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("외부 파일 I/O 호출에는 상위 트랜잭션이나 빈 동기화 범위가 없어야 합니다");
        }
    }
    private static void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive() || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("파일 상태 변경에는 쓰기 트랜잭션이 필요합니다");
        }
    }

    /** 이전 helper는 게시글 참조와 함께 수행하는 새 prepare/finalize 흐름으로 대체한다. */
    @Deprecated public String prepareUpload(String key) { throw new UnsupportedOperationException("업로드 계획과 함께 등록해야 합니다"); }
    @Deprecated public void adoptUploads(List<String> ids) { throw new UnsupportedOperationException("소유권 티켓과 함께 채택해야 합니다"); }
}
