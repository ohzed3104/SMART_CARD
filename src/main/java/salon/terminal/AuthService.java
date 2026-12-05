package salon.terminal;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Production-style RBAC (CUSTOMER / STAFF / ADMIN) and one-time top-up confirmation codes. */
final class AuthService {
    private static final HexFormat HEX = HexFormat.of();
    private static final long CHALLENGE_TTL_SECONDS = 120;

    private final SecureRandom random = new SecureRandom();
    private final Map<String, UserAccount> staffUsers = Map.of(
            "staff01", new UserAccount("staff01", "1234", "Thu ngân Lan", "STAFF"),
            "staff02", new UserAccount("staff02", "1234", "Thu ngân Minh", "STAFF"),
            "admin", new UserAccount("admin", "admin123", "Chủ Salon", "ADMIN")
    );
    private final Map<String, SessionInfo> sessions = new ConcurrentHashMap<>();
    private final Map<String, TopupChallenge> challenges = new ConcurrentHashMap<>();

    SessionInfo login(String username, String password) {
        if (username == null || password == null) {
            throw new IllegalArgumentException("Thiếu tên đăng nhập hoặc mật khẩu");
        }
        UserAccount account = staffUsers.get(username.trim().toLowerCase());
        if (account == null || !account.password().equals(password)) {
            throw new IllegalArgumentException("Sai tên đăng nhập hoặc mật khẩu");
        }
        return createSession(account.username(), account.fullName(), account.role(), null, null);
    }

    SessionInfo createCustomerSession(long customerNum, String phone, String fullName) {
        return createSession(phone, fullName, "CUSTOMER", customerNum, phone);
    }

    private SessionInfo createSession(String username, String fullName, String role, Long customerNum, String phone) {
        byte[] raw = new byte[20];
        random.nextBytes(raw);
        String token = HEX.formatHex(raw);
        SessionInfo session = new SessionInfo(token, username, fullName, role, customerNum, phone);
        sessions.put(token, session);
        return session;
    }

    SessionInfo resolve(String token) {
        if (token == null || token.isBlank()) return null;
        return sessions.get(token.trim());
    }

    void logout(String token) {
        if (token != null) sessions.remove(token.trim());
    }

    List<PublicAccount> demoAccounts() {
        return List.of(
                new PublicAccount("staff01", "Thu ngân Lan", "STAFF", "1234"),
                new PublicAccount("staff02", "Thu ngân Minh", "STAFF", "1234"),
                new PublicAccount("admin", "Chủ Salon", "ADMIN", "admin123")
        );
    }

    TopupChallenge createTopupChallenge(
            String cardId, String customerName, int amount, String paymentMethod, String note, SessionInfo actor
    ) {
        cleanupExpiredChallenges();
        String method = ("TRANSFER".equalsIgnoreCase(paymentMethod)) ? "TRANSFER" : "CASH";
        byte[] idBytes = new byte[8];
        random.nextBytes(idBytes);
        String challengeId = HEX.formatHex(idBytes);
        int num = 1000 + random.nextInt(9000);
        String code = "NAP-" + num;
        long expiresAt = Instant.now().getEpochSecond() + CHALLENGE_TTL_SECONDS;
        TopupChallenge challenge = new TopupChallenge(
                challengeId,
                code,
                cardId,
                customerName,
                amount,
                method,
                note == null ? "" : note.trim(),
                actor.username(),
                actor.fullName(),
                expiresAt
        );
        challenges.put(challengeId, challenge);
        return challenge;
    }

    TopupChallenge consumeTopupChallenge(
            String challengeId, String inputCode, String cardId, int amount, SessionInfo actor
    ) {
        cleanupExpiredChallenges();
        if (challengeId == null || challengeId.isBlank() || inputCode == null || inputCode.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập mã xác nhận phiếu thu");
        }
        TopupChallenge challenge = challenges.get(challengeId.trim());
        if (challenge == null) {
            throw new IllegalArgumentException("Mã xác nhận không tồn tại hoặc đã sử dụng");
        }
        if (Instant.now().getEpochSecond() > challenge.expiresAtEpoch()) {
            challenges.remove(challengeId.trim());
            throw new IllegalArgumentException("Mã xác nhận đã hết hạn (2 phút). Hãy tạo phiếu mới");
        }
        if (!challenge.staffId().equals(actor.username())) {
            throw new IllegalArgumentException("Phiếu xác nhận thuộc về nhân viên khác");
        }
        if (!challenge.cardId().equals(cardId) || challenge.amount() != amount) {
            throw new IllegalArgumentException("Thông tin thẻ hoặc số tiền không khớp phiếu thu");
        }
        if (!challenge.code().equalsIgnoreCase(inputCode.trim())) {
            throw new IllegalArgumentException("Mã xác nhận không chính xác");
        }
        challenges.remove(challengeId.trim());
        return challenge;
    }

    private void cleanupExpiredChallenges() {
        long now = Instant.now().getEpochSecond();
        challenges.entrySet().removeIf(e -> now > e.getValue().expiresAtEpoch());
    }

    private record UserAccount(String username, String password, String fullName, String role) {}

    record PublicAccount(String username, String fullName, String role, String demoPassword) {}

    record SessionInfo(
            String token,
            String username,
            String fullName,
            String role,
            Long customerNum,
            String phone
    ) {
        boolean isAdmin() {
            return "ADMIN".equals(role);
        }

        boolean isStaffOrAdmin() {
            return "STAFF".equals(role) || "ADMIN".equals(role);
        }

        boolean isCustomer() {
            return "CUSTOMER".equals(role) && customerNum != null;
        }
    }

    record TopupChallenge(
            String challengeId,
            String code,
            String cardId,
            String customerName,
            int amount,
            String paymentMethod,
            String note,
            String staffId,
            String staffName,
            long expiresAtEpoch
    ) {}
}
