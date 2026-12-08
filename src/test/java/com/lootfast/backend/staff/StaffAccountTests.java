package com.lootfast.backend.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.lootfast.backend.auth.service.JwtService;
import com.lootfast.backend.common.email.EmailSender;
import com.lootfast.backend.staff.service.StaffAccountService;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.entity.UserRole;
import com.lootfast.backend.user.entity.UserStatus;
import com.lootfast.backend.user.repository.UserRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** Admin tạo nhân viên, mật khẩu tạm 72 giờ và gửi lại mật khẩu tạm. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ExtendWith(OutputCaptureExtension.class)
class StaffAccountTests {
  @Autowired MockMvc mvc;
  @Autowired UserRepository users;
  @Autowired JwtService jwt;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired JdbcTemplate jdbc;
  @Autowired jakarta.persistence.EntityManager entityManager;

  @MockitoBean EmailSender emailSender;

  User admin;

  @BeforeEach
  void setup() {
    admin = user(UserRole.ADMIN, UUID.randomUUID() + "@lootfast.id.vn");
    when(emailSender.sendStaffTemporaryPassword(anyString(), anyString(), anyString(), anyString(), any()))
        .thenReturn(true);
  }

  @Test
  void adminCreatesStaffAndOnlyTheStaffEmailReceivesTheTemporaryPassword(CapturedOutput output)
      throws Exception {
    Instant before = Instant.now();
    String body =
        mvc.perform(
                post("/api/v1/admin/staff")
                    .header("Authorization", bearer(admin))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"email":"An.Nguyen@LootFast.id.vn","firstName":" An ","lastName":"Nguyễn"}
                        """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.email").value("an.nguyen@lootfast.id.vn"))
            .andExpect(jsonPath("$.data.status").value("PENDING_PASSWORD_CHANGE"))
            .andExpect(jsonPath("$.data.invitationEmailSent").value(true))
            .andReturn()
            .getResponse()
            .getContentAsString();

    ArgumentCaptor<String> password = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<Instant> expiresAt = ArgumentCaptor.forClass(Instant.class);
    verify(emailSender)
        .sendStaffTemporaryPassword(
            eq("an.nguyen@lootfast.id.vn"),
            eq("an.nguyen@lootfast.id.vn"),
            eq("An Nguyễn"),
            password.capture(),
            expiresAt.capture());
    String temporaryPassword = password.getValue();
    assertThat(temporaryPassword).hasSize(16);

    User staff = users.findByEmailIgnoreCase("an.nguyen@lootfast.id.vn").orElseThrow();
    assertThat(staff.getRoles()).containsExactly(UserRole.STAFF);
    assertThat(staff.isPasswordChangeRequired()).isTrue();
    assertThat(staff.getPasswordHash()).doesNotContain(temporaryPassword);
    assertThat(passwordEncoder.matches(temporaryPassword, staff.getPasswordHash())).isTrue();
    assertThat(expiresAt.getValue())
        .isEqualTo(staff.getPasswordExpiresAt())
        .isBetween(
            before.plus(StaffAccountService.TEMPORARY_PASSWORD_TTL).minusSeconds(1),
            Instant.now().plus(StaffAccountService.TEMPORARY_PASSWORD_TTL));

    // Admin không xem được mật khẩu; mật khẩu rõ không nằm trong outbox hay log.
    assertThat(body).doesNotContain(temporaryPassword);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from email_outbox where html_body like ?",
                Integer.class,
                "%" + temporaryPassword + "%"))
        .isZero();
    assertThat(output.getAll()).doesNotContain(temporaryPassword);
  }

  @Test
  void staffEmailMustUseTheCompanyDomainAndBeUnique() throws Exception {
    create("{\"email\":\"an@gmail.com\",\"firstName\":\"An\",\"lastName\":\"Le\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("STAFF_EMAIL_DOMAIN_INVALID"));
    create("{\"email\":\"an@lootfast.id.vn.evil.com\",\"firstName\":\"An\",\"lastName\":\"Le\"}")
        .andExpect(jsonPath("$.error.code").value("STAFF_EMAIL_DOMAIN_INVALID"));
    create("{\"email\":\"" + admin.getEmail() + "\",\"firstName\":\"An\",\"lastName\":\"Le\"}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("DUPLICATE_EMAIL"));
  }

  @Test
  void linkedPersonalAccountMustExistAndBeAPersonalAccount() throws Exception {
    User buyer = user(UserRole.BUYER, UUID.randomUUID() + "@gmail.com");

    create(staffJson("binh@lootfast.id.vn", buyer.getEmail()))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.data.linkedAccount.userId").value(buyer.getPublicId().toString()));

    create(staffJson("chi@lootfast.id.vn", buyer.getEmail()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("LINKED_ACCOUNT_INVALID"));
    create(staffJson("chi@lootfast.id.vn", admin.getEmail()))
        .andExpect(jsonPath("$.error.code").value("LINKED_ACCOUNT_INVALID"));
    create(staffJson("chi@lootfast.id.vn", "missing@gmail.com"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("LINKED_ACCOUNT_NOT_FOUND"));
  }

  @Test
  void resendIssuesANewTemporaryPasswordAndRevokesOldTokens() throws Exception {
    String staffId = createdStaffId("dung@lootfast.id.vn");
    User staff = users.findByEmailIgnoreCase("dung@lootfast.id.vn").orElseThrow();
    String oldToken = bearer(staff);

    mvc.perform(
            post("/api/v1/admin/staff/{id}/temporary-password", staffId)
                .header("Authorization", bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.invitationEmailSent").value(true));

    ArgumentCaptor<String> passwords = ArgumentCaptor.forClass(String.class);
    verify(emailSender, org.mockito.Mockito.times(2))
        .sendStaffTemporaryPassword(
            eq("dung@lootfast.id.vn"), eq("dung@lootfast.id.vn"), anyString(), passwords.capture(), any());
    String first = passwords.getAllValues().get(0);
    String second = passwords.getAllValues().get(1);
    assertThat(second).isNotEqualTo(first);

    User reloaded = users.findByEmailIgnoreCase("dung@lootfast.id.vn").orElseThrow();
    assertThat(passwordEncoder.matches(first, reloaded.getPasswordHash())).isFalse();
    assertThat(passwordEncoder.matches(second, reloaded.getPasswordHash())).isTrue();
    mvc.perform(get("/api/v1/users/me").header("Authorization", oldToken))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void temporaryPasswordGoesToThePersonalInvitationEmail() throws Exception {
    create(
            """
            {"email":"lan@lootfast.id.vn","firstName":"Lan","lastName":"Trần",
             "invitationEmail":"Lan.Tran@Gmail.com"}
            """)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.data.email").value("lan@lootfast.id.vn"))
        .andExpect(jsonPath("$.data.invitationEmail").value("lan.tran@gmail.com"))
        .andExpect(jsonPath("$.data.invitationEmailSent").value(true));

    // Thư tới gmail cá nhân, trong thư ghi email đăng nhập công ty.
    verify(emailSender)
        .sendStaffTemporaryPassword(
            eq("lan.tran@gmail.com"), eq("lan@lootfast.id.vn"), eq("Lan Trần"), anyString(), any());
    assertThat(
            jdbc.queryForObject(
                "select invitation_email from staff_accounts s join users u on u.id = s.user_id"
                    + " where u.email = ?",
                String.class,
                "lan@lootfast.id.vn"))
        .isEqualTo("lan.tran@gmail.com");

    create(
            "{\"email\":\"mai@lootfast.id.vn\",\"firstName\":\"Mai\",\"lastName\":\"Le\","
                + "\"invitationEmail\":\"not-an-email\"}")
        .andExpect(status().isBadRequest());
  }

  @Test
  void resendUsesTheStoredInvitationEmailAndCanReplaceIt() throws Exception {
    String body =
        create(
                "{\"email\":\"quang@lootfast.id.vn\",\"firstName\":\"Quang\",\"lastName\":\"Vu\","
                    + "\"invitationEmail\":\"quang.old@gmail.com\"}")
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String staffId = JsonPath.read(body, "$.data.staffId");

    mvc.perform(
            post("/api/v1/admin/staff/{id}/temporary-password", staffId)
                .header("Authorization", bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.invitationEmail").value("quang.old@gmail.com"));
    verify(emailSender, org.mockito.Mockito.times(2))
        .sendStaffTemporaryPassword(
            eq("quang.old@gmail.com"), eq("quang@lootfast.id.vn"), anyString(), anyString(), any());

    mvc.perform(
            post("/api/v1/admin/staff/{id}/temporary-password", staffId)
                .header("Authorization", bearer(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"invitationEmail\":\"Quang.New@gmail.com\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.invitationEmail").value("quang.new@gmail.com"));
    verify(emailSender)
        .sendStaffTemporaryPassword(
            eq("quang.new@gmail.com"), eq("quang@lootfast.id.vn"), anyString(), anyString(), any());

    mvc.perform(
            post("/api/v1/admin/staff/{id}/temporary-password", staffId)
                .header("Authorization", bearer(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"invitationEmail\":\"broken\"}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void resendIsRefusedOnceTheStaffChoseTheirOwnPassword() throws Exception {
    String staffId = createdStaffId("em@lootfast.id.vn");
    User staff = users.findByEmailIgnoreCase("em@lootfast.id.vn").orElseThrow();
    staff.changePassword(passwordEncoder.encode("my-own-password-123"));
    users.saveAndFlush(staff);

    mvc.perform(
            post("/api/v1/admin/staff/{id}/temporary-password", staffId)
                .header("Authorization", bearer(admin)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("STAFF_PASSWORD_ALREADY_CHANGED"));
  }

  @Test
  void expiredTemporaryPasswordCannotSignIn() throws Exception {
    createdStaffId("giang@lootfast.id.vn");
    ArgumentCaptor<String> password = ArgumentCaptor.forClass(String.class);
    verify(emailSender).sendStaffTemporaryPassword(anyString(), anyString(), anyString(), password.capture(), any());
    jdbc.update(
        "update users set password_expires_at = ? where email = ?",
        java.sql.Timestamp.from(Instant.now().minusSeconds(1)),
        "giang@lootfast.id.vn");
    entityManager.clear();

    mvc.perform(
            post("/api/v1/auth/signin")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"email\":\"giang@lootfast.id.vn\",\"password\":\"" + password.getValue() + "\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("TEMPORARY_PASSWORD_EXPIRED"));
  }

  @Test
  void onlyStaffManagersReachStaffManagement() throws Exception {
    User staff = user(UserRole.STAFF, UUID.randomUUID() + "@lootfast.id.vn");

    mvc.perform(get("/api/v1/admin/staff").header("Authorization", bearer(staff)))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/api/v1/admin/staff")
                .header("Authorization", bearer(staff))
                .contentType(MediaType.APPLICATION_JSON)
                .content(staffJson("hoa@lootfast.id.vn", null)))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/admin/staff").header("Authorization", bearer(admin)))
        .andExpect(status().isOk());
  }

  private String createdStaffId(String email) throws Exception {
    String body =
        create(staffJson(email, null))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(body, "$.data.staffId");
  }

  private org.springframework.test.web.servlet.ResultActions create(String json) throws Exception {
    return mvc.perform(
        post("/api/v1/admin/staff")
            .header("Authorization", bearer(admin))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json));
  }

  private static String staffJson(String email, String linkedEmail) {
    return "{\"email\":\"" + email + "\",\"firstName\":\"Nhân\",\"lastName\":\"Viên\""
        + (linkedEmail == null ? "" : ",\"linkedAccountEmail\":\"" + linkedEmail + "\"")
        + "}";
  }

  private String bearer(User user) {
    return "Bearer " + jwt.issueAccessToken(user).value();
  }

  private User user(UserRole role, String email) {
    return users.saveAndFlush(
        new User(role.name(), "Account", email, null, "{noop}unused", role, UserStatus.VERIFIED));
  }
}
