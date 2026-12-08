package com.lootfast.backend.staff;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.lootfast.backend.auth.service.JwtService;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.entity.UserRole;
import com.lootfast.backend.user.entity.UserStatus;
import com.lootfast.backend.user.repository.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** Kiểm tra phân quyền theo permission ở tầng HTTP cho role STAFF. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class StaffAuthorizationTests {
  @Autowired MockMvc mvc;
  @Autowired UserRepository users;
  @Autowired JwtService jwt;

  User staff;
  User admin;

  @BeforeEach
  void setup() {
    staff = user(UserRole.STAFF);
    admin = user(UserRole.ADMIN);
  }

  @Test
  void staffCanReachDelegatedBackOfficeQueues() throws Exception {
    expectOk(get("/api/v1/admin/tickets"), staff);
    expectOk(get("/api/v1/admin/merchant-applications"), staff);
    expectOk(get("/api/v1/admin/review-reports"), staff);
    expectOk(get("/api/v1/admin/reviews"), staff);
    // Ảnh không tồn tại: qua được phân quyền, dừng ở nghiệp vụ.
    mvc.perform(
            post("/api/v1/admin/deal-images/{id}/remove", UUID.randomUUID())
                .header("Authorization", bearer(staff))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Ảnh không phù hợp\"}"))
        .andExpect(status().isNotFound());
  }

  @Test
  void staffIsDeniedAdminOnlyOperations() throws Exception {
    expectForbidden(get("/api/v1/admin/account-deletions"));
    expectForbidden(get("/api/v1/admin/users"));
    expectForbidden(post("/api/v1/admin/users/{id}/lock", admin.getPublicId()));
    expectForbidden(get("/api/v1/admin/merchants/{id}/sanctions", UUID.randomUUID()));
    expectForbidden(get("/api/v1/admin/premium/plans"));
    expectForbidden(get("/api/v1/admin/premium/entitlements"));
    expectForbidden(get("/api/v1/admin/categories"));
    expectForbidden(get("/api/v1/admin/reports/overview"));
  }

  @Test
  void adminKeepsAccessToAdminOnlyOperations() throws Exception {
    expectOk(get("/api/v1/admin/account-deletions"), admin);
    expectOk(get("/api/v1/admin/users"), admin);
    expectOk(get("/api/v1/admin/tickets"), admin);
  }

  private void expectOk(MockHttpServletRequestBuilder request, User actor) throws Exception {
    mvc.perform(request.header("Authorization", bearer(actor))).andExpect(status().isOk());
  }

  private void expectForbidden(MockHttpServletRequestBuilder request) throws Exception {
    mvc.perform(
            request
                .header("Authorization", bearer(staff))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"x\"}"))
        .andExpect(status().isForbidden());
  }

  private String bearer(User user) {
    return "Bearer " + jwt.issueAccessToken(user).value();
  }

  private User user(UserRole role) {
    return users.saveAndFlush(
        new User(
            role.name(),
            "Account",
            UUID.randomUUID() + "@lootfast.id.vn",
            null,
            "{noop}unused",
            role,
            UserStatus.VERIFIED));
  }
}
