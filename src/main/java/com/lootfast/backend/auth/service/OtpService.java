package com.lootfast.backend.auth.service;

import com.lootfast.backend.auth.otp.OtpPurpose;

import java.util.Optional;

public interface OtpService {

    void sendSignupOtp(String email);

    void verifyOtp(String email, String otp);

    void resendOtp(String email);

    /**
     * Cấp OTP cho một mục đích ngoài đăng ký. Áp dụng giãn cách 60 giây và tối đa 3 mã trong
     * 15 phút cho mỗi email. Trả về mã gốc để caller gửi mail (ví dụ qua outbox); rỗng khi bị
     * giới hạn tần suất. Caller chịu trách nhiệm chỉ gọi cho tài khoản hợp lệ.
     */
    Optional<String> issueOtp(OtpPurpose purpose, String email);

    /**
     * Kiểm tra và tiêu thụ OTP. Mã sai, hết hạn hoặc đã hết lượt thử đều ném {@code OTP_INVALID}
     * để không phân biệt được trường hợp nào.
     */
    void consumeOtp(OtpPurpose purpose, String email, String otp);
}
