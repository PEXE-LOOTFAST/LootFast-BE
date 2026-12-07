-- Audit log của nhân viên: mọi request STAFF gửi tới API back-office (kể cả bị từ chối) và các
-- thao tác admin quản lý nhân viên. Chỉ thêm, không sửa, không xóa; giữ nguyên khi vô hiệu hóa
-- nhân viên.
CREATE TABLE staff_audit_log (
    id UUID PRIMARY KEY,
    actor_user_id BIGINT NOT NULL REFERENCES users(id),
    actor_role VARCHAR(16) NOT NULL,
    http_method VARCHAR(8) NOT NULL,
    route VARCHAR(255) NOT NULL,
    target_id VARCHAR(64),
    response_status INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_staff_audit_log_actor ON staff_audit_log (actor_user_id, created_at DESC);
CREATE INDEX idx_staff_audit_log_created ON staff_audit_log (created_at DESC);

CREATE FUNCTION forbid_staff_audit_log_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'staff_audit_log is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_staff_audit_log_append_only
    BEFORE UPDATE OR DELETE ON staff_audit_log
    FOR EACH ROW EXECUTE FUNCTION forbid_staff_audit_log_change();
