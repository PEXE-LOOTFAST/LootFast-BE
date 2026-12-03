package com.lootfast.backend.user.deletion.controller;

import com.lootfast.backend.common.response.ApiResponse;
import com.lootfast.backend.common.response.PagedResponse;
import com.lootfast.backend.user.deletion.dto.AccountDeletionRequests.Reject;
import com.lootfast.backend.user.deletion.dto.AdminAccountDeletionResponses.Detail;
import com.lootfast.backend.user.deletion.dto.AdminAccountDeletionResponses.Item;
import com.lootfast.backend.user.deletion.entity.AccountDeletionStatus;
import com.lootfast.backend.user.deletion.service.AdminAccountDeletionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/v1/admin/account-deletions")
@PreAuthorize("hasAuthority('PERM_ACCOUNT_DELETION_MANAGE')")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Admin account deletions", description = "Duyệt yêu cầu xóa tài khoản và ẩn danh hóa dữ liệu")
public class AdminAccountDeletionController {

    private final AdminAccountDeletionService service;

    public AdminAccountDeletionController(AdminAccountDeletionService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Danh sách yêu cầu xóa tài khoản kèm tóm tắt blockers",
            description = "Lọc theo status (bỏ trống = tất cả), mới nhất trước. Blockers chỉ tính cho yêu cầu PENDING.")
    public ApiResponse<PagedResponse<Item>> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) AccountDeletionStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size
    ) {
        return ApiResponse.success(service.list(jwt.getSubject(), status, page, size));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Chi tiết yêu cầu: thông tin tài khoản, roles, blockers[] { type, count, description }")
    public ApiResponse<Detail> get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return ApiResponse.success(service.get(jwt.getSubject(), id));
    }

    @PostMapping("/{id}/approve")
    @Operation(summary = "Duyệt xóa: ẩn danh hóa tài khoản trong một transaction",
            description = "Còn blockers trả 409 DELETION_BLOCKED. Thành công thì xóa/ẩn danh dữ liệu cá nhân,"
                    + " thu hồi mọi phiên, gỡ cửa hàng và deal, gửi mail xác nhận, ghi audit DELETION_APPROVED.")
    public ApiResponse<Detail> approve(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return ApiResponse.success(service.approve(jwt.getSubject(), id));
    }

    @PostMapping("/{id}/reject")
    @Operation(summary = "Từ chối yêu cầu xóa (bắt buộc lý do, gửi mail cho người dùng)")
    public ApiResponse<Detail> reject(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @Valid @RequestBody Reject request
    ) {
        return ApiResponse.success(service.reject(jwt.getSubject(), id, request.reason()));
    }
}
