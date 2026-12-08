package com.lootfast.backend.staff;

import static org.assertj.core.api.Assertions.assertThat;

import com.lootfast.backend.common.exception.ApiException;
import com.lootfast.backend.security.BackOfficeActor;
import com.lootfast.backend.staff.entity.StaffAccount;
import com.lootfast.backend.staff.repository.StaffAccountRepository;
import com.lootfast.backend.staff.service.StaffAccountService;
import com.lootfast.backend.support.entity.SupportTicket;
import com.lootfast.backend.support.entity.TicketCategory;
import com.lootfast.backend.support.entity.TicketOrigin;
import com.lootfast.backend.support.entity.TicketStatus;
import com.lootfast.backend.support.repository.SupportTicketRepository;
import com.lootfast.backend.support.service.AdminTicketService;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.entity.UserRole;
import com.lootfast.backend.user.entity.UserStatus;
import com.lootfast.backend.user.repository.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Khóa hàng thật của PostgreSQL 18: hai nhân viên không cùng giữ một ticket, và vô hiệu hóa nhân
 * viên chạy song song với thao tác nhận ticket không để lại ticket bị giữ bởi người đã nghỉ.
 */
@SpringBootTest(
    properties = {"spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true"})
@Testcontainers
class StaffPostgres18ConcurrencyTests {
  @Container
  static final GenericContainer<?> POSTGRES =
      new GenericContainer<>(DockerImageName.parse("postgres:18.6-alpine"))
          .withEnv("POSTGRES_DB", "lootfast_staff_test")
          .withEnv("POSTGRES_USER", "lootfast")
          .withEnv("POSTGRES_PASSWORD", "test-password")
          .withExposedPorts(5432)
          .waitingFor(
              Wait.forLogMessage(".*database system is ready to accept connections.*\\n", 2));

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.datasource.url",
        () ->
            "jdbc:postgresql://%s:%d/lootfast_staff_test"
                .formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432)));
    registry.add("spring.datasource.username", () -> "lootfast");
    registry.add("spring.datasource.password", () -> "test-password");
  }

  private static final ExecutorService POOL = Executors.newFixedThreadPool(8);

  @AfterAll
  static void shutdown() {
    POOL.shutdownNow();
  }

  @Autowired UserRepository users;
  @Autowired StaffAccountRepository staffAccounts;
  @Autowired SupportTicketRepository tickets;
  @Autowired AdminTicketService ticketService;
  @Autowired StaffAccountService staffService;
  @Autowired org.springframework.transaction.support.TransactionTemplate transaction;

  @Test
  void onlyOneOfManyStaffCanAcknowledgeTheSameTicket() throws Exception {
    User admin = user(UserRole.ADMIN);
    List<BackOfficeActor> staff = new ArrayList<>();
    for (int i = 0; i < 6; i++) staff.add(BackOfficeActor.of(staff(admin)));
    UUID ticket = ticket();

    List<Callable<Boolean>> attempts = new ArrayList<>();
    for (BackOfficeActor actor : staff) {
      attempts.add(() -> succeeded(() -> ticketService.acknowledge(actor, ticket)));
    }
    long winners = runTogether(attempts).stream().filter(Boolean::booleanValue).count();

    assertThat(winners).isEqualTo(1);
    SupportTicket stored = tickets.findByPublicId(ticket).orElseThrow();
    assertThat(stored.getStatus()).isEqualTo(TicketStatus.ACKNOWLEDGED);
    assertThat(staff.stream().map(BackOfficeActor::userId))
        .contains(stored.getAssignee().getId());
  }

  @Test
  void deactivationRacingAnAcknowledgeNeverLeavesTheTicketHeld() throws Exception {
    User admin = user(UserRole.ADMIN);
    for (int round = 0; round < 15; round++) {
      User member = staff(admin);
      BackOfficeActor actor = BackOfficeActor.of(member);
      UUID ticket = ticket();

      runTogether(
          List.of(
              () -> succeeded(() -> ticketService.acknowledge(actor, ticket)),
              () ->
                  succeeded(
                      () -> staffService.deactivate(admin.getId(), member.getPublicId(), "Nghỉ việc"))));

      SupportTicket stored = tickets.findByPublicId(ticket).orElseThrow();
      assertThat(users.findById(member.getId()).orElseThrow().isLocked()).isTrue();
      assertThat(stored.getStatus()).as("round %d", round).isEqualTo(TicketStatus.NEW);
      assertThat(stored.getAssignee()).as("round %d", round).isNull();
    }
  }

  private static boolean succeeded(Runnable action) {
    try {
      action.run();
      return true;
    } catch (ApiException expectedLoser) {
      return false;
    }
  }

  private static <T> List<T> runTogether(List<Callable<T>> tasks) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    List<Future<T>> futures = new ArrayList<>();
    for (Callable<T> task : tasks) {
      futures.add(
          POOL.submit(
              () -> {
                start.await();
                return task.call();
              }));
    }
    start.countDown();
    List<T> results = new ArrayList<>();
    for (Future<T> future : futures) results.add(future.get(30, TimeUnit.SECONDS));
    return results;
  }

  private UUID ticket() {
    User reporter = user(UserRole.BUYER);
    return tickets
        .saveAndFlush(
            new SupportTicket(
                reporter, TicketOrigin.BUYER, TicketCategory.OTHER, null, null, "t", "d",
                Instant.now()))
        .getPublicId();
  }

  private User staff(User admin) {
    User member = user(UserRole.STAFF);
    transaction.executeWithoutResult(
        status ->
            staffAccounts.saveAndFlush(
                new StaffAccount(
                    users.findById(member.getId()).orElseThrow(),
                    null,
                    users.getReferenceById(admin.getId()),
                    null,
                    Instant.now())));
    return member;
  }

  private User user(UserRole role) {
    return users.saveAndFlush(
        new User(
            role.name(), "Test", UUID.randomUUID() + "@lootfast.id.vn", null, "{noop}x", role,
            UserStatus.VERIFIED));
  }
}
