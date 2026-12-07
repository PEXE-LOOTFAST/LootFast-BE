-- Mật khẩu tạm: người dùng phải đổi mật khẩu trước khi dùng API khác; hết hạn sau 72 giờ.
ALTER TABLE users
    ADD COLUMN password_change_required BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN password_expires_at TIMESTAMPTZ;

-- Hồ sơ nhân viên (role STAFF) do admin tạo. linked_user_id là tài khoản cá nhân của nhân viên
-- trên LootFast (nếu có); nhân viên không được xử lý ticket hoặc đơn của tài khoản đó.
CREATE TABLE staff_accounts (
    user_id BIGINT PRIMARY KEY REFERENCES users(id),
    linked_user_id BIGINT REFERENCES users(id),
    created_by BIGINT NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL,
    temporary_password_issued_at TIMESTAMPTZ,
    CONSTRAINT uk_staff_accounts_linked_user UNIQUE (linked_user_id),
    CONSTRAINT ck_staff_accounts_not_self_linked CHECK (linked_user_id IS NULL OR linked_user_id <> user_id)
);
