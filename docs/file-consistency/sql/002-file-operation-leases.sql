-- 기존 서비스와 워커를 모두 중지하고 진행 중 요청 종료를 확인한 뒤 적용한다.
-- 구버전 READY 업로드 저널과 신버전 PROCESSING은 rolling 공존에 안전하지 않다.
BEGIN;
ALTER TABLE file_cleanup_task ADD COLUMN IF NOT EXISTS owner_token VARCHAR(36);
ALTER TABLE file_cleanup_task ADD COLUMN IF NOT EXISTS lease_until TIMESTAMP WITH TIME ZONE;
ALTER TABLE file_cleanup_task ADD COLUMN IF NOT EXISTS verify_until TIMESTAMP WITH TIME ZONE;
-- 구버전 업로드 복구 저널에도 늦은 PUT 재확인 기간을 부여한다. READY/BLOCKED 자체는 보존한다.
UPDATE file_cleanup_task SET verify_until = CURRENT_TIMESTAMP + INTERVAL '1 hour'
WHERE state = 'READY' AND post_id IS NULL AND verify_until IS NULL;
CREATE INDEX IF NOT EXISTS idx_file_cleanup_lease ON file_cleanup_task(state, lease_until);
ALTER TABLE file_cleanup_task DROP CONSTRAINT IF EXISTS ck_file_operation_state;
ALTER TABLE file_cleanup_task ADD CONSTRAINT ck_file_operation_state CHECK (
    state IN ('UPLOADING','READY','PROCESSING','BLOCKED') AND
    (state NOT IN ('UPLOADING','PROCESSING') OR (owner_token IS NOT NULL AND lease_until IS NOT NULL))
);
COMMIT;
