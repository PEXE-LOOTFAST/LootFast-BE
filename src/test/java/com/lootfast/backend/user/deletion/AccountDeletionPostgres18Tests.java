package com.lootfast.backend.user.deletion;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class AccountDeletionPostgres18Tests extends AccountDeletionTests {
  @Container
  static final GenericContainer<?> POSTGRES = new GenericContainer<>("postgres:18-alpine")
      .withEnv("POSTGRES_DB", "deletion_test").withEnv("POSTGRES_USER", "lootfast")
      .withEnv("POSTGRES_PASSWORD", "test-password").withExposedPorts(5432)
      .waitingFor(Wait.forSuccessfulCommand("PGPASSWORD=test-password PGCONNECT_TIMEOUT=2 psql -h 127.0.0.1 -U lootfast -d deletion_test --no-password -v ON_ERROR_STOP=1 -tAc 'SELECT 1'"));

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> "jdbc:postgresql://%s:%d/deletion_test".formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432)));
    registry.add("spring.datasource.username", () -> "lootfast");
    registry.add("spring.datasource.password", () -> "test-password");
  }
}
