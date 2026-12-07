-- Audit duyệt/từ chối xóa tài khoản dùng chung bảng audit thao tác admin trên tài khoản (V33).
ALTER TABLE account_admin_audit ALTER COLUMN action TYPE VARCHAR(32);
ALTER TABLE account_admin_audit DROP CONSTRAINT IF EXISTS account_admin_audit_action_check;
ALTER TABLE account_admin_audit ADD CONSTRAINT ck_account_admin_audit_action
    CHECK (action IN ('LOCK', 'UNLOCK', 'DELETION_APPROVED', 'DELETION_REJECTED'));
