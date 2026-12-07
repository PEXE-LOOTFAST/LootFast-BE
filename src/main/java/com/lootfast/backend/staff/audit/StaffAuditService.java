package com.lootfast.backend.staff.audit;

import com.lootfast.backend.common.exception.ApiException;
import com.lootfast.backend.common.exception.ErrorCode;
import com.lootfast.backend.common.response.PagedResponse;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.repository.UserRepository;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Admin đọc audit log của nhân viên. */
@Service
public class StaffAuditService {
  private final StaffAuditRepository entries;
  private final UserRepository users;

  public StaffAuditService(StaffAuditRepository entries, UserRepository users) {
    this.entries = entries;
    this.users = users;
  }

  @Transactional(readOnly = true)
  public PagedResponse<StaffAuditResponse> search(UUID actorId, int page, int size) {
    Long actorUserId = null;
    if (actorId != null) {
      actorUserId =
          users
              .findByPublicId(actorId)
              .map(User::getId)
              .orElseThrow(() -> new ApiException(ErrorCode.STAFF_NOT_FOUND, "Staff was not found"));
    }
    Page<StaffAuditEntry> result =
        entries.search(
            actorUserId,
            PageRequest.of(page, size, Sort.by("createdAt").descending().and(Sort.by("id"))));
    // Một truy vấn lấy người thao tác cho cả trang.
    Map<Long, User> actors =
        users
            .findAllById(result.getContent().stream().map(StaffAuditEntry::getActorUserId).toList())
            .stream()
            .collect(Collectors.toMap(User::getId, Function.identity()));
    return PagedResponse.from(
        result.map(
            entry -> {
              User actor = actors.get(entry.getActorUserId());
              return new StaffAuditResponse(
                  entry.getId(),
                  actor == null ? null : actor.getPublicId(),
                  actor == null ? null : actor.getEmail(),
                  entry.getActorRole(),
                  entry.getHttpMethod(),
                  entry.getRoute(),
                  entry.getTargetId(),
                  entry.getResponseStatus(),
                  entry.getCreatedAt());
            }));
  }
}
