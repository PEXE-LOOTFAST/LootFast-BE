package com.lootfast.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.lootfast.backend.user.entity.UserRole;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class RolePermissionsTests {

  @Test
  void staffGetsOnlyTheDelegatedBackOfficePermissions() {
    assertThat(RolePermissions.of(List.of(UserRole.STAFF)))
        .containsExactlyInAnyOrder(
            Permission.SUPPORT_TICKET_HANDLE,
            Permission.MERCHANT_APPLICATION_REVIEW,
            Permission.DEAL_IMAGE_MODERATE,
            Permission.REVIEW_MODERATE);
  }

  @Test
  void staffNeverGetsAdminOnlyPermissions() {
    for (Permission adminOnly :
        List.of(
            Permission.ACCOUNT_DELETION_MANAGE,
            Permission.ACCOUNT_MANAGE,
            Permission.MERCHANT_SANCTION,
            Permission.REFUND_MANAGE,
            Permission.SYSTEM_CONFIG,
            Permission.PREMIUM_MANAGE,
            Permission.STAFF_MANAGE,
            Permission.SUPPORT_TICKET_ADMIN_QUEUE,
            Permission.LINKED_ACCOUNT_CASES)) {
      assertThat(RolePermissions.grants(List.of(UserRole.STAFF), adminOnly)).isFalse();
    }
  }

  @Test
  void adminGetsEveryPermissionAndCustomersGetNone() {
    assertThat(RolePermissions.of(List.of(UserRole.ADMIN))).containsExactly(Permission.values());
    assertThat(RolePermissions.of(List.of(UserRole.BUYER, UserRole.MERCHANT))).isEmpty();
  }

  @Test
  void jwtConverterDerivesPermissionAuthoritiesFromRoles() {
    Jwt jwt =
        new Jwt(
            "token",
            Instant.now(),
            Instant.now().plusSeconds(60),
            Map.of("alg", "HS256"),
            Map.of("sub", "1", "roles", List.of("STAFF")));

    var authorities =
        new JwtRoleConverter()
            .convert(jwt).getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();

    assertThat(authorities)
        .contains("ROLE_STAFF", "PERM_SUPPORT_TICKET_HANDLE", "PERM_REVIEW_MODERATE")
        .doesNotContain("ROLE_ADMIN", "PERM_ACCOUNT_DELETION_MANAGE", "PERM_STAFF_MANAGE");
  }
}
