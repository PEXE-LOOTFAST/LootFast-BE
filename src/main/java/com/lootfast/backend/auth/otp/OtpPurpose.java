package com.lootfast.backend.auth.otp;

/**
 * Mục đích của một OTP. Mỗi mục đích có không gian key Redis riêng, nên OTP đăng ký không thể
 * dùng để xác nhận xóa tài khoản và ngược lại; giới hạn gửi lại cũng được đếm riêng.
 */
public enum OtpPurpose {
    // Giữ nguyên key đã dùng trước khi có purpose để OTP đang chờ không bị mất khi deploy.
    SIGNUP("otp:register:", "otp:resend:cooldown:", "otp:resend:count:"),
    ACCOUNT_DELETION(
            "otp:account-deletion:",
            "otp:account-deletion:cooldown:",
            "otp:account-deletion:count:"
    );

    private final String otpPrefix;
    private final String cooldownPrefix;
    private final String resendCountPrefix;

    OtpPurpose(String otpPrefix, String cooldownPrefix, String resendCountPrefix) {
        this.otpPrefix = otpPrefix;
        this.cooldownPrefix = cooldownPrefix;
        this.resendCountPrefix = resendCountPrefix;
    }

    String otpKey(String email) {
        return otpPrefix + email;
    }

    String cooldownKey(String email) {
        return cooldownPrefix + email;
    }

    String resendCountKey(String email) {
        return resendCountPrefix + email;
    }
}
