package com.lootfast.backend.user.deletion.dto;

import com.lootfast.backend.user.deletion.entity.AccountDeletionStatus;
import java.time.Instant;

public record PublicAccountDeletionResponse(AccountDeletionStatus status, Instant dueAt) {
}
