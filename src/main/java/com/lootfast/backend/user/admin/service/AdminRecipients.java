package com.lootfast.backend.user.admin.service;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Danh sách email nhận mail báo việc của admin. Chỉ lấy role ADMIN: nhân viên (STAFF) không nhận
 * mail về yêu cầu xóa tài khoản, tranh chấp tiền hay khiếu nại về nhân viên.
 */
@Component
public class AdminRecipients {
  private final JdbcTemplate jdbc;

  public AdminRecipients(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<String> activeAdminEmails() {
    return jdbc.queryForList(
        """
        select u.email from users u join user_roles r on r.user_id = u.id
        where r.role = 'ADMIN' and u.locked_at is null and u.status = 'VERIFIED'
        order by u.id
        """,
        String.class);
  }
}
