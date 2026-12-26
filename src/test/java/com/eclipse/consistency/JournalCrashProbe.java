package com.eclipse.consistency;
import com.eclipse.baseline.LockedPostServiceImpl;
import com.eclipse.baseline.LockedPostFileCleanup;

import com.eclipse.domain.post.file.PostFileCleanup;
import com.eclipse.domain.post.entity.Post;
import com.eclipse.domain.post.repository.jpa.PostRepository;
import com.eclipse.domain.s3.service.S3AsyncService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static org.mockito.Mockito.*;

/** 별도 JVM을 실제 비정상 종료한다. 파일 저장소는 임시 디렉터리, DB는 임시 H2 파일이다. */
public class JournalCrashProbe {
    public static void main(String[] args) throws Exception {
        var ds = new DriverManagerDataSource("jdbc:h2:file:" + args[0] + ";DB_CLOSE_ON_EXIT=FALSE;WRITE_DELAY=0", "sa", "");
        var jdbc = new JdbcTemplate(ds);
        jdbc.execute("create table if not exists file_cleanup_task(id varchar(36) primary key, object_key varchar(1024) not null, url varchar(2048) not null, post_id bigint, attempts int not null, state varchar(16) not null, next_attempt_at timestamp not null, last_error varchar(200))");
        jdbc.execute("create table if not exists refs(url varchar(2048))");
        Path store = Path.of(args[1]);
        var storage = mock(S3AsyncService.class);
        when(storage.publicUrlForKey(anyString())).thenAnswer(inv -> "https://test.s3.amazonaws.com/" + inv.getArgument(0));
        when(storage.ownedPostKey(anyString(), anyString())).thenAnswer(inv -> Optional.of(((String) inv.getArgument(0)).substring("https://test.s3.amazonaws.com/".length())));
        when(storage.deleteFiles(anyList())).thenAnswer(inv -> {
            for (String key : (List<String>) inv.getArgument(0)) Files.deleteIfExists(store.resolve(key));
            return CompletableFuture.completedFuture(null);
        });
        var manager = new DataSourceTransactionManager(ds);
        var cleanup = new LockedPostFileCleanup(jdbc, storage, mock(PostRepository.class), manager);
        String key = "post_images/owner/" + UUID.randomUUID();
        String url = storage.publicUrlForKey(key);
        if (args[2].equals("recover")) { cleanup.recoverDue(); return; }
        if (args[2].equals("upload")) {
            new TransactionTemplate(manager).executeWithoutResult(status -> {
                cleanup.prepareUpload(key);
                write(store.resolve(key));
                System.out.println("HALT after PUT, before DB commit"); System.out.flush();
                Runtime.getRuntime().halt(23);
            });
        } else {
            write(store.resolve(key));
            jdbc.update("insert into refs values (?)", url);
            new TransactionTemplate(manager).executeWithoutResult(status -> {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCommit() {
                        System.out.println("HALT after DB commit, before cleanup callback"); System.out.flush();
                        Runtime.getRuntime().halt(24);
                    }
                });
                cleanup.retire(Post.builder().id(10L).s3Id("owner").build(), List.of(url));
                jdbc.update("delete from refs");
            });
        }
    }
    private static void write(Path file) {
        try { Files.createDirectories(file.getParent()); Files.write(file, new byte[]{1}); }
        catch (java.io.IOException failure) { throw new RuntimeException(failure); }
    }
}
