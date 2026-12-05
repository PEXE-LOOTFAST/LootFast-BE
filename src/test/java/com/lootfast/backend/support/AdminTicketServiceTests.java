package com.lootfast.backend.support;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

import com.lootfast.backend.common.exception.ApiException;
import com.lootfast.backend.common.exception.ErrorCode;
import com.lootfast.backend.security.BackOfficeActor;
import com.lootfast.backend.support.dto.AdminTicketResponse;
import com.lootfast.backend.support.dto.TicketDetailResponse;
import com.lootfast.backend.support.dto.TicketEventResponse;
import com.lootfast.backend.support.entity.SupportTicket;
import com.lootfast.backend.support.entity.TicketCategory;
import com.lootfast.backend.support.entity.TicketEvent;
import com.lootfast.backend.support.entity.TicketEventAction;
import com.lootfast.backend.support.entity.TicketOrigin;
import com.lootfast.backend.support.entity.TicketOutcome;
import com.lootfast.backend.support.entity.TicketStatus;
import com.lootfast.backend.support.repository.SupportTicketRepository;
import com.lootfast.backend.support.repository.TicketEventRepository;
import com.lootfast.backend.support.service.AdminTicketService;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.entity.UserRole;
import com.lootfast.backend.user.entity.UserStatus;
import com.lootfast.backend.user.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class AdminTicketServiceTests {
  private static final Instant NOW = Instant.parse("2030-01-01T00:00:00Z");

  @Autowired UserRepository users;
  @Autowired SupportTicketRepository tickets;
  @Autowired TicketEventRepository events;
  @Autowired AdminTicketService service;
  @Autowired JdbcTemplate jdbc;

  @MockitoBean Clock clock;

  User admin;
  User staff;
  User otherStaffUser;
  User buyer;

  @BeforeEach
  void setup() {
    when(clock.instant()).thenReturn(NOW);
    admin = user("Admin", UserRole.ADMIN);
    staff = user("Staff", UserRole.STAFF);
    otherStaffUser = user("Other", UserRole.STAFF);
    buyer = user("Buyer", UserRole.BUYER);
  }

  @Test
  void staffHandlesTicketFromNewToDoneAndHistoryRecordsEachStep() {
    UUID id = openTicket();

    AdminTicketResponse acknowledged = service.acknowledge(staff(), id);
    assertEquals(TicketStatus.ACKNOWLEDGED, acknowledged.ticket().status());
    assertEquals(staff.getPublicId(), acknowledged.assigneeId());
    assertEquals(NOW, acknowledged.acknowledgedAt());

    service.start(staff(), id);
    AdminTicketResponse done =
        service.complete(staff(), id, TicketOutcome.RESOLVED, "Đã liên hệ cửa hàng, hoàn tất");

    assertEquals(TicketStatus.DONE, done.ticket().status());
    assertEquals(TicketOutcome.RESOLVED, done.ticket().outcome());
    assertEquals("Đã liên hệ cửa hàng, hoàn tất", done.ticket().resolutionNote());

    TicketDetailResponse detail = service.getDetail(adminId(), id);
    assertEquals(
        List.of(
            TicketEventAction.CREATED,
            TicketEventAction.ACKNOWLEDGED,
            TicketEventAction.STARTED,
            TicketEventAction.COMPLETED),
        detail.history().stream().map(TicketEventResponse::action).toList());
  }

  @Test
  void onlyTheHolderMovesAHeldTicketButAdminMayTakeOver() {
    UUID id = openTicket();
    service.acknowledge(staff(), id);

    ApiException twice =
        assertThrows(ApiException.class, () -> service.acknowledge(otherStaff(), id));
    assertEquals(ErrorCode.INVALID_TICKET_TRANSITION, twice.getErrorCode());
    ApiException start = assertThrows(ApiException.class, () -> service.start(otherStaff(), id));
    assertEquals(ErrorCode.TICKET_HELD_BY_OTHER, start.getErrorCode());

    assertEquals(TicketStatus.IN_PROGRESS, service.start(adminId(), id).ticket().status());
  }

  @Test
  void releaseReturnsTicketToQueueForSomeoneElse() {
    UUID id = openTicket();
    service.acknowledge(staff(), id);

    AdminTicketResponse released = service.release(staff(), id);
    assertEquals(TicketStatus.NEW, released.ticket().status());
    assertNull(released.assigneeId());

    assertEquals(otherStaffUser.getPublicId(), service.acknowledge(otherStaff(), id).assigneeId());
  }

  @Test
  void escalationNeedsReasonHidesTicketFromStaffAndMailsAdmins() {
    UUID id = openTicket();
    service.acknowledge(staff(), id);

    AdminTicketResponse escalated =
        service.escalate(staff(), id, "  Khách yêu cầu bồi thường ngoài thẩm quyền  ");
    assertEquals(TicketStatus.ESCALATED, escalated.ticket().status());
    assertEquals("Khách yêu cầu bồi thường ngoài thẩm quyền", escalated.escalationReason());
    assertTrue(escalated.adminQueue());
    assertNull(escalated.assigneeId());

    ApiException hidden = assertThrows(ApiException.class, () -> service.getDetail(staff(), id));
    assertEquals(ErrorCode.TICKET_NOT_FOUND, hidden.getErrorCode());
    assertEquals(0, service.list(staff(), null, 0, 20).totalElements());
    assertEquals(1, service.list(adminId(), TicketStatus.ESCALATED, 0, 20).totalElements());
    assertEquals(
        List.of(admin.getEmail()),
        jdbc.queryForList(
            "select recipient_email from email_outbox where subject like '%chuyển lên admin%'",
            String.class));

    AdminTicketResponse done =
        service.complete(adminId(), id, TicketOutcome.REJECTED, "Không đủ căn cứ bồi thường");
    assertEquals(TicketStatus.DONE, done.ticket().status());
    assertEquals(TicketOutcome.REJECTED, done.ticket().outcome());
  }

  @Test
  void rejectsInvalidTransition() {
    UUID id = openTicket(); // NEW -> DONE không hợp lệ

    ApiException e =
        assertThrows(
            ApiException.class,
            () -> service.complete(adminId(), id, TicketOutcome.RESOLVED, "x"));
    assertEquals(ErrorCode.INVALID_TICKET_TRANSITION, e.getErrorCode());
  }

  @Test
  void listFiltersByStatus() {
    openTicket();
    UUID held = openTicket();
    service.acknowledge(staff(), held);

    assertEquals(1, service.list(adminId(), TicketStatus.NEW, 0, 20).totalElements());
    assertEquals(1, service.list(adminId(), TicketStatus.ACKNOWLEDGED, 0, 20).totalElements());
    assertEquals(2, service.list(adminId(), null, 0, 20).totalElements());
  }

  @Test
  void detailUnknownTicketFails() {
    ApiException e =
        assertThrows(ApiException.class, () -> service.getDetail(adminId(), UUID.randomUUID()));
    assertEquals(ErrorCode.TICKET_NOT_FOUND, e.getErrorCode());
  }

  @Test
  void staffQueueHidesPaymentDisputesAndStaffComplaints() {
    UUID normal = openTicket();
    UUID dispute = openTicket(TicketCategory.PAYMENT_DISPUTE);
    UUID complaint = openTicket(TicketCategory.STAFF_COMPLAINT);

    assertEquals(1, service.list(staff(), null, 0, 20).totalElements());
    assertEquals(1, service.list(staff(), TicketStatus.NEW, 0, 20).totalElements());
    assertEquals(3, service.list(adminId(), null, 0, 20).totalElements());

    service.getDetail(staff(), normal);
    for (UUID hidden : new UUID[] {dispute, complaint}) {
      ApiException detail =
          assertThrows(ApiException.class, () -> service.getDetail(staff(), hidden));
      assertEquals(ErrorCode.TICKET_NOT_FOUND, detail.getErrorCode());
      ApiException action =
          assertThrows(ApiException.class, () -> service.acknowledge(staff(), hidden));
      assertEquals(ErrorCode.TICKET_NOT_FOUND, action.getErrorCode());
    }
    assertEquals(
        TicketStatus.ACKNOWLEDGED, service.acknowledge(adminId(), dispute).ticket().status());
    ApiException escalate =
        assertThrows(ApiException.class, () -> service.escalate(adminId(), dispute, "x"));
    assertEquals(ErrorCode.INVALID_TICKET_TRANSITION, escalate.getErrorCode());
  }

  private UUID openTicket() {
    return openTicket(TicketCategory.OTHER);
  }

  private UUID openTicket(TicketCategory category) {
    SupportTicket ticket =
        tickets.saveAndFlush(
            new SupportTicket(
                buyer, TicketOrigin.BUYER, category, null, null, "title", "desc", NOW));
    events.save(new TicketEvent(ticket, buyer, TicketEventAction.CREATED, null, NOW));
    return ticket.getPublicId();
  }

  private BackOfficeActor adminId() {
    return BackOfficeActor.of(admin);
  }

  private BackOfficeActor staff() {
    return BackOfficeActor.of(staff);
  }

  private BackOfficeActor otherStaff() {
    return BackOfficeActor.of(otherStaffUser);
  }

  private User user(String first, UserRole role) {
    return users.save(
        new User(
            first, "T", UUID.randomUUID() + "@test.local",
            null, null, role, UserStatus.VERIFIED));
  }
}
