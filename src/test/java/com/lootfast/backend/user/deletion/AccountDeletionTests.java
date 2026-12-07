package com.lootfast.backend.user.deletion;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lootfast.backend.auth.service.JwtService;
import com.lootfast.backend.common.email.EmailDeliveryResult;
import com.lootfast.backend.common.exception.ApiException;
import com.lootfast.backend.common.exception.ErrorCode;
import com.lootfast.backend.common.storage.ImageStorage;
import com.lootfast.backend.common.storage.PrivateImageStorage;
import com.lootfast.backend.deal.dto.CreateMerchantDealRequest;
import com.lootfast.backend.deal.entity.Deal;
import com.lootfast.backend.deal.entity.DealStatus;
import com.lootfast.backend.deal.repository.DealRepository;
import com.lootfast.backend.deal.service.MerchantDealService;
import com.lootfast.backend.merchant.entity.MerchantProfile;
import com.lootfast.backend.merchant.repository.MerchantProfileRepository;
import com.lootfast.backend.notification.outbox.EmailOutboxService;
import com.lootfast.backend.notification.outbox.EmailOutboxStore;
import com.lootfast.backend.order.dto.CreateOrderRequest;
import com.lootfast.backend.order.entity.CustomerOrder;
import com.lootfast.backend.order.entity.OrderStatus;
import com.lootfast.backend.order.entity.PaymentMethod;
import com.lootfast.backend.order.repository.OrderRepository;
import com.lootfast.backend.order.service.OrderService;
import com.lootfast.backend.review.dto.ReviewRequests;
import com.lootfast.backend.review.service.StoreReviewService;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.entity.UserRole;
import com.lootfast.backend.user.entity.UserStatus;
import com.lootfast.backend.user.repository.UserRepository;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;

/**
 * Yêu cầu xóa tài khoản, duyệt/ẩn danh hóa và báo cáo đánh giá trên PostgreSQL thật (Flyway) và
 * Redis thật, vì phần lớn logic là SQL thuần và Lua script.
 */
@SpringBootTest(properties = {"spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate"})
@AutoConfigureMockMvc
abstract class AccountDeletionTests {

    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    static final String PASSWORD = "Secret#Pass123";
    private static final Pattern OTP = Pattern.compile("<h2>(\\d{6})</h2>");

    static {
        REDIS.start();
    }

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired MerchantProfileRepository merchants;
    @Autowired DealRepository deals;
    @Autowired OrderRepository orders;
    @Autowired OrderService orderService;
    @Autowired MerchantDealService dealService;
    @Autowired StoreReviewService reviewService;
    @Autowired JwtService tokens;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired StringRedisTemplate redis;
    @Autowired EmailOutboxService outbox;
    @Autowired EmailOutboxStore outboxStore;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean ImageStorage imageStorage;
    @MockitoBean PrivateImageStorage privateImageStorage;

    User buyer;
    User otherBuyer;
    User merchantUser;
    User admin;
    MerchantProfile merchant;
    Deal deal;

    @BeforeEach
    void setUp() {
        buyer = user(UserRole.BUYER);
        otherBuyer = user(UserRole.BUYER);
        merchantUser = user(UserRole.MERCHANT);
        admin = user(UserRole.ADMIN);
        merchant = new MerchantProfile(merchantUser);
        merchant.updateStoreInformation("Tiệm bánh Cô Ba", "Bánh mì nóng", "BAKERY", "coba@test.local", "0901234567");
        merchant.updateLocation("1 Lê Lợi", "Bến Nghé", "Quận 1", "Hồ Chí Minh", BigDecimal.TEN, BigDecimal.TEN);
        merchant = merchants.saveAndFlush(merchant);
        jdbc.update("""
                insert into merchant_applications(public_id, user_id, business_license_number, license_storage_key,
                    license_format, submission_id, status, submitted_at, reviewed_at, created_at, updated_at)
                values (?, ?, '0312345678', ?, 'pdf', ?, 'APPROVED', now(), now(), now(), now())
                """, UUID.randomUUID(), merchantUser.getId(), "lootfast/merchant-applications/" + UUID.randomUUID(),
                UUID.randomUUID());
        Instant now = Instant.now();
        deal = deals.saveAndFlush(new Deal(merchant, "Bánh mì", "BAKERY", BigDecimal.valueOf(40000),
                BigDecimal.valueOf(20000), 5, "https://example.test/deal.jpg", 10, now.plusSeconds(3600),
                now.plusSeconds(7200), now.minusSeconds(60), now.plusSeconds(7200), DealStatus.ACTIVE));
    }

    User user(UserRole role) {
        return users.saveAndFlush(new User("Nguyễn", "Văn A", UUID.randomUUID() + "@test.local", null,
                passwordEncoder.encode(PASSWORD), role, UserStatus.VERIFIED));
    }

    String bearer(User user) {
        return "Bearer " + tokens.issueAccessToken(user).value();
    }

    CustomerOrder order(User owner, OrderStatus status) {
        var order = new CustomerOrder(owner, deal, 1, PaymentMethod.CASH, UUID.randomUUID(), "fp", Instant.now());
        if (status == OrderStatus.COMPLETED) {
            order.complete(Instant.now());
        }
        return orders.saveAndFlush(order);
    }

    ResultActions requestDeletion(User user) throws Exception {
        return mvc.perform(post("/api/v1/me/account-deletion-request").header("Authorization", bearer(user))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Không dùng nữa\"}"));
    }

    String requestId(User user) throws Exception {
        String body = requestDeletion(user).andReturn().getResponse().getContentAsString();
        return json.readTree(body).at("/data/id").asText();
    }

    ResultActions admin(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", bearer(admin)).contentType(MediaType.APPLICATION_JSON));
    }

    ResultActions publicOtp(String email, String ip) throws Exception {
        return mvc.perform(post("/api/v1/public/account-deletion/otp").with(remote(ip))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("email", email))));
    }

    ResultActions publicRequest(String email, String otp) throws Exception {
        return mvc.perform(post("/api/v1/public/account-deletion/requests")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "otp", otp))));
    }

    static org.springframework.test.web.servlet.request.RequestPostProcessor remote(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    static String randomIp() {
        var random = java.util.concurrent.ThreadLocalRandom.current();
        return "10." + random.nextInt(256) + "." + random.nextInt(256) + "." + random.nextInt(1, 255);
    }

    long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    long accountMails(String email, String subjectPrefix) {
        return count("select count(*) from email_outbox where preference_category = 'ACCOUNT'"
                + " and recipient_email = ? and subject like ?", email, subjectPrefix + "%");
    }

    String latestOtp(String email) {
        String body = jdbc.queryForObject("""
                select html_body from email_outbox
                where preference_category = 'ACCOUNT' and recipient_email = ? and subject like 'Mã xác nhận%'
                order by created_at desc limit 1
                """, String.class, email);
        var matcher = OTP.matcher(body);
        assertTrue(matcher.find());
        return matcher.group(1);
    }

    static void error(ErrorCode code, Runnable work) {
        assertEquals(code, assertThrows(ApiException.class, work::run).getErrorCode());
    }

    // ---------------------------------------------------------------- yêu cầu trong app

    @Test
    void userCreatesReusesCancelsAndRecreatesRequest() throws Exception {
        mvc.perform(get("/api/v1/me/account-deletion-request").header("Authorization", bearer(buyer)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"data\":null")));

        String body = requestDeletion(buyer).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        var data = json.readTree(body).get("data");
        Instant requestedAt = Instant.parse(data.get("requestedAt").asText());
        assertEquals(requestedAt.plus(30, ChronoUnit.DAYS), Instant.parse(data.get("dueAt").asText()));

        // Gửi lại khi đang PENDING: trả lại đúng yêu cầu cũ, không tạo thêm và không gửi mail lần hai.
        requestDeletion(buyer).andExpect(jsonPath("$.data.id").value(data.get("id").asText()));
        assertEquals(1, count("select count(*) from account_deletion_requests where user_id = ?", buyer.getId()));
        assertEquals(1, accountMails(buyer.getEmail(), "LootFast đã nhận"));
        assertEquals(1, accountMails(admin.getEmail(), "[LootFast] Yêu cầu xóa"));

        mvc.perform(get("/api/v1/me/account-deletion-request").header("Authorization", bearer(buyer)))
                .andExpect(jsonPath("$.data.id").value(data.get("id").asText()));
        mvc.perform(delete("/api/v1/me/account-deletion-request").header("Authorization", bearer(buyer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("CANCELLED"));
        mvc.perform(delete("/api/v1/me/account-deletion-request").header("Authorization", bearer(buyer)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_DELETION_NOT_FOUND"));

        String second = requestId(buyer);
        assertTrue(!second.equals(data.get("id").asText()));
        assertEquals(1, count("select count(*) from account_deletion_requests where user_id = ? and status = 'PENDING'",
                buyer.getId()));
    }

    @Test
    void adminCannotRequestSelfDeletion() throws Exception {
        requestDeletion(admin).andExpect(status().isForbidden());
        publicOtp(admin.getEmail(), randomIp()).andExpect(status().isAccepted());
        assertEquals(0, accountMails(admin.getEmail(), "Mã xác nhận"));
    }

    // ---------------------------------------------------------------- yêu cầu trên web

    @Test
    void webRequestRequiresValidOtp() throws Exception {
        String email = buyer.getEmail();
        publicOtp(email.toUpperCase(), randomIp()).andExpect(status().isAccepted());
        String otp = latestOtp(email);
        String wrong = otp.equals("123456") ? "654321" : "123456";

        publicRequest(email, wrong).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OTP_INVALID"));
        publicRequest(email, otp).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.dueAt").exists());
        // Mã chỉ dùng một lần.
        publicRequest(email, otp).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OTP_INVALID"));
        assertEquals("WEB", jdbc.queryForObject(
                "select source from account_deletion_requests where user_id = ?", String.class, buyer.getId()));
    }

    @Test
    void expiredOtpIsRejected() throws Exception {
        publicOtp(buyer.getEmail(), randomIp()).andExpect(status().isAccepted());
        String otp = latestOtp(buyer.getEmail());
        // Redis tự xóa key khi hết TTL 5 phút; xóa key mô phỏng đúng trạng thái đó.
        redis.delete("otp:account-deletion:" + buyer.getEmail());
        publicRequest(buyer.getEmail(), otp).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OTP_INVALID"));
        assertEquals(0, count("select count(*) from account_deletion_requests where user_id = ?", buyer.getId()));
    }

    @Test
    void signupOtpCannotConfirmDeletion() throws Exception {
        redis.opsForHash().putAll("otp:register:" + buyer.getEmail(), Map.of("hash", "x", "attempts", "0"));
        publicRequest(buyer.getEmail(), "123456").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OTP_INVALID"));
    }

    @Test
    void unknownEmailStillGets202WithoutMail() throws Exception {
        String email = "nobody-" + UUID.randomUUID() + "@test.local";
        publicOtp(email, randomIp()).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.success").value(true));
        assertEquals(0, count("select count(*) from email_outbox where recipient_email = ?", email));
        publicRequest(email, "123456").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OTP_INVALID"));
    }

    @Test
    void otpRequestsAreRateLimitedPerEmailAndPerIp() throws Exception {
        String ip = randomIp();
        publicOtp(buyer.getEmail(), ip).andExpect(status().isAccepted());
        publicOtp(buyer.getEmail(), ip).andExpect(status().isAccepted());
        assertEquals(1, accountMails(buyer.getEmail(), "Mã xác nhận"), "60s cooldown per email");

        String sharedIp = randomIp();
        long mails = 0;
        for (int i = 0; i < 12; i++) {
            String email = user(UserRole.BUYER).getEmail();
            publicOtp(email, sharedIp).andExpect(status().isAccepted());
            mails += accountMails(email, "Mã xác nhận");
        }
        assertEquals(10, mails, "10 requests per hour per IP");
    }

    // ---------------------------------------------------------------- chặn hành động khi đang chờ xóa

    @Test
    void pendingDeletionBlocksNewOrdersAndDeals() throws Exception {
        requestDeletion(buyer).andExpect(status().isOk());
        error(ErrorCode.ACCOUNT_DELETION_PENDING, () -> orderService.reserve(buyer.getId().toString(),
                UUID.randomUUID(), new CreateOrderRequest(deal.getPublicId(), 1, PaymentMethod.CASH)));

        requestDeletion(merchantUser).andExpect(status().isOk());
        Instant now = Instant.now();
        var request = new CreateMerchantDealRequest("Bánh bao", "BAKERY", BigDecimal.valueOf(30000),
                BigDecimal.valueOf(15000), 3, 5, now.plusSeconds(600), now.plusSeconds(3600));
        error(ErrorCode.ACCOUNT_DELETION_PENDING, () -> dealService.create(merchantUser.getId().toString(), request));
        error(ErrorCode.ACCOUNT_DELETION_PENDING, () -> dealService.publish(merchantUser.getId().toString(),
                deal.getPublicId()));

        // Vẫn đăng nhập được để xem trạng thái / hủy yêu cầu.
        mvc.perform(post("/api/v1/auth/signin").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", buyer.getEmail(), "password", PASSWORD))))
                .andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- admin duyệt

    @Test
    void approveIsBlockedWhileObligationsAreOpen() throws Exception {
        order(buyer, OrderStatus.RESERVED);
        String buyerRequest = requestId(buyer);
        String merchantRequest = requestId(merchantUser);

        admin(get("/api/v1/admin/account-deletions/" + buyerRequest)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roles", hasItem("BUYER")))
                .andExpect(jsonPath("$.data.blockers[0].type").value("BUYER_ACTIVE_ORDERS"))
                .andExpect(jsonPath("$.data.blockers[0].count").value(1));
        admin(post("/api/v1/admin/account-deletions/" + buyerRequest + "/approve"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("DELETION_BLOCKED"));

        admin(get("/api/v1/admin/account-deletions?status=PENDING&page=0&size=50")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[?(@.id=='" + merchantRequest + "')].blockerTypes[*]",
                        hasItem("MERCHANT_ACTIVE_DEALS")));
        admin(post("/api/v1/admin/account-deletions/" + merchantRequest + "/approve"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("DELETION_BLOCKED"));

        // Bị chặn thì không có gì thay đổi.
        assertEquals(buyer.getEmail(), jdbc.queryForObject("select email from users where id = ?", String.class,
                buyer.getId()));
        assertEquals("PENDING", jdbc.queryForObject("select status from account_deletion_requests where public_id = ?",
                String.class, UUID.fromString(buyerRequest)));
    }

    @Test
    void approveRemovesBuyerPersonalDataAndPreventsSignIn() throws Exception {
        var completed = order(buyer, OrderStatus.COMPLETED);
        var review = reviewService.create(buyer.getId().toString(), completed.getPublicId(),
                new ReviewRequests.Create(5, "Bánh ngon, chị Lan bán hàng dễ thương")).review();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("""
                insert into user_profiles(user_id, display_name, avatar_url, avatar_storage_key, pickup_area,
                    created_at, updated_at) values (?, 'Nguyễn Văn A', 'https://x/avatar.jpg', ?, 'Quận 1', ?, ?)
                """, buyer.getId(), "lootfast/user-avatars/" + buyer.getPublicId(), now, now);
        jdbc.update("insert into user_profile_favorite_categories(user_profile_id, category_code)"
                + " select id, 'BAKERY' from user_profiles where user_id = ?", buyer.getId());
        jdbc.update("""
                insert into auth_sessions(id, user_id, refresh_token_hash, expires_at, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), buyer.getId(), UUID.randomUUID().toString().replace("-", ""),
                Timestamp.from(Instant.now().plus(Duration.ofDays(30))), now, now);
        jdbc.update("""
                insert into external_auth_identities(user_id, provider, provider_subject, provider_email,
                    created_at, last_login_at) values (?, 'GOOGLE', ?, ?, ?, ?)
                """, buyer.getId(), UUID.randomUUID().toString(), buyer.getEmail(), now, now);
        jdbc.update("insert into user_favorites(user_id, favorite_type, merchant_profile_id, created_at)"
                + " values (?, 'STORE', ?, ?)", buyer.getId(), merchant.getId(), now);
        jdbc.update("""
                insert into buyer_saved_filters(id, user_id, name, latitude, longitude, radius_km, created_at, updated_at)
                values (?, ?, 'Gần nhà', 10.77, 106.70, 2, ?, ?)
                """, UUID.randomUUID(), buyer.getId(), now, now);
        jdbc.update("insert into notification_preferences(user_id, created_at, updated_at) values (?, ?, ?)",
                buyer.getId(), now, now);
        jdbc.update("""
                insert into notifications(public_id, recipient_user_id, type, match_reason, deal_public_id,
                    store_public_id, title, message, created_at)
                values (?, ?, 'MATCHING_DEAL', 'BIG_DISCOUNT', ?, ?, 'Deal', 'Deal gần bạn', ?)
                """, UUID.randomUUID(), buyer.getId(), deal.getPublicId(), merchantUser.getPublicId(), now);
        String oldToken = bearer(buyer);
        String originalEmail = buyer.getEmail();
        String id = requestId(buyer);

        admin(post("/api/v1/admin/account-deletions/" + id + "/approve")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.account.status").value("DELETED"));

        var row = jdbc.queryForMap("select * from users where id = ?", buyer.getId());
        assertTrue(((String) row.get("email")).matches("deleted-[0-9a-f-]{36}@deleted\\.invalid"));
        assertEquals("", row.get("first_name"));
        assertEquals("", row.get("last_name"));
        assertNull(row.get("phone_number"));
        assertNull(row.get("password_hash"));
        assertEquals("DELETED", row.get("status"));
        assertEquals("ACCOUNT_DELETED", row.get("lock_reason"));
        var profile = jdbc.queryForMap("select * from user_profiles where user_id = ?", buyer.getId());
        assertEquals("Người dùng đã xóa", profile.get("display_name"));
        assertNull(profile.get("avatar_url"));
        assertNull(profile.get("pickup_area"));
        for (String table : new String[] {"auth_sessions", "external_auth_identities", "user_favorites",
                "buyer_saved_filters", "notification_preferences"}) {
            assertEquals(0, count("select count(*) from " + table + " where user_id = ?", buyer.getId()), table);
        }
        assertEquals(0, count("select count(*) from notifications where recipient_user_id = ?", buyer.getId()));
        assertEquals(0, count("select count(*) from user_profile_favorite_categories c join user_profiles p"
                + " on p.id = c.user_profile_id where p.user_id = ?", buyer.getId()));
        assertEquals(0, count("select count(*) from users where email = ?", originalEmail));

        // Đơn cũ giữ lại cho đối soát; đánh giá còn số sao nhưng không còn nội dung hay tên thật.
        assertEquals(1, count("select count(*) from customer_orders where id = ?", completed.getId()));
        assertNull(jdbc.queryForObject("select comment from store_reviews where public_id = ?", String.class,
                review.reviewId()));
        var publicReview = reviewService.publicList(merchantUser.getPublicId(), 0, 20).items().getFirst();
        assertEquals("Người dùng đã xóa", publicReview.authorName());
        assertEquals(5, publicReview.rating());

        verify(imageStorage).delete("lootfast/user-avatars/" + buyer.getPublicId());
        assertEquals(1, accountMails(originalEmail, "Tài khoản LootFast của bạn đã được xóa"));
        assertEquals(1, count("select count(*) from account_admin_audit where target_public_id = ?"
                + " and action = 'DELETION_APPROVED'", buyer.getPublicId()));
        assertNull(jdbc.queryForObject("select reason from account_deletion_requests where public_id = ?",
                String.class, UUID.fromString(id)));

        // Không đăng nhập lại được: JWT cũ bị từ chối, mật khẩu cũ không còn tác dụng.
        mvc.perform(get("/api/v1/me/account-deletion-request").header("Authorization", oldToken))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/signin").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", originalEmail, "password", PASSWORD))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("INVALID_CREDENTIALS"));
        // Email cũ không còn nhận được OTP xóa tài khoản.
        publicOtp(originalEmail, randomIp()).andExpect(status().isAccepted());
        assertEquals(0, accountMails(originalEmail, "Mã xác nhận"));

        // Admin không thể mở khóa tài khoản đã xóa; duyệt lại trả 409.
        admin(post("/api/v1/admin/users/" + buyer.getPublicId() + "/unlock").content("{\"reason\":\"thử\"}"))
                .andExpect(status().isConflict());
        admin(post("/api/v1/admin/account-deletions/" + id + "/approve")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_DELETION_NOT_PENDING"));
    }

    @Test
    void approveTakesMerchantStoreOffline() throws Exception {
        var completed = order(buyer, OrderStatus.COMPLETED);
        jdbc.update("update customer_orders set bank_bin = '970436', bank_name = 'VCB',"
                + " bank_account_number = '0123456789', bank_holder_name = 'NGUYEN VAN A' where id = ?",
                completed.getId());
        jdbc.update("update deals set status = 'DRAFT' where id = ?", deal.getId());
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("""
                insert into merchant_bank_accounts(merchant_profile_id, bank_bin, bank_name, account_number,
                    account_holder_name, created_at, updated_at) values (?, '970436', 'VCB', '0123456789', 'NGUYEN VAN A', ?, ?)
                """, merchant.getId(), now, now);
        jdbc.update("insert into merchant_opening_hours(merchant_profile_id, day_of_week, opens_at, closes_at)"
                + " values (?, 'MONDAY', '08:00', '20:00')", merchant.getId());
        jdbc.update("update merchant_profiles set logo_storage_key = 'lootfast/merchant-profiles/logo', logo_url = 'x'"
                + " where id = ?", merchant.getId());
        String license = jdbc.queryForObject("select license_storage_key from merchant_applications where user_id = ?",
                String.class, merchantUser.getId());

        admin(post("/api/v1/admin/account-deletions/" + requestId(merchantUser) + "/approve"))
                .andExpect(status().isOk());

        var store = jdbc.queryForMap("select * from merchant_profiles where id = ?", merchant.getId());
        assertEquals("Cửa hàng đã đóng", store.get("store_name"));
        for (String column : new String[] {"contact_email", "contact_phone", "address_line", "latitude",
                "longitude", "logo_url", "logo_storage_key", "description"}) {
            assertNull(store.get(column), column);
        }
        assertEquals("REMOVED", jdbc.queryForObject("select status from deals where id = ?", String.class, deal.getId()));
        assertEquals(0, count("select count(*) from merchant_bank_accounts where merchant_profile_id = ?",
                merchant.getId()));
        assertEquals(0, count("select count(*) from merchant_opening_hours where merchant_profile_id = ?",
                merchant.getId()));
        assertEquals(0, count("select count(*) from merchant_applications where user_id = ?", merchantUser.getId()));
        assertEquals(0, count("select count(*) from customer_orders where merchant_profile_id = ?"
                + " and bank_account_number is not null", merchant.getId()));
        assertEquals(1, count("select count(*) from customer_orders where id = ?", completed.getId()));
        verify(privateImageStorage).deletePrivate(license);
        verify(imageStorage).delete("lootfast/merchant-profiles/logo");
        mvc.perform(get("/api/v1/stores/" + merchantUser.getPublicId())).andExpect(status().isNotFound());
    }

    @Test
    void rejectRequiresReasonAndNotifiesUser() throws Exception {
        String id = requestId(buyer);
        admin(post("/api/v1/admin/account-deletions/" + id + "/reject").content("{\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
        admin(post("/api/v1/admin/account-deletions/" + id + "/reject")
                .content("{\"reason\":\"Còn khiếu nại <đang mở>\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.rejectReason").value("Còn khiếu nại <đang mở>"));
        assertEquals(1, accountMails(buyer.getEmail(), "Yêu cầu xóa tài khoản LootFast chưa"));
        assertTrue(jdbc.queryForObject("select html_body from email_outbox where recipient_email = ?"
                        + " and subject like 'Yêu cầu xóa tài khoản LootFast chưa%'", String.class, buyer.getEmail())
                .contains("&lt;đang mở&gt;"));
        assertEquals(1, count("select count(*) from account_admin_audit where target_public_id = ?"
                + " and action = 'DELETION_REJECTED'", buyer.getPublicId()));
        // Người dùng vẫn dùng bình thường và có thể gửi lại yêu cầu.
        requestDeletion(buyer).andExpect(jsonPath("$.data.status").value("PENDING"));
    }

    @Test
    void accountMailIsRedactedAfterDelivery() {
        jdbc.update("update email_outbox set status = 'CANCELLED' where status = 'PENDING'");
        UUID id = new TransactionTemplate(transactions).execute(tx ->
                outbox.enqueueAccountEmail("secret@test.local", "Mã xác nhận xóa tài khoản LootFast", "<h2>111111</h2>"));
        var job = outboxStore.claim(Duration.ofMinutes(1)).orElseThrow();
        assertEquals(id, job.id());
        assertTrue(outboxStore.finish(job, EmailDeliveryResult.accepted()));
        var row = jdbc.queryForMap("select * from email_outbox where id = ?", id);
        assertEquals("SENT", row.get("status"));
        assertEquals("", row.get("html_body"));
        assertEquals("redacted@deleted.invalid", row.get("recipient_email"));
    }

    // ---------------------------------------------------------------- báo cáo đánh giá

    @Test
    void reviewReportsAreUniqueAndHideReviewResolvesThem() throws Exception {
        var completed = order(buyer, OrderStatus.COMPLETED);
        UUID review = reviewService.create(buyer.getId().toString(), completed.getPublicId(),
                new ReviewRequests.Create(1, "Spam spam")).review().reviewId();
        String url = "/api/v1/reviews/" + review + "/reports";

        mvc.perform(post(url).header("Authorization", bearer(otherBuyer)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"SPAM\",\"note\":\"Quảng cáo\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("OPEN"));
        mvc.perform(post(url).header("Authorization", bearer(otherBuyer)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"OFFENSIVE\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("ALREADY_REPORTED"));
        mvc.perform(post(url).header("Authorization", bearer(buyer)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"SPAM\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("REVIEW_NOT_ALLOWED"));
        mvc.perform(post(url).header("Authorization", bearer(merchantUser)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"FALSE_INFORMATION\"}"))
                .andExpect(status().isOk());

        admin(get("/api/v1/admin/review-reports?status=OPEN&page=0&size=50")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[?(@.reviewId=='" + review + "')].reportCount", hasItem(2)))
                .andExpect(jsonPath("$.data.items[?(@.reviewId=='" + review + "')].reasons.SPAM", hasItem(1)));

        admin(post("/api/v1/admin/review-reports/" + review + "/resolve")
                .content("{\"action\":\"HIDE_REVIEW\",\"note\":\"Nội dung quảng cáo\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewHidden").value(true))
                .andExpect(jsonPath("$.data.resolvedReports").value(2));

        assertTrue(jdbc.queryForObject("select hidden from store_reviews where public_id = ?", Boolean.class, review));
        assertEquals(0, reviewService.publicList(merchantUser.getPublicId(), 0, 20).totalElements());
        assertEquals(1, reviewService.history(admin.getId().toString(), review, 0, 20).totalElements());
        assertEquals(0, count("select count(*) from review_reports r join store_reviews s on s.id = r.review_id"
                + " where s.public_id = ? and r.status = 'OPEN'", review));
        // Đánh giá đã ẩn không nhận báo cáo mới.
        mvc.perform(post(url).header("Authorization", bearer(user(UserRole.BUYER)))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"SPAM\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void dismissClosesReportsWithoutHidingReview() throws Exception {
        var completed = order(buyer, OrderStatus.COMPLETED);
        UUID review = reviewService.create(buyer.getId().toString(), completed.getPublicId(),
                new ReviewRequests.Create(4, "Ổn")).review().reviewId();
        mvc.perform(post("/api/v1/reviews/" + review + "/reports").header("Authorization", bearer(otherBuyer))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"OTHER\"}")).andExpect(status().isOk());
        admin(post("/api/v1/admin/review-reports/" + review + "/resolve").content("{\"action\":\"DISMISS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewHidden").value(false))
                .andExpect(jsonPath("$.data.resolvedReports").value(1));
        assertEquals(1, reviewService.publicList(merchantUser.getPublicId(), 0, 20).totalElements());
    }
}
