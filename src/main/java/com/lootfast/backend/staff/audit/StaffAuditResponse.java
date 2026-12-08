package com.lootfast.backend.staff.audit;

import java.time.Instant;
import java.util.UUID;

public record StaffAuditResponse(
    UUID id,
    UUID actorId,
    String actorEmail,
    String actorRole,
    String httpMethod,
    String route,
    String targetId,
    int responseStatus,
    Instant createdAt) {}
