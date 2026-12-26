package com.eclipse.domain.post.file;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Slf4j
@Configuration
@EnableScheduling
@RequiredArgsConstructor
public class FileCleanupWorker {
    private final PostFileCleanup cleanup;

    @Scheduled(fixedDelayString = "${post.files.cleanup-delay-ms:60000}", initialDelayString = "${post.files.cleanup-delay-ms:60000}")
    public void recover() {
        try { cleanup.recoverDue(); }
        catch (Exception failure) { log.error("파일 정리 작업 조회 실패", failure); }
    }
}
