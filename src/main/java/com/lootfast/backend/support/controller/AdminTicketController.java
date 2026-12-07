package com.lootfast.backend.support.controller;

import com.lootfast.backend.common.response.ApiResponse;
import com.lootfast.backend.common.response.PagedResponse;
import com.lootfast.backend.security.BackOfficeActor;
import com.lootfast.backend.support.dto.AdminTicketResponse;
import com.lootfast.backend.support.dto.TicketDecisionRequest;
import com.lootfast.backend.support.dto.TicketDetailResponse;
import com.lootfast.backend.support.dto.TicketEscalationRequest;
import com.lootfast.backend.support.entity.TicketStatus;
import com.lootfast.backend.support.service.AdminTicketService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@Tag(
    name = "Admin - Tickets",
    description =
        "Xử lý ticket: Mới → Đã nhận → Đang xử lý → (Chuyển admin) → Xong. Tranh chấp tiền,"
            + " khiếu nại nhân viên và ticket đã chuyển admin chỉ admin thấy.")
@Validated
@RestController
@RequestMapping("/api/v1/admin/tickets")
@PreAuthorize("hasAuthority('PERM_SUPPORT_TICKET_HANDLE')")
public class AdminTicketController {
  private final AdminTicketService service;

  public AdminTicketController(AdminTicketService service) {
    this.service = service;
  }

  @GetMapping
  @Operation(summary = "Hàng đợi ticket, lọc theo trạng thái", security = @SecurityRequirement(name = "bearerAuth"))
  public ApiResponse<PagedResponse<AdminTicketResponse>> list(
      Authentication authentication,
      @RequestParam(required = false) TicketStatus status,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
    return ApiResponse.success(service.list(BackOfficeActor.of(authentication), status, page, size));
  }

  @GetMapping("/{ticketId}")
  @Operation(summary = "Chi tiết ticket kèm lịch sử xử lý", security = @SecurityRequirement(name = "bearerAuth"))
  public ApiResponse<TicketDetailResponse> detail(
      Authentication authentication, @PathVariable UUID ticketId) {
    return ApiResponse.success(service.getDetail(BackOfficeActor.of(authentication), ticketId));
  }

  @PostMapping("/{ticketId}/acknowledge")
  @Operation(summary = "Nhận ticket (ghi người nhận)", security = @SecurityRequirement(name = "bearerAuth"))
  public ApiResponse<AdminTicketResponse> acknowledge(
      Authentication authentication, @PathVariable UUID ticketId) {
    return ApiResponse.success(service.acknowledge(BackOfficeActor.of(authentication), ticketId));
  }

  @PostMapping("/{ticketId}/start")
  @Operation(summary = "Bắt đầu xử lý ticket đang giữ", security = @SecurityRequirement(name = "bearerAuth"))
  public ApiResponse<AdminTicketResponse> start(
      Authentication authentication, @PathVariable UUID ticketId) {
    return ApiResponse.success(service.start(BackOfficeActor.of(authentication), ticketId));
  }

  @PostMapping("/{ticketId}/escalate")
  @Operation(summary = "Chuyển ticket lên admin, bắt buộc lý do", security = @SecurityRequirement(name = "bearerAuth"))
  public ApiResponse<AdminTicketResponse> escalate(
      Authentication authentication,
      @PathVariable UUID ticketId,
      @Valid @RequestBody TicketEscalationRequest request) {
    return ApiResponse.success(
        service.escalate(BackOfficeActor.of(authentication), ticketId, request.reason()));
  }

  @PostMapping("/{ticketId}/release")
  @Operation(summary = "Trả ticket đang giữ về hàng đợi", security = @SecurityRequirement(name = "bearerAuth"))
  public ApiResponse<AdminTicketResponse> release(
      Authentication authentication, @PathVariable UUID ticketId) {
    return ApiResponse.success(service.release(BackOfficeActor.of(authentication), ticketId));
  }

  @PostMapping("/{ticketId}/complete")
  @Operation(summary = "Đóng ticket với kết quả và lý do", security = @SecurityRequirement(name = "bearerAuth"))
  public ApiResponse<AdminTicketResponse> complete(
      Authentication authentication,
      @PathVariable UUID ticketId,
      @Valid @RequestBody TicketDecisionRequest request) {
    return ApiResponse.success(
        service.complete(
            BackOfficeActor.of(authentication), ticketId, request.outcome(), request.note()));
  }
}
