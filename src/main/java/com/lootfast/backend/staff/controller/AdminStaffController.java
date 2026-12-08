package com.lootfast.backend.staff.controller;

import com.lootfast.backend.common.response.ApiResponse;
import com.lootfast.backend.common.response.PagedResponse;
import com.lootfast.backend.security.BackOfficeActor;
import com.lootfast.backend.staff.audit.StaffAuditResponse;
import com.lootfast.backend.staff.audit.StaffAuditService;
import com.lootfast.backend.staff.dto.CreateStaffRequest;
import com.lootfast.backend.staff.dto.ResendTemporaryPasswordRequest;
import com.lootfast.backend.staff.dto.DeactivateStaffRequest;
import com.lootfast.backend.staff.dto.StaffResponse;
import com.lootfast.backend.staff.service.StaffAccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@Tag(
    name = "Admin - Staff",
    description =
        "Quản lý nhân viên. Mật khẩu tạm được gửi thẳng tới email nhân viên, hết hạn sau 72 giờ;"
            + " admin không xem được mật khẩu.")
@Validated
@RestController
@RequestMapping("/api/v1/admin/staff")
@PreAuthorize("hasAuthority('PERM_STAFF_MANAGE')")
public class AdminStaffController {
  private final StaffAccountService service;
  private final StaffAuditService audit;

  public AdminStaffController(StaffAccountService service, StaffAuditService audit) {
    this.service = service;
    this.audit = audit;
  }

  @PostMapping
  @Operation(summary = "Tạo nhân viên và gửi mật khẩu tạm", security = @SecurityRequirement(name = "bearerAuth"))
  public ResponseEntity<ApiResponse<StaffResponse>> create(
      Authentication authentication, @Valid @RequestBody CreateStaffRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(ApiResponse.success(service.create(BackOfficeActor.of(authentication).userId(), request)));
  }

  @GetMapping
  @Operation(summary = "Danh sách nhân viên", security = @SecurityRequirement(name = "bearerAuth"))
  public ApiResponse<PagedResponse<StaffResponse>> list(
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
    return ApiResponse.success(service.list(page, size));
  }

  @GetMapping("/audit-log")
  @Operation(
      summary = "Audit log thao tác của nhân viên, mới nhất trước; lọc theo nhân viên",
      security = @SecurityRequirement(name = "bearerAuth"))
  public ApiResponse<PagedResponse<StaffAuditResponse>> auditLog(
      @RequestParam(required = false) UUID actorId,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
    return ApiResponse.success(audit.search(actorId, page, size));
  }

  @GetMapping("/{staffId}")
  @Operation(summary = "Chi tiết nhân viên", security = @SecurityRequirement(name = "bearerAuth"))
  public ApiResponse<StaffResponse> get(@PathVariable UUID staffId) {
    return ApiResponse.success(service.get(staffId));
  }

  @PostMapping("/{staffId}/deactivate")
  @Operation(
      summary = "Vô hiệu hóa nhân viên: thu hồi mọi phiên ngay, trả ticket đang giữ về hàng đợi, giữ nguyên log",
      security = @SecurityRequirement(name = "bearerAuth"))
  public ApiResponse<StaffResponse> deactivate(
      Authentication authentication,
      @PathVariable UUID staffId,
      @Valid @RequestBody DeactivateStaffRequest request) {
    return ApiResponse.success(
        service.deactivate(BackOfficeActor.of(authentication).userId(), staffId, request.reason()));
  }

  @PostMapping("/{staffId}/temporary-password")
  @Operation(
      summary = "Gửi lại mật khẩu tạm mới (khi nhân viên chưa đổi mật khẩu)",
      security = @SecurityRequirement(name = "bearerAuth"))
  public ApiResponse<StaffResponse> resendTemporaryPassword(
      @PathVariable UUID staffId,
      @Valid @RequestBody(required = false) ResendTemporaryPasswordRequest request) {
    return ApiResponse.success(
        service.resendTemporaryPassword(staffId, request == null ? null : request.invitationEmail()));
  }
}
