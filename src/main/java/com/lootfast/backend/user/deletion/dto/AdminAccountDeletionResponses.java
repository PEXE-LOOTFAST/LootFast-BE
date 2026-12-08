package com.lootfast.backend.user.deletion.dto;

import com.lootfast.backend.user.deletion.entity.AccountDeletionRequest;
import com.lootfast.backend.user.deletion.entity.AccountDeletionSource;
import com.lootfast.backend.user.deletion.entity.AccountDeletionStatus;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.entity.UserRole;
import com.lootfast.backend.user.entity.UserStatus;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class AdminAccountDeletionResponses {

    private AdminAccountDeletionResponses() {
    }

    /** Dòng trong danh sách; blockers chỉ tính cho yêu cầu PENDING. */
    public record Item(
            UUID id,
            AccountDeletionStatus status,
            AccountDeletionSource source,
            Instant requestedAt,
            Instant dueAt,
            Instant handledAt,
            UUID userId,
            String email,
            Set<UserRole> roles,
            long blockerCount,
            List<String> blockerTypes
    ) {
        public static Item from(AccountDeletionRequest request, List<DeletionBlocker> blockers) {
            User user = request.getUser();
            return new Item(request.getPublicId(), request.getStatus(), request.getSource(),
                    request.getRequestedAt(), request.getDueAt(), request.getHandledAt(),
                    user.getPublicId(), user.getEmail(), user.getRoles(),
                    blockers.size(), blockers.stream().map(DeletionBlocker::type).toList());
        }
    }

    public record Account(
            UUID userId,
            String email,
            String firstName,
            String lastName,
            String phoneNumber,
            UserStatus status,
            boolean locked,
            Instant createdAt
    ) {
        static Account from(User user) {
            return new Account(user.getPublicId(), user.getEmail(), user.getFirstName(), user.getLastName(),
                    user.getPhoneNumber(), user.getStatus(), user.isLocked(), user.getCreatedAt());
        }
    }

    public record Detail(
            UUID id,
            AccountDeletionStatus status,
            AccountDeletionSource source,
            String reason,
            Instant requestedAt,
            Instant dueAt,
            Instant handledAt,
            UUID handledBy,
            String rejectReason,
            Account account,
            Set<UserRole> roles,
            List<DeletionBlocker> blockers
    ) {
        public static Detail from(AccountDeletionRequest request, List<DeletionBlocker> blockers) {
            User user = request.getUser();
            return new Detail(request.getPublicId(), request.getStatus(), request.getSource(), request.getReason(),
                    request.getRequestedAt(), request.getDueAt(), request.getHandledAt(),
                    request.getHandledBy() == null ? null : request.getHandledBy().getPublicId(),
                    request.getRejectReason(), Account.from(user), user.getRoles(), blockers);
        }
    }
}
