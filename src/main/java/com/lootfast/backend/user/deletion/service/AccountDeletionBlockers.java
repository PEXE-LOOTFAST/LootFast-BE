package com.lootfast.backend.user.deletion.service;

import com.lootfast.backend.user.deletion.dto.DeletionBlocker;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Tính các nghĩa vụ còn mở khiến tài khoản chưa thể xóa. Đọc thẳng trạng thái trong database để
 * kết quả giống hệt lúc approve (approve gọi lại sau khi đã khóa user và cửa hàng).
 */
@Component
public class AccountDeletionBlockers {

    private final JdbcTemplate jdbc;

    public AccountDeletionBlockers(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<DeletionBlocker> find(Long userId, Instant now) {
        Timestamp at = Timestamp.from(now);
        List<DeletionBlocker> blockers = new ArrayList<>();

        add(blockers, "BUYER_ACTIVE_ORDERS",
                "Đơn đã đặt với tư cách người mua chưa kết thúc (đang giữ chỗ, chờ nhận hàng)",
                count("select count(*) from customer_orders where buyer_id = ? and status = 'RESERVED'", userId));
        add(blockers, "MERCHANT_ACTIVE_DEALS",
                "Deal của cửa hàng đang mở bán (ACTIVE)",
                count("""
                        select count(*) from deals d join merchant_profiles m on m.id = d.merchant_profile_id
                        where m.user_id = ? and d.status = 'ACTIVE'
                        """, userId));
        add(blockers, "MERCHANT_ACTIVE_ORDERS",
                "Đơn của khách tại cửa hàng chưa hoàn tất",
                count("""
                        select count(*) from customer_orders o join merchant_profiles m on m.id = o.merchant_profile_id
                        where m.user_id = ? and o.status = 'RESERVED'
                        """, userId));
        String ticketScope = """
                from support_tickets t
                where t.status in ('OPEN', 'IN_REVIEW')
                  and (t.reporter_id = ?
                       or t.merchant_profile_id in (select id from merchant_profiles where user_id = ?)
                       or t.order_id in (select id from customer_orders where buyer_id = ?))
                """;
        add(blockers, "OPEN_PAYMENT_DISPUTES",
                "Tranh chấp thanh toán chưa đóng",
                count("select count(*) " + ticketScope + " and t.category = 'PAYMENT_DISPUTE'",
                        userId, userId, userId));
        add(blockers, "OPEN_SUPPORT_TICKETS",
                "Ticket hỗ trợ chưa đóng",
                count("select count(*) " + ticketScope + " and t.category <> 'PAYMENT_DISPUTE'",
                        userId, userId, userId));
        add(blockers, "ACTIVE_PREMIUM_SUBSCRIPTION",
                "Gói Premium của người mua còn hạn",
                activeSubscriptionPeriods(userId, "BUYER", at));
        add(blockers, "ACTIVE_SELLER_SUBSCRIPTION",
                "Gói dành cho người bán còn hạn",
                activeSubscriptionPeriods(userId, "MERCHANT", at));
        add(blockers, "ACTIVE_PREMIUM_GRANT",
                "Quyền lợi Premium do admin cấp còn hạn",
                count("""
                        select count(*) from premium_entitlements
                        where user_id = ? and source = 'MANUAL' and revoked_at is null and ends_at > ?
                        """, userId, at));
        add(blockers, "PENDING_PREMIUM_PAYMENT",
                "Thanh toán gói Premium đang chờ xử lý hoặc cần đối soát",
                count("""
                        select count(*) from premium_orders
                        where user_id = ?
                          and (status = 'REVIEW_REQUIRED' or (status = 'PENDING_PAYMENT' and expires_at > ?))
                        """, userId, at));
        return blockers;
    }

    private long activeSubscriptionPeriods(Long userId, String audience, Timestamp at) {
        return count("""
                select count(*) from premium_subscription_periods p
                join premium_subscriptions s on s.id = p.subscription_id
                where s.user_id = ? and s.audience = ? and p.ends_at > ?
                """, userId, audience, at);
    }

    private long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    private static void add(List<DeletionBlocker> blockers, String type, String description, long count) {
        if (count > 0) {
            blockers.add(new DeletionBlocker(type, count, description));
        }
    }
}
