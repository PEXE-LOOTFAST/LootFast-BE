package com.lootfast.backend.staff.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Một dòng audit log bất biến (bảng append-only, xem V54). Chỉ đọc qua JPA; ghi qua JDBC. */
@Entity
@Table(name = "staff_audit_log")
public class StaffAuditEntry {
  @Id private UUID id;

  @Column(name = "actor_user_id", nullable = false, updatable = false)
  private Long actorUserId;

  @Column(name = "actor_role", nullable = false, length = 16, updatable = false)
  private String actorRole;

  @Column(name = "http_method", nullable = false, length = 8, updatable = false)
  private String httpMethod;

  @Column(nullable = false, length = 255, updatable = false)
  private String route;

  @Column(name = "target_id", length = 64, updatable = false)
  private String targetId;

  @Column(name = "response_status", nullable = false, updatable = false)
  private int responseStatus;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  protected StaffAuditEntry() {}

  public UUID getId() {
    return id;
  }

  public Long getActorUserId() {
    return actorUserId;
  }

  public String getActorRole() {
    return actorRole;
  }

  public String getHttpMethod() {
    return httpMethod;
  }

  public String getRoute() {
    return route;
  }

  public String getTargetId() {
    return targetId;
  }

  public int getResponseStatus() {
    return responseStatus;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
