package com.eclipse.domain.post.file;

import jakarta.persistence.*;
import java.time.Instant;

/** 스키마 매핑. 작업 전이는 JdbcTemplate으로 같은 DataSource의 트랜잭션에 참여한다. */
@org.hibernate.annotations.Check(constraints = "state in ('UPLOADING','READY','PROCESSING','BLOCKED') and (state not in ('UPLOADING','PROCESSING') or (owner_token is not null and lease_until is not null))")
@Entity
@Table(name = "file_cleanup_task", indexes = { @Index(name = "idx_file_cleanup_due", columnList = "state,next_attempt_at"), @Index(name = "idx_file_cleanup_lease", columnList = "state,lease_until") })
public class FileCleanupTask {
    @Id @Column(length = 36) private String id;
    @Column(name = "object_key", nullable = false, length = 1024) private String objectKey;
    @Column(nullable = false, length = 2048) private String url;
    @Column(name = "post_id") private Long postId;
    @Column(nullable = false) private int attempts;
    @Column(nullable = false, length = 16) private String state;
    @Column(name = "next_attempt_at", nullable = false) private Instant nextAttemptAt;
    @Column(name = "last_error", length = 200) private String lastError;
    @Column(name = "owner_token", length = 36) private String ownerToken;
    @Column(name = "lease_until") private Instant leaseUntil;
    @Column(name = "verify_until") private Instant verifyUntil;
    protected FileCleanupTask() { }
}
