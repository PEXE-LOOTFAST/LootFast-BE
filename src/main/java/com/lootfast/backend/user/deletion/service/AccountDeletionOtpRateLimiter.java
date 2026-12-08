package com.lootfast.backend.user.deletion.service;

import java.time.Duration;
import java.util.List;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/**
 * Giới hạn số yêu cầu OTP xóa tài khoản theo IP (giới hạn theo email nằm trong OtpService). Đếm
 * trong Redis để đúng khi chạy nhiều instance.
 */
@Component
public class AccountDeletionOtpRateLimiter {

    static final int MAX_REQUESTS_PER_IP = 10;
    static final Duration WINDOW = Duration.ofHours(1);
    private static final String KEY_PREFIX = "rate:account-deletion-otp:ip:";
    private static final DefaultRedisScript<Long> INCREMENT = new DefaultRedisScript<>("""
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
                redis.call('EXPIRE', KEYS[1], ARGV[1])
            end
            return current
            """, Long.class);

    private final StringRedisTemplate redis;

    public AccountDeletionOtpRateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** False khi vượt giới hạn hoặc Redis lỗi (không thể cấp OTP khi Redis lỗi). */
    public boolean tryAcquire(String ip) {
        try {
            Long count = redis.execute(INCREMENT, List.of(KEY_PREFIX + (ip == null ? "unknown" : ip)),
                    String.valueOf(WINDOW.toSeconds()));
            return count != null && count <= MAX_REQUESTS_PER_IP;
        } catch (DataAccessException exception) {
            return false;
        }
    }
}
