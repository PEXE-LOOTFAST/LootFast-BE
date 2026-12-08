package com.lootfast.backend.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.lootfast.backend.auth.service.JwtService;
import com.lootfast.backend.merchant.application.entity.MerchantApplication;
import com.lootfast.backend.merchant.application.repository.MerchantApplicationRepository;
import com.lootfast.backend.merchant.entity.MerchantProfile;
import com.lootfast.backend.merchant.repository.MerchantProfileRepository;
import com.lootfast.backend.staff.entity.StaffAccount;
import com.lootfast.backend.staff.repository.StaffAccountRepository;
import com.lootfast.backend.support.entity.SupportTicket;
import com.lootfast.backend.support.entity.TicketCategory;
import com.lootfast.backend.support.entity.TicketOrigin;
import com.lootfast.backend.support.repository.SupportTicketRepository;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.entity.UserRole;
import com.lootfast.backend.user.entity.UserStatus;
import com.lootfast.backend.user.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ticket và đơn mở quán của tài khoản cá nhân đã liên kết với nhân viên chỉ admin xử lý; không
 * nhân viên nào (kể cả đồng nghiệp) thấy hay thao tác được.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class StaffConflictOfInterestTests {
  @Autowired MockMvc mvc;
  @Autowired UserRepository users;
  @Autowired StaffAccountRepository staffAccounts;
  @Autowired SupportTicketRepository tickets;
  @Autowired MerchantProfileRepository merchants;
  @Autowired MerchantApplicationRepository applications;
  @Autowired JwtService jwt;

  User admin;
  User staff;
  User colleague;
  User personal;
  User stranger;

  @BeforeEach
  void setup() {
    admin = user(UserRole.ADMIN, "@lootfast.id.vn");
    staff = user(UserRole.STAFF, "@lootfast.id.vn");
    colleague = user(UserRole.STAFF, "@lootfast.id.vn");
    personal = user(UserRole.BUYER, "@gmail.com");
    stranger = user(UserRole.BUYER, "@gmail.com");
    staffAccounts.saveAndFlush(new StaffAccount(staff, personal, admin, null, Instant.now()));
    staffAccounts.saveAndFlush(new StaffAccount(colleague, null, admin, null, Instant.now()));
  }

  @Test
  void ticketsOpenedByOrAboutTheLinkedAccountGoToAdmins() throws Exception {
    UUID own = ticket(personal, null);
    UUID aboutOwnStore = ticket(stranger, store(personal));
    UUID unrelated = ticket(stranger, null);

    for (User actor : new User[] {staff, colleague}) {
      mvc.perform(get("/api/v1/admin/tickets").header("Authorization", bearer(actor)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.totalElements").value(1))
          .andExpect(jsonPath("$.data.items[0].ticket.ticketId").value(unrelated.toString()));
      for (UUID hidden : new UUID[] {own, aboutOwnStore}) {
        mvc.perform(get("/api/v1/admin/tickets/{id}", hidden).header("Authorization", bearer(actor)))
            .andExpect(status().isNotFound());
        mvc.perform(
                post("/api/v1/admin/tickets/{id}/acknowledge", hidden)
                    .header("Authorization", bearer(actor)))
            .andExpect(status().isNotFound());
      }
    }

    mvc.perform(get("/api/v1/admin/tickets").header("Authorization", bearer(admin)))
        .andExpect(jsonPath("$.data.totalElements").value(3));
    mvc.perform(get("/api/v1/admin/tickets/{id}", own).header("Authorization", bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.ticket.adminQueue").value(true));
    mvc.perform(post("/api/v1/admin/tickets/{id}/acknowledge", own).header("Authorization", bearer(admin)))
        .andExpect(status().isOk());
  }

  @Test
  void merchantApplicationOfTheLinkedAccountIsOnlyReviewedByAdmins() throws Exception {
    UUID own = pendingApplication(personal);
    UUID other = pendingApplication(stranger);

    mvc.perform(get("/api/v1/admin/merchant-applications").header("Authorization", bearer(colleague)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.items[0].applicationId").value(other.toString()));
    mvc.perform(
            post("/api/v1/admin/merchant-applications/{id}/approve", own)
                .header("Authorization", bearer(staff)))
        .andExpect(status().isNotFound());
    mvc.perform(
            get("/api/v1/admin/merchant-applications/{id}/license-download-url", own)
                .header("Authorization", bearer(colleague)))
        .andExpect(status().isNotFound());

    mvc.perform(get("/api/v1/admin/merchant-applications").header("Authorization", bearer(admin)))
        .andExpect(jsonPath("$.data.totalElements").value(2));
    mvc.perform(
            post("/api/v1/admin/merchant-applications/{id}/approve", own)
                .header("Authorization", bearer(admin)))
        .andExpect(status().isOk());
    assertThat(users.findByIdWithRoles(personal.getId()).orElseThrow().getRoles())
        .contains(UserRole.MERCHANT);
  }

  private UUID ticket(User reporter, MerchantProfile merchant) {
    return tickets
        .saveAndFlush(
            new SupportTicket(
                reporter, TicketOrigin.BUYER, TicketCategory.OTHER, null, merchant, "t", "d",
                Instant.now()))
        .getPublicId();
  }

  private MerchantProfile store(User owner) {
    MerchantProfile profile = new MerchantProfile(owner);
    profile.updateStoreInformation("Quán", "description", "MEAL", null, null);
    profile.updateLocation("1 Test", "Ward", "District", "City", BigDecimal.TEN, BigDecimal.TEN);
    return merchants.saveAndFlush(profile);
  }

  private UUID pendingApplication(User applicant) {
    MerchantApplication application =
        new MerchantApplication(applicant, "%013d".formatted(applicant.getId()), UUID.randomUUID());
    application.markPending("lootfast/licenses/" + applicant.getId(), "jpg", Instant.now());
    return applications.saveAndFlush(application).getPublicId();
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
