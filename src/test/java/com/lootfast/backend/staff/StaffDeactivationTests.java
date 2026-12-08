package com.lootfast.backend.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.lootfast.backend.auth.service.JwtService;
import com.lootfast.backend.auth.session.AuthSessionService;
import com.lootfast.backend.security.BackOfficeActor;
import com.lootfast.backend.staff.entity.StaffAccount;
import com.lootfast.backend.staff.repository.StaffAccountRepository;
import com.lootfast.backend.support.entity.SupportTicket;
import com.lootfast.backend.support.entity.TicketCategory;
import com.lootfast.backend.support.entity.TicketEventAction;
import com.lootfast.backend.support.entity.TicketOrigin;
import com.lootfast.backend.support.entity.TicketStatus;
import com.lootfast.backend.support.repository.SupportTicketRepository;
import com.lootfast.backend.support.repository.TicketEventRepository;
import com.lootfast.backend.support.service.AdminTicketService;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.entity.UserRole;
import com.lootfast.backend.user.entity.UserStatus;
import com.lootfast.backend.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** Vô hiệu hóa nhân viên: thu hồi mọi phiên ngay, trả ticket đang giữ, giữ nguyên log. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class StaffDeactivationTests {
  private static final String PASSWORD = "staff-password-123";

  @Autowired MockMvc mvc;
  @Autowired UserRepository users;
  @Autowired StaffAccountRepository staffAccounts;
  @Autowired SupportTicketRepository tickets;
  @Autowired TicketEventRepository events;
  @Autowired AdminTicketService ticketService;
  @Autowired AuthSessionService sessions;
  @Autowired JwtService jwt;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager entityManager;

  User admin;
  User staff;
  User buyer;

  @BeforeEach
  void setup() {
    admin = user(UserRole.ADMIN, UUID.randomUUID() + "@lootfast.id.vn", "{noop}x");
    staff = user(UserRole.STAFF, "phuc@lootfast.id.vn", passwordEncoder.encode(PASSWORD));
    buyer = user(UserRole.BUYER, UUID.randomUUID() + "@gmail.com", "{noop}x");
    staffAccounts.saveAndFlush(new StaffAccount(staff, null, admin, null, Instant.now()));
  }

  @Test
  void deactivationRevokesSessionsReturnsHeldTicketsAndKeepsLogs() throws Exception {
    String accessToken = "Bearer " + jwt.issueAccessToken(staff).value();
    String refreshToken = sessions.createSession(staff).refreshToken();
    BackOfficeActor actor = BackOfficeActor.of(staff);
    UUID acknowledged = ticket();
    UUID inProgress = ticket();
    UUID escalated = ticket();
    ticketService.acknowledge(actor, acknowledged);
    ticketService.acknowledge(actor, inProgress);
    ticketService.start(actor, inProgress);
    ticketService.acknowledge(actor, escalated);
    ticketService.escalate(actor, escalated, "Cần admin quyết định");
    mvc.perform(get("/api/v1/admin/tickets").header("Authorization", accessToken))
        .andExpect(status().isOk());
    int auditRowsBefore = auditRows();

    mvc.perform(deactivate("Nghỉ việc"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("DEACTIVATED"));
    entityManager.flush();
    entityManager.clear();

    // Mọi phiên bị thu hồi ngay: access token, refresh token và đăng nhập lại.
    mvc.perform(get("/api/v1/admin/tickets").header("Authorization", accessToken))
        .andExpect(status().isUnauthorized());
    mvc.perform(
            post("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
        .andExpect(status().is4xxClientError());
    mvc.perform(
            post("/api/v1/auth/signin")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"phuc@lootfast.id.vn\",\"password\":\"" + PASSWORD + "\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("ACCOUNT_LOCKED"));

    // Ticket đang giữ trở về hàng đợi; ticket đã chuyển admin không đổi.
    for (UUID id : new UUID[] {acknowledged, inProgress}) {
      SupportTicket ticket = tickets.findByPublicId(id).orElseThrow();
      assertThat(ticket.getStatus()).isEqualTo(TicketStatus.NEW);
      assertThat(ticket.getAssignee()).isNull();
      var history = events.findByTicketIdOrderByCreatedAtAscIdAsc(ticket.getId());
      assertThat(history.getLast().getAction()).isEqualTo(TicketEventAction.RELEASED);
    }
    assertThat(tickets.findByPublicId(escalated).orElseThrow().getStatus())
        .isEqualTo(TicketStatus.ESCALATED);

    // Log cũ được giữ nguyên, thêm dòng ghi thao tác vô hiệu hóa của admin.
    assertThat(auditRows()).isEqualTo(auditRowsBefore + 1);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from account_admin_audit where target_public_id = ? and action = 'LOCK'",
                Integer.class,
                staff.getPublicId()))
        .isEqualTo(1);

    // Gọi lại không làm gì thêm.
    mvc.perform(deactivate("Nghỉ việc")).andExpect(status().isOk());
  }

  @Test
  void deactivatedStaffCannotTakeTicketsEvenWithAFreshToken() throws Exception {
    mvc.perform(deactivate("Tạm ngưng")).andExpect(status().isOk());
    entityManager.flush();
    entityManager.clear();

    User reloaded = users.findById(staff.getId()).orElseThrow();
    org.junit.jupiter.api.Assertions.assertThrows(
        com.lootfast.backend.common.exception.ApiException.class,
        () -> ticketService.acknowledge(BackOfficeActor.of(reloaded), ticket()));
  }

  @Test
  void genericAccountLockRefusesStaffSoTicketsAreNotLeftHeld() throws Exception {
    mvc.perform(
            post("/api/v1/admin/users/{id}/lock", staff.getPublicId())
                .header("Authorization", "Bearer " + jwt.issueAccessToken(admin).value())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"x\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("ACCOUNT_ACTION_FORBIDDEN"));
  }

  private org.springframework.test.web.servlet.RequestBuilder deactivate(String reason) {
    return post("/api/v1/admin/staff/{id}/deactivate", staff.getPublicId())
        .header("Authorization", "Bearer " + jwt.issueAccessToken(admin).value())
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"reason\":\"" + reason + "\"}");
  }

  private int auditRows() {
    return jdbc.queryForObject("select count(*) from staff_audit_log", Integer.class);
  }

  private UUID ticket() {
    return tickets
        .saveAndFlush(
            new SupportTicket(
                buyer, TicketOrigin.BUYER, TicketCategory.OTHER, null, null, "t", "d",
                Instant.now()))
        .getPublicId();
  }

  private User user(UserRole role, String email, String passwordHash) {
    return users.saveAndFlush(
        new User(role.name(), "Test", email, null, passwordHash, role, UserStatus.VERIFIED));
  }
}
