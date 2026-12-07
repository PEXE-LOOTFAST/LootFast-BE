package com.lootfast.backend.user.deletion.service;

import com.lootfast.backend.common.exception.ApiException;
import com.lootfast.backend.common.exception.ErrorCode;
import com.lootfast.backend.user.deletion.entity.AccountDeletionStatus;
import com.lootfast.backend.user.deletion.repository.AccountDeletionRequestRepository;
import org.springframework.stereotype.Component;

/** Chặn hành động tạo nghĩa vụ mới (đặt đơn, đăng deal) khi tài khoản đang chờ xóa. */
@Component
public class AccountDeletionGuard {

    private final AccountDeletionRequestRepository requests;

    public AccountDeletionGuard(AccountDeletionRequestRepository requests) {
        this.requests = requests;
    }

    public void requireNoPendingDeletion(Long userId) {
        if (requests.existsByUserIdAndStatus(userId, AccountDeletionStatus.PENDING)) {
            throw new ApiException(ErrorCode.ACCOUNT_DELETION_PENDING,
                    "Account deletion is pending; cancel the request to place orders or publish deals");
        }
    }
}
