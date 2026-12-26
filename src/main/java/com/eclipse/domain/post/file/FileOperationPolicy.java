package com.eclipse.domain.post.file;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 전체 업로드 대기에는 단일 시간 예산을 적용한다. 만료 뒤에는 채택할 수 없다. */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "post.files")
public class FileOperationPolicy {
    private long uploadTimeoutMs = 120_000;
    private long uploadGraceMs = 30_000;
    private long deleteTimeoutMs = 30_000;
    private long processingLeaseMs = 90_000;
    private long recheckDelayMs = 300_000;
    private long tombstoneRetentionMs = 3_600_000;

    public void validate() {
        if (uploadTimeoutMs <= 0 || uploadGraceMs <= 0 || deleteTimeoutMs <= 0 ||
                processingLeaseMs <= deleteTimeoutMs || recheckDelayMs <= 0 || tombstoneRetentionMs < recheckDelayMs) {
            throw new IllegalArgumentException("파일 시간 예산과 lease/재확인 정책이 올바르지 않습니다");
        }
    }
}
