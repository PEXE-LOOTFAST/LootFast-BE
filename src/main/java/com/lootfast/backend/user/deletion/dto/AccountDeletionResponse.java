package com.lootfast.backend.user.deletion.dto;

import com.lootfast.backend.user.deletion.entity.AccountDeletionRequest;
import com.lootfast.backend.user.deletion.entity.AccountDeletionStatus;
import java.time.Instant;
import java.util.UUID;

public record AccountDeletionResponse(UUID id, AccountDeletionStatus status, Instant requestedAt, Instant dueAt) {

    public static AccountDeletionResponse from(AccountDeletionRequest request) {
        return new AccountDeletionResponse(
                request.getPublicId(), request.getStatus(), request.getRequestedAt(), request.getDueAt());
    }
}
