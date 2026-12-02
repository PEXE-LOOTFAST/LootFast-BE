package com.lootfast.backend.user.deletion.controller;

import com.lootfast.backend.common.response.ApiResponse;
import com.lootfast.backend.user.deletion.dto.AccountDeletionRequests.Create;
import com.lootfast.backend.user.deletion.dto.AccountDeletionResponse;
import com.lootfast.backend.user.deletion.service.AccountDeletionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me/account-deletion-request")
@PreAuthorize("hasAnyRole('BUYER','MERCHANT')")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Account deletion", description = "Người dùng yêu cầu xóa tài khoản (Google Play)")
public class AccountDeletionController {

    private final AccountDeletionService service;

    public AccountDeletionController(AccountDeletionService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "Gửi yêu cầu xóa tài khoản",
            description = "Hạn xử lý dueAt = requestedAt + 30 ngày. Đã có yêu cầu PENDING thì trả lại yêu cầu đó."
                    + " Trong lúc chờ xóa, đặt đơn hoặc đăng deal mới trả 409 ACCOUNT_DELETION_PENDING."
                    + " Tài khoản ADMIN không được tự yêu cầu xóa (403 ACCESS_DENIED).")
    public ApiResponse<AccountDeletionResponse> create(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody(required = false) Create request
    ) {
        return ApiResponse.success(service.request(jwt.getSubject(), request == null ? null : request.reason()));
    }

    @GetMapping
    @Operation(summary = "Xem yêu cầu xóa tài khoản gần nhất",
            description = "Trả data: null khi chưa từng gửi yêu cầu.")
    public ResponseEntity<?> latest(@AuthenticationPrincipal Jwt jwt) {
        return service.latest(jwt.getSubject())
                .<ResponseEntity<?>>map(response -> ResponseEntity.ok(ApiResponse.success(response)))
                .orElseGet(() -> ResponseEntity.ok(nullData()));
    }

    @DeleteMapping
    @Operation(summary = "Hủy yêu cầu xóa tài khoản đang PENDING",
            description = "Không có yêu cầu PENDING trả 404 ACCOUNT_DELETION_NOT_FOUND.")
    public ApiResponse<AccountDeletionResponse> cancel(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.success(service.cancel(jwt.getSubject()));
    }

    /** ApiResponse bỏ field null khi serialize; hợp đồng API yêu cầu "data": null tường minh. */
    private static Map<String, Object> nullData() {
        ApiResponse<Void> base = ApiResponse.ok();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("data", null);
        body.put("traceId", base.traceId());
        body.put("timestamp", base.timestamp());
        return body;
    }
}
