package com.lootfast.backend.security;

import com.lootfast.backend.common.exception.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Chặn mọi API của tài khoản đang dùng mật khẩu tạm, trừ đổi mật khẩu.
 *
 * <p>Access token cấp cho tài khoản này mang claim {@value #CLAIM}. Claim không thể bị giữ lại sau
 * khi đổi mật khẩu: đổi mật khẩu tăng {@code authentication_version}, nên {@link
 * AccountJwtValidator} từ chối mọi token cũ. Ngược lại, validator cũng từ chối token thiếu claim
 * khi database ghi nhận tài khoản vẫn phải đổi mật khẩu.
 *
 * <p>Filter chạy sau khi Spring Security đã xác thực bearer token; không phải {@code @Component}
 * để không bị đăng ký lần nữa ngoài security filter chain.
 */
public class PasswordChangeGate extends OncePerRequestFilter {
  public static final String CLAIM = "pwd_change_required";
  public static final String CHANGE_PASSWORD_PATH = "/api/v1/auth/password/change";

  private final ApiSecurityErrorHandler errors;

  public PasswordChangeGate(ApiSecurityErrorHandler errors) {
    this.errors = errors;
  }

  public static boolean requiresChange(Jwt jwt) {
    return Boolean.TRUE.equals(jwt.getClaimAsBoolean(CLAIM));
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication instanceof JwtAuthenticationToken token
        && requiresChange(token.getToken())
        && !isChangePassword(request)) {
      errors.write(
          response,
          ErrorCode.PASSWORD_CHANGE_REQUIRED,
          "Change the temporary password before using other features");
      return;
    }
    chain.doFilter(request, response);
  }

  private static boolean isChangePassword(HttpServletRequest request) {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    return HttpMethod.POST.matches(request.getMethod()) && CHANGE_PASSWORD_PATH.equals(path);
  }
}
