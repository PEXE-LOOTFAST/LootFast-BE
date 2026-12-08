-- Email cá nhân nhận thư mời và mật khẩu tạm của nhân viên. Miền lootfast.id.vn không có hộp
-- thư thật (chỉ chuyển tiếp qua Cloudflare cho địa chỉ đã khai báo), nên thư gửi tới email đăng
-- nhập của nhân viên thường không tới. NULL: tài khoản tạo trước khi có cột này, gửi về email đăng
-- nhập như cũ.
ALTER TABLE staff_accounts
    ADD COLUMN invitation_email VARCHAR(254);
