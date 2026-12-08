package com.lootfast.backend.common.email;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public interface EmailSender {
    void sendOrderNotification(String to, UUID notificationId, String title, String message);

    void sendSignupOtp(String to, String otp);

    void sendPasswordResetOtp(String to, String otp);

    void sendMatchingDeal(
            String to,
            UUID notificationId,
            String dealName,
            String storeName,
            BigDecimal originalPrice,
            BigDecimal discountedPrice
    );

    /**
     * Gửi mật khẩu tạm cho tài khoản nhân viên mới, đồng bộ và chỉ một lần.
     *
     * <p>{@code to} là hộp thư nhận (email cá nhân của nhân viên); {@code loginEmail} là email đăng
     * nhập {@code @lootfast.id.vn} ghi trong thư.
     *
     * <p>Mật khẩu chỉ đi qua bộ nhớ tới nhà cung cấp mail: không đưa vào outbox, không ghi log.
     * Nếu gửi thất bại, admin dùng chức năng gửi lại để cấp mật khẩu tạm mới.
     *
     * @return {@code true} nếu nhà cung cấp mail đã nhận thư
     */
    boolean sendStaffTemporaryPassword(
            String to, String loginEmail, String fullName, String temporaryPassword, Instant expiresAt);
}
