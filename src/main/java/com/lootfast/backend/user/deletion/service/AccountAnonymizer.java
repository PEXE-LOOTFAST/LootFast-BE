package com.lootfast.backend.user.deletion.service;

import com.lootfast.backend.common.storage.ImageStorage;
import com.lootfast.backend.common.storage.PrivateImageStorage;
import com.lootfast.backend.review.dto.ReviewResponses;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Xóa hoặc ẩn danh hóa mọi dữ liệu cá nhân gắn với một tài khoản, trừ chính dòng {@code users}
 * (do {@code User#anonymize} xử lý). Các bản ghi mà đơn hàng, đánh giá và audit tham chiếu được giữ
 * lại nhưng không còn nội dung định danh. Danh sách bảng/cột ở đây là nguồn cho trang chính sách
 * quyền riêng tư; khi thêm bảng có dữ liệu cá nhân, phải cập nhật lớp này.
 *
 * <p>Toàn bộ chạy trong transaction của approve. File ảnh trên Cloudinary chỉ bị xóa sau khi
 * commit, vì lời gọi mạng không rollback được.
 */
@Component
public class AccountAnonymizer {

    static final String REMOVED_TEXT = "[Nội dung đã bị xóa theo yêu cầu xóa tài khoản]";
    static final String DELETED_STORE_NAME = "Cửa hàng đã đóng";
    static final String DEAL_REMOVAL_REASON = "Tài khoản người bán đã bị xóa";

    private static final Logger log = LoggerFactory.getLogger(AccountAnonymizer.class);

    private final JdbcTemplate jdbc;
    private final ImageStorage imageStorage;
    private final PrivateImageStorage privateImageStorage;

    public AccountAnonymizer(JdbcTemplate jdbc, ImageStorage imageStorage, PrivateImageStorage privateImageStorage) {
        this.jdbc = jdbc;
        this.imageStorage = imageStorage;
        this.privateImageStorage = privateImageStorage;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void anonymize(Long userId, Long adminId, Instant now) {
        Timestamp at = Timestamp.from(now);
        List<String> publicImages = new ArrayList<>();
        List<String> privateImages = new ArrayList<>();

        // --- Hồ sơ, đăng nhập, cá nhân hóa ---
        publicImages.addAll(keys("select avatar_storage_key from user_profiles where user_id = ?", userId));
        jdbc.update("""
                update user_profiles set display_name = ?, avatar_url = null, avatar_storage_key = null,
                    pickup_area = null, updated_at = ?
                where user_id = ?
                """, ReviewResponses.DELETED_AUTHOR_NAME, at, userId);
        jdbc.update("""
                delete from user_profile_favorite_categories
                where user_profile_id in (select id from user_profiles where user_id = ?)
                """, userId);
        jdbc.update("delete from auth_sessions where user_id = ?", userId);
        jdbc.update("delete from external_auth_identities where user_id = ?", userId);
        jdbc.update("delete from user_favorites where user_id = ?", userId);
        jdbc.update("delete from buyer_saved_filters where user_id = ?", userId);
        jdbc.update("delete from notification_preferences where user_id = ?", userId);
        // email_outbox của các thông báo này bị xóa theo (ON DELETE CASCADE).
        jdbc.update("delete from notifications where recipient_user_id = ?", userId);

        // --- Nội dung người dùng đã viết ---
        jdbc.update("update store_reviews set comment = null where buyer_id = ?", userId);
        publicImages.addAll(keys("select evidence_storage_key from store_reports where reporter_id = ?", userId));
        jdbc.update("""
                update store_reports set description = ?, evidence_image_url = null,
                    evidence_storage_key = null, updated_at = ?
                where reporter_id = ?
                """, REMOVED_TEXT, at, userId);
        publicImages.addAll(keys("select evidence_storage_key from support_tickets where reporter_id = ?", userId));
        jdbc.update("""
                update support_tickets set title = ?, description = ?, evidence_image_url = null,
                    evidence_storage_key = null, updated_at = ?
                where reporter_id = ?
                """, "[Đã xóa]", REMOVED_TEXT, at, userId);
        jdbc.update("update review_reports set note = null where reporter_id = ?", userId);
        jdbc.update("update ticket_events set note = null where actor_user_id = ? and note is not null", userId);
        // Ghi chú bắt buộc với PAYMENT_REJECTED nên thay bằng nội dung cố định thay vì null.
        jdbc.update("update order_payment_events set note = ? where actor_user_id = ? and note is not null",
                REMOVED_TEXT, userId);

        // --- Hồ sơ đăng ký bán hàng (số giấy phép, ảnh giấy phép) ---
        privateImages.addAll(keys("select license_storage_key from merchant_applications where user_id = ?", userId));
        jdbc.update("delete from merchant_applications where user_id = ?", userId);

        List<Long> merchantIds = jdbc.queryForList(
                "select id from merchant_profiles where user_id = ?", Long.class, userId);
        for (Long merchantId : merchantIds) {
            anonymizeMerchant(merchantId, adminId, at, publicImages);
        }

        deleteFilesAfterCommit(publicImages, privateImages);
    }

    private void anonymizeMerchant(Long merchantId, Long adminId, Timestamp at, List<String> publicImages) {
        String dealsOfMerchant = "select id from deals where merchant_profile_id = ?";
        publicImages.addAll(keys("select storage_key from deal_images where deal_id in (" + dealsOfMerchant + ")",
                merchantId));
        jdbc.update("""
                update deal_images set status = 'REMOVED', removed_at = ?, removed_by_user_id = ?, removal_reason = ?
                where status = 'ACTIVE' and deal_id in (select id from deals where merchant_profile_id = ?)
                """, at, adminId, DEAL_REMOVAL_REASON, merchantId);
        jdbc.update("""
                update deals set status = 'REMOVED', hidden_at = null, removed_at = ?, removed_by_user_id = ?,
                    removal_reason = ?, updated_at = ?, version = version + 1
                where merchant_profile_id = ? and status <> 'REMOVED'
                """, at, adminId, DEAL_REMOVAL_REASON, at, merchantId);
        jdbc.update("update deals set primary_image_url = null where merchant_profile_id = ?", merchantId);
        jdbc.update("delete from deal_match_jobs where deal_id in (" + dealsOfMerchant + ")", merchantId);
        jdbc.update("delete from premium_deal_notification_jobs where deal_id in (" + dealsOfMerchant + ")",
                merchantId);
        jdbc.update("delete from deal_templates where merchant_profile_id = ?", merchantId);
        jdbc.update("delete from merchant_opening_hours where merchant_profile_id = ?", merchantId);
        jdbc.update("delete from merchant_bank_accounts where merchant_profile_id = ?", merchantId);
        // Đơn cũ giữ lại cho đối soát/thống kê nhưng bỏ bản chụp tài khoản ngân hàng của người bán.
        jdbc.update("""
                update customer_orders set bank_bin = null, bank_name = null, bank_account_number = null,
                    bank_holder_name = null
                where merchant_profile_id = ? and bank_account_number is not null
                """, merchantId);
        jdbc.update("update store_reviews set reply = null, replied_at = null where merchant_id = ?", merchantId);

        publicImages.addAll(keys("select logo_storage_key from merchant_profiles where id = ?", merchantId));
        publicImages.addAll(keys("select cover_storage_key from merchant_profiles where id = ?", merchantId));
        // Bỏ tọa độ + user bị khóa ⇒ cửa hàng không còn xuất hiện ở trang công khai hay bản đồ.
        jdbc.update("""
                update merchant_profiles set store_name = ?, search_name = ?, description = null,
                    contact_email = null, contact_phone = null, address_line = null, ward = null,
                    district = null, city = null, latitude = null, longitude = null,
                    logo_url = null, logo_storage_key = null, cover_url = null, cover_storage_key = null,
                    updated_at = ?
                where id = ?
                """, DELETED_STORE_NAME, "cua hang da dong", at, merchantId);
    }

    private List<String> keys(String sql, Object... args) {
        return jdbc.queryForList(sql, String.class, args).stream()
                .filter(Objects::nonNull)
                .filter(key -> !key.isBlank())
                .toList();
    }

    private void deleteFilesAfterCommit(List<String> publicImages, List<String> privateImages) {
        if (publicImages.isEmpty() && privateImages.isEmpty()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publicImages.forEach(key -> deleteQuietly(key, false));
                privateImages.forEach(key -> deleteQuietly(key, true));
            }
        });
    }

    private void deleteQuietly(String key, boolean isPrivate) {
        try {
            if (isPrivate) {
                privateImageStorage.deletePrivate(key);
            } else {
                imageStorage.delete(key);
            }
        } catch (RuntimeException exception) {
            // Dữ liệu trong DB đã được xóa; storage key chỉ chứa UUID nên an toàn để log cho xử lý tay.
            log.warn("Could not delete storage object {} of a deleted account ({})", key,
                    exception.getClass().getSimpleName());
        }
    }
}
