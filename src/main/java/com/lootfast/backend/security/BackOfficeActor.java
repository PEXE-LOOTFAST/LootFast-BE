package com.lootfast.backend.security;

import com.lootfast.backend.common.exception.ApiException;
import com.lootfast.backend.common.exception.ErrorCode;
import com.lootfast.backend.user.entity.User;
import java.util.EnumSet;
import java.util.Set;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

/**
 * Người đang thao tác ở back-office (ADMIN hoặc STAFF): id người dùng và tập permission của họ.
 *
 * <p>Service nhận đối tượng này thay vì đọc role, để mọi quyết định "ai được làm gì" đều đi qua
 * {@link Permission}. Permission được suy ra từ role phía server trong {@link JwtRoleConverter}.
 */
public record BackOfficeActor(Long userId, Set<Permission> permissions) {

  public BackOfficeActor {
    permissions = permissions.isEmpty() ? EnumSet.noneOf(Permission.class) : EnumSet.copyOf(permissions);
  }

  public static BackOfficeActor of(Authentication authentication) {
    Long userId;
    try {
      userId = Long.valueOf(subject(authentication));
    } catch (NumberFormatException | NullPointerException exception) {
      throw new ApiException(ErrorCode.USER_NOT_FOUND, "User is unavailable");
    }
    EnumSet<Permission> granted = EnumSet.noneOf(Permission.class);
    for (GrantedAuthority authority : authentication.getAuthorities()) {
      String name = authority.getAuthority();
      if (name != null && name.startsWith(Permission.AUTHORITY_PREFIX)) {
        try {
          granted.add(Permission.valueOf(name.substring(Permission.AUTHORITY_PREFIX.length())));
        } catch (IllegalArgumentException ignored) {
          // Authority lạ không cấp thêm quyền nào.
        }
      }
    }
    return new BackOfficeActor(userId, granted);
  }

  /** Dùng trong job nội bộ và test: quyền suy ra trực tiếp từ role đang lưu. */
  public static BackOfficeActor of(User user) {
    return new BackOfficeActor(user.getId(), RolePermissions.of(user.getRoles()));
  }

  public boolean can(Permission permission) {
    return permissions.contains(permission);
  }

  private static String subject(Authentication authentication) {
    if (authentication.getPrincipal() instanceof org.springframework.security.oauth2.jwt.Jwt jwt) {
      return jwt.getSubject();
    }
    return authentication.getName();
  }
}
