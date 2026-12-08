package com.lootfast.backend.staff.audit;

import com.lootfast.backend.security.PasswordChangeGate;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Ghi audit log cho thao tác của nhân viên.
 *
 * <ul>
 *   <li>STAFF: mọi request tới {@code /api/v1/admin/**} (đọc lẫn ghi, kể cả bị từ chối) và đổi mật
 *       khẩu.
 *   <li>ADMIN: các thao tác ghi lên {@code /api/v1/admin/staff/**} (tạo, gửi lại mật khẩu tạm, vô
 *       hiệu hóa nhân viên).
 * </ul>
 *
 * <p>Filter nằm trong security chain, sau khi xác thực bearer và trước {@code
 * ExceptionTranslationFilter}, nên thấy cả các request bị từ chối 403. Log ghi route mẫu (ví dụ
 * {@code /api/v1/admin/tickets/{ticketId}/escalate}), id đối tượng và mã phản hồi; không ghi
 * body, nên không chứa mật khẩu hay nội dung người dùng. Chi tiết nghiệp vụ (lý do, kết quả) nằm ở
 * lịch sử của từng đối tượng như {@code ticket_events}.
 *
 * <p>Giới hạn: log được ghi sau khi request xong, ngoài transaction nghiệp vụ. Nếu ghi log lỗi
 * (database gián đoạn), thao tác vẫn đã xảy ra và lỗi được ghi ở mức ERROR.
 */
public class StaffAuditFilter extends OncePerRequestFilter {
  private static final Logger log = LoggerFactory.getLogger(StaffAuditFilter.class);
  private static final String ADMIN_PREFIX = "/api/v1/admin/";
  private static final String STAFF_MANAGEMENT_PREFIX = "/api/v1/admin/staff";

  private final JdbcTemplate jdbc;
  private final Clock clock;

  public StaffAuditFilter(JdbcTemplate jdbc, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String actorRole = auditedRole(request);
    if (actorRole == null) {
      chain.doFilter(request, response);
      return;
    }
    try {
      chain.doFilter(request, response);
    } finally {
      record(request, response, actorRole);
    }
  }

  /** Role được ghi log cho request này, hoặc null nếu không cần ghi. */
  private static String auditedRole(HttpServletRequest request) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (!(authentication instanceof JwtAuthenticationToken token)) return null;
    List<String> roles = token.getToken().getClaimAsStringList("roles");
    if (roles == null) return null;
    String path = path(request);
    if (roles.contains("STAFF")
        && (path.startsWith(ADMIN_PREFIX) || path.equals(PasswordChangeGate.CHANGE_PASSWORD_PATH))) {
      return "STAFF";
    }
    if (roles.contains("ADMIN")
        && path.startsWith(STAFF_MANAGEMENT_PREFIX)
        && !HttpMethod.GET.matches(request.getMethod())) {
      return "ADMIN";
    }
    return null;
  }

  private void record(HttpServletRequest request, HttpServletResponse response, String actorRole) {
    try {
      JwtAuthenticationToken token =
          (JwtAuthenticationToken) SecurityContextHolder.getContext().getAuthentication();
      Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
      String route = truncate(pattern instanceof String p ? p : path(request), 255);
      jdbc.update(
          """
          insert into staff_audit_log
            (id, actor_user_id, actor_role, http_method, route, target_id, response_status, created_at)
          values (?, ?, ?, ?, ?, ?, ?, ?)
          """,
          UUID.randomUUID(),
          Long.valueOf(token.getToken().getSubject()),
          actorRole,
          truncate(request.getMethod(), 8),
          route,
          targetId(request),
          response.getStatus(),
          Timestamp.from(clock.instant()));
    } catch (RuntimeException exception) {
      log.error(
          "Could not write staff audit log for {} {}",
          request.getMethod(),
          sanitize(path(request)),
          exception);
    }
  }

  /** Giá trị biến đường dẫn đầu tiên (ticketId, applicationId, ...), nếu có. */
  @SuppressWarnings("unchecked")
  private static String targetId(HttpServletRequest request) {
    Object variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
    if (variables instanceof Map<?, ?> map && !map.isEmpty()) {
      Object first = ((Map<String, String>) map).values().iterator().next();
      return first == null ? null : truncate(first.toString(), 64);
    }
    return null;
  }

  private static String path(HttpServletRequest request) {
    return request.getRequestURI().substring(request.getContextPath().length());
  }

  private static String truncate(String value, int max) {
    return value.length() <= max ? value : value.substring(0, max);
  }

  private static String sanitize(String value) {
    return value.replace('\r', '_').replace('\n', '_');
  }
}
