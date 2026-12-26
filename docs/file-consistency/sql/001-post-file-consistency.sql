-- 기존 PostgreSQL 스키마에 적용하기 위한 검토용 SQL. 이번 작업에서는 운영 DB에 실행하지 않았다.
-- 애플리케이션을 중지하고 백업/스키마를 검토한 뒤 적용한다.
BEGIN;
ALTER TABLE post ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;
UPDATE post SET version = 0 WHERE version IS NULL;
ALTER TABLE post ALTER COLUMN version SET DEFAULT 0;
ALTER TABLE post ALTER COLUMN version SET NOT NULL;
CREATE TABLE IF NOT EXISTS file_cleanup_task (
    id VARCHAR(36) PRIMARY KEY,
    object_key VARCHAR(1024) NOT NULL,
    url VARCHAR(2048) NOT NULL,
    post_id BIGINT,
    attempts INTEGER NOT NULL DEFAULT 0,
    state VARCHAR(16) NOT NULL,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
    last_error VARCHAR(200)
);
CREATE INDEX IF NOT EXISTS idx_file_cleanup_due ON file_cleanup_task(state, next_attempt_at);
COMMIT;
-- post_id는 의도적으로 FK가 아니다. 게시글 삭제 이후에도 정리 작업은 남아야 한다.
-- 재시작 복구를 위해 spring.jpa.hibernate.ddl-auto=create/create-drop을 사용하지 않는다.
