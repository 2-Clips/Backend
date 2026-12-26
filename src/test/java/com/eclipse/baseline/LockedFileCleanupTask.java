package com.eclipse.baseline;

import jakarta.persistence.*;
import java.time.Instant;

/** 스키마 매핑. 작업 전이는 JdbcTemplate으로 같은 DataSource의 트랜잭션에 참여한다. */
@Entity
@Table(name = "file_cleanup_task", indexes = @Index(name = "idx_file_cleanup_due", columnList = "state,next_attempt_at"))
public class LockedFileCleanupTask {
    @Id @Column(length = 36) private String id;
    @Column(name = "object_key", nullable = false, length = 1024) private String objectKey;
    @Column(nullable = false, length = 2048) private String url;
    @Column(name = "post_id") private Long postId;
    @Column(nullable = false) private int attempts;
    @Column(nullable = false, length = 16) private String state;
    @Column(name = "next_attempt_at", nullable = false) private Instant nextAttemptAt;
    @Column(name = "last_error", length = 200) private String lastError;
    protected LockedFileCleanupTask() { }
}
