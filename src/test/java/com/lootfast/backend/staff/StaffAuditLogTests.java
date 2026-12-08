package com.lootfast.backend.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.lootfast.backend.auth.service.JwtService;
import com.lootfast.backend.common.email.EmailSender;
import com.lootfast.backend.support.entity.SupportTicket;
import com.lootfast.backend.support.entity.TicketCategory;
import com.lootfast.backend.support.entity.TicketOrigin;
import com.lootfast.backend.support.repository.SupportTicketRepository;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.entity.UserRole;
import com.lootfast.backend.user.entity.UserStatus;
import com.lootfast.backend.user.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** Mọi thao tác của nhân viên ở back-office được ghi audit log, kể cả thao tác bị từ chối. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class StaffAuditLogTests {
  @Autowired MockMvc mvc;
  @Autowired UserRepository users;
  @Autowired SupportTicketRepository tickets;
  @Autowired JwtService jwt;
  @Autowired JdbcTemplate jdbc;

  @MockitoBean EmailSender emailSender;

  User admin;
  User staff;
  User buyer;

  @BeforeEach
  void setup() {
    admin = user(UserRole.ADMIN, "@lootfast.id.vn");
    staff = user(UserRole.STAFF, "@lootfast.id.vn");
    buyer = user(UserRole.BUYER, "@gmail.com");
    when(emailSender.sendStaffTemporaryPassword(anyString(), anyString(), anyString(), anyString(), any()))
        .thenReturn(true);
  }

  @Test
  void recordsEveryStaffBackOfficeRequestWithRouteTargetAndStatus() throws Exception {
    UUID ticket =
        tickets
            .saveAndFlush(
                new SupportTicket(
                    buyer, TicketOrigin.BUYER, TicketCategory.OTHER, null, null, "t", "d",
                    Instant.now()))
            .getPublicId();

    mvc.perform(get("/api/v1/admin/tickets").header("Authorization", bearer(staff)))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/v1/admin/tickets/{id}/acknowledge", ticket)
                .header("Authorization", bearer(staff)))
        .andExpect(status().isOk());
    mvc.perform(get("/api/v1/admin/users").header("Authorization", bearer(staff)))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/admin/reports/overview").header("Authorization", bearer(staff)))
        .andExpect(status().isForbidden());

    // Người mua và thao tác thường của admin không thuộc phạm vi audit nhân viên.
    mvc.perform(get("/api/v1/users/me").header("Authorization", bearer(buyer)));
    mvc.perform(get("/api/v1/admin/tickets").header("Authorization", bearer(admin)));

    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "select actor_user_id, actor_role, http_method, route, target_id, response_status"
                + " from staff_audit_log order by created_at, route");
    assertThat(rows)
        .extracting(
            r -> r.get("ACTOR_USER_ID"),
            r -> r.get("HTTP_METHOD"),
            r -> r.get("ROUTE"),
            r -> r.get("TARGET_ID"),
            r -> r.get("RESPONSE_STATUS"))
        .containsExactlyInAnyOrder(
            tuple(staff.getId(), "GET", "/api/v1/admin/tickets", null, 200),
            tuple(
                staff.getId(),
                "POST",
                "/api/v1/admin/tickets/{ticketId}/acknowledge",
                ticket.toString(),
                200),
            tuple(staff.getId(), "GET", "/api/v1/admin/users", null, 403),
            tuple(staff.getId(), "GET", "/api/v1/admin/reports/overview", null, 403));
  }

  @Test
  void recordsAdminStaffManagementAndOnlyAdminsReadTheLog() throws Exception {
    mvc.perform(
            post("/api/v1/admin/staff")
                .header("Authorization", bearer(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"minh@lootfast.id.vn\",\"firstName\":\"Minh\",\"lastName\":\"Vo\"}"))
        .andExpect(status().isCreated());
    mvc.perform(get("/api/v1/admin/staff/audit-log").header("Authorization", bearer(staff)))
        .andExpect(status().isForbidden());

    mvc.perform(get("/api/v1/admin/staff/audit-log").header("Authorization", bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(2));
    mvc.perform(
            get("/api/v1/admin/staff/audit-log")
                .param("actorId", staff.getPublicId().toString())
                .header("Authorization", bearer(admin)))
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.items[0].actorEmail").value(staff.getEmail()))
        .andExpect(jsonPath("$.data.items[0].route").value("/api/v1/admin/staff/audit-log"))
        .andExpect(jsonPath("$.data.items[0].responseStatus").value(403));
    mvc.perform(
            get("/api/v1/admin/staff/audit-log")
                .param("actorId", admin.getPublicId().toString())
                .header("Authorization", bearer(admin)))
        .andExpect(jsonPath("$.data.items[0].actorRole").value("ADMIN"))
        .andExpect(jsonPath("$.data.items[0].route").value("/api/v1/admin/staff"));
  }

  private String bearer(User user) {
    return "Bearer " + jwt.issueAccessToken(user).value();
  }

  private User user(UserRole role, String domain) {
    return users.saveAndFlush(
        new User(
            role.name(), "Test", UUID.randomUUID() + domain, null, "{noop}x", role,
            UserStatus.VERIFIED));
  }
}
