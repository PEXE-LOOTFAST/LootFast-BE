package com.lootfast.backend.auth.otp;

public interface OtpStore {

    void saveOtp(OtpPurpose purpose, String email, String otpHash);

    boolean saveInitialOtpIfAllowed(OtpPurpose purpose, String email, String otpHash);

    OtpCheckResult checkOtp(OtpPurpose purpose, String email, String otpHash, int maxAttempts);

    ResendPermit reserveResend(OtpPurpose purpose, String email, int maxResends);

    void deleteOtp(OtpPurpose purpose, String email);

    // Các overload dưới đây giữ hành vi cũ cho luồng đăng ký.

    default void saveOtp(String email, String otpHash) {
        saveOtp(OtpPurpose.SIGNUP, email, otpHash);
    }

    default boolean saveInitialOtpIfAllowed(String email, String otpHash) {
        return saveInitialOtpIfAllowed(OtpPurpose.SIGNUP, email, otpHash);
    }

    default OtpCheckResult checkOtp(String email, String otpHash, int maxAttempts) {
        return checkOtp(OtpPurpose.SIGNUP, email, otpHash, maxAttempts);
    }

    default ResendPermit reserveResend(String email, int maxResends) {
        return reserveResend(OtpPurpose.SIGNUP, email, maxResends);
    }

    default void deleteOtp(String email) {
        deleteOtp(OtpPurpose.SIGNUP, email);
    }
}
