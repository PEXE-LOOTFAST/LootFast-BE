package com.lootfast.backend.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.lootfast.backend.auth.service.JwtService;
import com.lootfast.backend.common.email.EmailSender;
import com.lootfast.backend.staff.dto.CreateStaffRequest;
import com.lootfast.backend.staff.service.StaffAccountService;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.entity.UserRole;
import com.lootfast.backend.user.entity.UserStatus;
import com.lootfast.backend.user.repository.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** Lần đăng nhập đầu bằng mật khẩu tạm: backend chặn mọi API trừ đổi mật khẩu. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class StaffFirstLoginTests {
  private static final String STAFF_EMAIL = "lan@lootfast.id.vn";
  private static final String NEW_PASSWORD = "Lan-chon-mat-khau-2030";

  @Autowired MockMvc mvc;
  @Autowired UserRepository users;
  @Autowired StaffAccountService staffAccounts;
  @Autowired JwtService jwt;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired JdbcTemplate jdbc;

  @MockitoBean EmailSender emailSender;

  String temporaryPassword;

  @BeforeEach
  void setup() {
    when(emailSender.sendStaffTemporaryPassword(anyString(), anyString(), anyString(), anyString(), any()))
        .thenReturn(true);
    User admin =
        users.saveAndFlush(
            new User(
                "Admin", "One", UUID.randomUUID() + "@lootfast.id.vn", null, "{noop}x",
                UserRole.ADMIN, UserStatus.VERIFIED));
    staffAccounts.create(admin.getId(), new CreateStaffRequest(STAFF_EMAIL, "Lan", "Trần", null, null));
    ArgumentCaptor<String> password = ArgumentCaptor.forClass(String.class);
    verify(emailSender).sendStaffTemporaryPassword(anyString(), anyString(), anyString(), password.capture(), any());
    temporaryPassword = password.getValue();
  }

  @Test
  void everyApiExceptPasswordChangeIsBlockedUntilThePasswordIsChanged() throws Exception {
    String body = signin(temporaryPassword);
    assertThat((Boolean) JsonPath.read(body, "$.data.passwordChangeRequired")).isTrue();
    String temporaryToken = "Bearer " + JsonPath.read(body, "$.data.accessToken");

    for (String path : new String[] {"/api/v1/users/me", "/api/v1/admin/tickets", "/api/v1/admin/review-reports"}) {
      mvc.perform(get(path).header("Authorization", temporaryToken))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.error.code").value("PASSWORD_CHANGE_REQUIRED"));
    }

    mvc.perform(changePassword(temporaryToken, "wrong-password", NEW_PASSWORD))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("CURRENT_PASSWORD_INCORRECT"));
    mvc.perform(changePassword(temporaryToken, temporaryPassword, temporaryPassword))
        .andExpect(jsonPath("$.error.code").value("PASSWORD_UNCHANGED"));

    String changed =
        mvc.perform(changePassword(temporaryToken, temporaryPassword, NEW_PASSWORD))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.passwordChangeRequired").value(false))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String newToken = "Bearer " + JsonPath.read(changed, "$.data.accessToken");

    mvc.perform(get("/api/v1/admin/tickets").header("Authorization", newToken))
        .andExpect(status().isOk());
    // Token mang trạng thái "phải đổi mật khẩu" mất hiệu lực ngay.
    mvc.perform(get("/api/v1/users/me").header("Authorization", temporaryToken))
        .andExpect(status().isUnauthorized());

    User staff = users.findByEmailIgnoreCase(STAFF_EMAIL).orElseThrow();
    assertThat(staff.isPasswordChangeRequired()).isFalse();
    assertThat(staff.getPasswordExpiresAt()).isNull();
    assertThat(passwordEncoder.matches(NEW_PASSWORD, staff.getPasswordHash())).isTrue();

    mvc.perform(signinRequest(temporaryPassword)).andExpect(status().isUnauthorized());
    assertThat((Boolean) JsonPath.read(signin(NEW_PASSWORD), "$.data.passwordChangeRequired"))
        .isFalse();
  }

  @Test
  void aTokenWithoutTheClaimIsRejectedWhileTheDatabaseRequiresAChange() throws Exception {
    User buyer =
        users.saveAndFlush(
            new User(
                "Buyer", "One", UUID.randomUUID() + "@gmail.com", null, "{noop}x",
                UserRole.BUYER, UserStatus.VERIFIED));
    String token = "Bearer " + jwt.issueAccessToken(buyer).value();
    mvc.perform(get("/api/v1/users/me").header("Authorization", token)).andExpect(status().isOk());

    jdbc.update("update users set password_change_required = true where id = ?", buyer.getId());

    mvc.perform(get("/api/v1/users/me").header("Authorization", token))
        .andExpect(status().isUnauthorized());
  }

  private String signin(String password) throws Exception {
    return mvc.perform(signinRequest(password))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private org.springframework.test.web.servlet.RequestBuilder signinRequest(String password) {
    return post("/api/v1/auth/signin")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"email\":\"" + STAFF_EMAIL + "\",\"password\":\"" + password + "\"}");
  }

  private org.springframework.test.web.servlet.RequestBuilder changePassword(
      String token, String current, String next) {
    return post("/api/v1/auth/password/change")
        .header("Authorization", token)
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            "{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next
                + "\",\"confirmPassword\":\"" + next + "\"}");
  }
}
