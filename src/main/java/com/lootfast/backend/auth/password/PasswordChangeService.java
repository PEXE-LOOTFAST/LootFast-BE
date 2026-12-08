package com.lootfast.backend.auth.password;

import com.lootfast.backend.auth.dto.PasswordChangeRequest;
import com.lootfast.backend.auth.dto.SigninResponse;
import com.lootfast.backend.auth.service.JwtService;
import com.lootfast.backend.auth.session.AuthSessionRepository;
import com.lootfast.backend.auth.session.AuthSessionService;
import com.lootfast.backend.common.exception.ApiException;
import com.lootfast.backend.common.exception.ErrorCode;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.repository.UserRepository;
import java.time.Clock;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Người dùng đã đăng nhập tự đổi mật khẩu; với nhân viên đây là bước bắt buộc sau mật khẩu tạm.
 *
 * <p>Sau khi đổi, mọi phiên và access token cũ mất hiệu lực (kể cả token mang trạng thái "phải đổi
 * mật khẩu"), rồi cấp ngay cặp token mới để người dùng tiếp tục làm việc.
 */
@Service
public class PasswordChangeService {
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AuthSessionRepository sessionRepository;
    private final AuthSessionService sessions;
    private final JwtService jwtService;
    private final Clock clock;

    public PasswordChangeService(
            UserRepository users,
            PasswordEncoder passwordEncoder,
            AuthSessionRepository sessionRepository,
            AuthSessionService sessions,
            JwtService jwtService,
            Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.sessionRepository = sessionRepository;
        this.sessions = sessions;
        this.jwtService = jwtService;
        this.clock = clock;
    }

    @Transactional
    public SigninResponse change(Long userId, PasswordChangeRequest request) {
        if (!request.newPassword().equals(request.confirmPassword())) {
            throw new ApiException(ErrorCode.PASSWORD_MISMATCH, "Password confirmation does not match");
        }
        // Khóa user trước session, cùng thứ tự với đăng nhập và khóa tài khoản.
        User user = users.findByIdForUpdate(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.USER_NOT_FOUND, "User is unavailable"));
        if (user.getPasswordHash() == null) {
            throw new ApiException(ErrorCode.PASSWORD_NOT_SET, "Account has no password to change");
        }
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new ApiException(ErrorCode.CURRENT_PASSWORD_INCORRECT, "Current password is incorrect");
        }
        if (request.newPassword().equals(request.currentPassword())) {
            throw new ApiException(ErrorCode.PASSWORD_UNCHANGED, "New password must differ from the current one");
        }

        user.changePassword(passwordEncoder.encode(request.newPassword()));
        user.invalidateIssuedTokens();
        users.flush();
        sessionRepository.revokeActiveSessions(user.getId(), clock.instant());

        JwtService.IssuedToken token = jwtService.issueAccessToken(user);
        AuthSessionService.IssuedSession session = sessions.createSession(user);
        return new SigninResponse(
                token.value(),
                session.refreshToken(),
                "Bearer",
                token.expiresInSeconds(),
                session.expiresInSeconds(),
                user.getFirstName(),
                user.getLastName(),
                user.getEmail(),
                user.getRole(),
                user.getRoles(),
                user.isPasswordChangeRequired());
    }
}
