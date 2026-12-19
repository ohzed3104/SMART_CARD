package salon.terminal;

import com.google.gson.Gson;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Customer mobile app backend: registration/login, salon bookings, and automated SePay VietQR top-ups. */
final class CustomerPortalService {
    private static final HexFormat HEX = HexFormat.of();
    private static final Gson GSON = new Gson();
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final Pattern ORDER_CODE_PATTERN = Pattern.compile("ROSE\\d{4,6}", Pattern.CASE_INSENSITIVE);
    static final List<String> STYLISTS = List.of("Stylist Linh Đan", "Stylist Minh Quân", "Stylist Thảo Vy", "Bất kỳ thợ trống");

    private final SecureRandom random = new SecureRandom();
    private final CardFleetService fleet;
    private final AuthService auth;
    private final PostgresMirror postgres;

    private final Map<String, CustomerAccount> accountsByPhone = new LinkedHashMap<>();
    private final Map<String, BookingRecord> bookings = new LinkedHashMap<>();
    private final Map<String, SepayOrder> ordersByCode = new LinkedHashMap<>();
    private final Set<String> processedSepayTxIds = ConcurrentHashMap.newKeySet();

    private final String sepayBank;
    private final String sepayAccount;
    private final String sepayAccountName;
    private final String sepayApiKey;

    CustomerPortalService(CardFleetService fleet, AuthService auth, PostgresMirror postgres) {
        this.fleet = fleet;
        this.auth = auth;
        this.postgres = postgres;
        this.sepayBank = postgres.envValue("SEPAY_BANK", "MBBank");
        this.sepayAccount = postgres.envValue("SEPAY_ACCOUNT", "0123456789");
        this.sepayAccountName = postgres.envValue("SEPAY_ACCOUNT_NAME", "ROSE HAIR SALON");
        this.sepayApiKey = postgres.envValue("SEPAY_API_KEY", "sepay_demo_secret_key");
    }

    synchronized void seedDefaultAccounts() {
        if (!accountsByPhone.isEmpty()) return;
        seedAccount("0901234567", "123456", 21L, "Nguyễn Minh Anh");
        seedAccount("0907654321", "123456", 22L, "Trần Gia Huy");
    }

    private void seedAccount(String phone, String rawPassword, long customerNum, String fullName) {
        String salt = randomHex(16);
        String hash = sha256(salt + ":" + rawPassword);
        CustomerAccount acc = new CustomerAccount(phone, hash, salt, customerNum, fullName);
        accountsByPhone.put(phone, acc);
        postgres.mirrorCustomerAccount(phone, hash, salt, customerNum, fullName);
    }

    synchronized AuthService.SessionInfo register(String phone, String password, String fullName, String branchCode) throws Exception {
        seedDefaultAccounts();
        String p = normalizePhone(phone);
        if (accountsByPhone.containsKey(p)) {
            throw new IllegalArgumentException("Số điện thoại này đã được đăng ký");
        }
        if (password == null || password.length() < 6) {
            throw new IllegalArgumentException("Mật khẩu cần tối thiểu 6 ký tự");
        }
        if (fullName == null || fullName.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập họ và tên");
        }
        String unit = normalizeBranchCode(branchCode);
        CardFleetService.CardState card = fleet.issueCard(fullName.trim(), unit, 0, 1_000_000, "654321", p, fullName.trim());
        String salt = randomHex(16);
        String hash = sha256(salt + ":" + password);
        CustomerAccount acc = new CustomerAccount(p, hash, salt, card.customerNum(), card.name());
        accountsByPhone.put(p, acc);
        postgres.mirrorCustomerAccount(p, hash, salt, acc.customerNum(), acc.fullName());
        return auth.createCustomerSession(acc.customerNum(), acc.phone(), acc.fullName());
    }

    synchronized AuthService.SessionInfo login(String phone, String password) {
        seedDefaultAccounts();
        String p = normalizePhone(phone);
        CustomerAccount acc = accountsByPhone.get(p);
        if (acc == null || password == null) {
            throw new IllegalArgumentException("Sai số điện thoại hoặc mật khẩu");
        }
        String candidate = sha256(acc.salt() + ":" + password);
        if (!MessageDigest.isEqual(candidate.getBytes(StandardCharsets.UTF_8), acc.passwordHash().getBytes(StandardCharsets.UTF_8))) {
            throw new IllegalArgumentException("Sai số điện thoại hoặc mật khẩu");
        }
        return auth.createCustomerSession(acc.customerNum(), acc.phone(), acc.fullName());
    }

    synchronized CustomerDashboardPayload customerDashboard(long customerNum, String phone) throws Exception {
        CardFleetService.CardState card = fleet.findCardByCustomerNum(customerNum);
        List<BookingRecord> myBookings = new ArrayList<>();
        for (BookingRecord b : bookings.values()) {
            if (b.customerNum() == customerNum) myBookings.add(b);
        }
        List<SepayOrder> myOrders = new ArrayList<>();
        for (SepayOrder o : ordersByCode.values()) {
            if (o.customerNum() == customerNum) myOrders.add(o);
        }
        return new CustomerDashboardPayload(
                phone,
                card,
                CardFleetService.CATALOG,
                CardFleetService.POS_MENU,
                STYLISTS,
                CardFleetService.BRANCHES,
                myBookings,
                myOrders,
                fleet.transactionsForCustomer(customerNum)
        );
    }

    synchronized BookingRecord createBooking(
            long customerNum, List<Integer> serviceIds, String stylist, String branchCode, String appointmentTime, String note
    ) throws Exception {
        if (serviceIds == null || serviceIds.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng chọn ít nhất 1 dịch vụ");
        }
        if (appointmentTime == null || appointmentTime.isBlank()) {
            throw new IllegalArgumentException("Vui lòng chọn ngày giờ hẹn");
        }
        CardFleetService.CardState card = fleet.findCardByCustomerNum(customerNum);
        List<CardFleetService.SalonMenuItem> picked = new ArrayList<>();
        int total = 0;
        int eligible = 0;
        for (Integer id : serviceIds) {
            for (CardFleetService.SalonMenuItem item : CardFleetService.POS_MENU) {
                if (item.id() == id) {
                    picked.add(item);
                    total += item.price();
                    if (item.eligibleForPoints()) eligible += item.price();
                }
            }
        }
        if (picked.isEmpty()) throw new IllegalArgumentException("Dịch vụ đã chọn không hợp lệ");
        String id = "BK-" + randomHex(4).toUpperCase();
        String chosenStylist = (stylist == null || stylist.isBlank()) ? STYLISTS.get(0) : stylist.trim();
        String unit = normalizeBranchCode(branchCode);
        String branchName = resolveBranchName(unit);
        String cleanNote = note == null ? "" : note.trim();
        BookingRecord rec = new BookingRecord(
                id,
                customerNum,
                card.cardId(),
                card.name(),
                picked,
                total,
                eligible,
                chosenStylist,
                unit,
                branchName,
                appointmentTime.trim(),
                "CONFIRMED",
                cleanNote,
                LocalDateTime.now().format(TS_FMT)
        );
        bookings.put(id, rec);
        postgres.mirrorBooking(
                rec.id(), rec.customerNum(), rec.cardId(), rec.customerName(), GSON.toJson(picked),
                rec.totalAmount(), rec.eligibleAmount(), rec.stylist(), rec.branchCode(), rec.appointmentTime(), rec.status(), rec.note()
        );
        return rec;
    }

    synchronized BookingRecord cancelBooking(long customerNum, String bookingId) {
        BookingRecord existing = bookings.get(bookingId);
        if (existing == null || existing.customerNum() != customerNum) {
            throw new IllegalArgumentException("Không tìm thấy lịch hẹn của bạn");
        }
        if (!"CONFIRMED".equals(existing.status())) {
            throw new IllegalStateException("Chỉ có thể hủy lịch hẹn đang chờ thực hiện");
        }
        BookingRecord updated = existing.withStatus("CANCELLED");
        bookings.put(bookingId, updated);
        postgres.mirrorBooking(
                updated.id(), updated.customerNum(), updated.cardId(), updated.customerName(),
                GSON.toJson(updated.services()), updated.totalAmount(), updated.eligibleAmount(),
                updated.stylist(), updated.branchCode(), updated.appointmentTime(), updated.status(), updated.note()
        );
        return updated;
    }

    synchronized BookingRecord completeBooking(String bookingId) {
        BookingRecord existing = bookings.get(bookingId);
        if (existing == null) throw new IllegalArgumentException("Không tìm thấy lịch hẹn");
        BookingRecord updated = existing.withStatus("COMPLETED");
        bookings.put(bookingId, updated);
        postgres.mirrorBooking(
                updated.id(), updated.customerNum(), updated.cardId(), updated.customerName(),
                GSON.toJson(updated.services()), updated.totalAmount(), updated.eligibleAmount(),
                updated.stylist(), updated.branchCode(), updated.appointmentTime(), updated.status(), updated.note()
        );
        return updated;
    }

    synchronized List<BookingRecord> allBookings() {
        List<BookingRecord> list = new ArrayList<>(bookings.values());
        java.util.Collections.reverse(list);
        return list;
    }

    synchronized SepayOrder createSepayOrder(long customerNum, int amount) throws Exception {
        CardFleetService.CardState card = fleet.findCardByCustomerNum(customerNum);
        if (card.revoked() || card.reportedLost()) {
            throw new IllegalStateException("Thẻ đang bị khóa hoặc thu hồi, không thể tạo lệnh nạp");
        }
        if (amount < 10_000 || amount > card.limit()) {
            throw new IllegalArgumentException("Số tiền nạp SePay từ 10.000 đến " + card.limit() + " đồng");
        }
        if ((long) card.balance() + amount > card.limit()) {
            throw new IllegalArgumentException("Số dư sau nạp sẽ vượt hạn mức ví " + card.limit() + " đồng");
        }
        String orderCode;
        do {
            orderCode = "ROSE" + (10000 + random.nextInt(90000));
        } while (ordersByCode.containsKey(orderCode));

        String id = "SP-" + randomHex(4).toUpperCase();
        String qrUrl = "https://qr.sepay.vn/img?acc=" + enc(sepayAccount)
                + "&bank=" + enc(sepayBank)
                + "&amount=" + amount
                + "&des=" + enc(orderCode);
        SepayOrder order = new SepayOrder(
                id, orderCode, customerNum, card.cardId(), card.name(), amount,
                "PENDING", null, sepayBank, sepayAccount, sepayAccountName, qrUrl,
                LocalDateTime.now().format(TS_FMT), null
        );
        ordersByCode.put(orderCode, order);
        postgres.mirrorSepayOrder(id, orderCode, customerNum, card.cardId(), amount, "PENDING", null, qrUrl);
        return order;
    }

    synchronized SepayOrder getOrderForCustomer(long customerNum, String orderCode) {
        SepayOrder order = ordersByCode.get(orderCode == null ? "" : orderCode.trim().toUpperCase());
        if (order == null || order.customerNum() != customerNum) {
            throw new IllegalArgumentException("Không tìm thấy đơn nạp tiền");
        }
        return order;
    }

    synchronized List<SepayOrder> allSepayOrders() {
        List<SepayOrder> list = new ArrayList<>(ordersByCode.values());
        java.util.Collections.reverse(list);
        return list;
    }

    boolean verifySepayApiKey(String authHeader) {
        if (authHeader == null || authHeader.isBlank()) return false;
        String trimmed = authHeader.trim();
        String provided = trimmed.regionMatches(true, 0, "Apikey ", 0, 7)
                ? trimmed.substring(7).trim()
                : trimmed;
        return MessageDigest.isEqual(
                provided.getBytes(StandardCharsets.UTF_8),
                sepayApiKey.getBytes(StandardCharsets.UTF_8)
        );
    }

    /** Real SePay Webhook handler (https://docs.sepay.vn/tich-hop-webhooks.html). */
    synchronized Map<String, Object> handleSepayWebhook(
            String sepayTxId, String transferType, int transferAmount, String content
    ) throws Exception {
        if (!"in".equalsIgnoreCase(transferType)) {
            return Map.of("success", true, "ignored", true, "reason", "Not incoming transfer");
        }
        if (sepayTxId != null && !sepayTxId.isBlank() && processedSepayTxIds.contains(sepayTxId)) {
            return Map.of("success", true, "duplicate", true);
        }
        if (content == null || content.isBlank()) {
            return Map.of("success", true, "ignored", true, "reason", "Missing transfer content");
        }
        Matcher m = ORDER_CODE_PATTERN.matcher(content.toUpperCase());
        if (!m.find()) {
            return Map.of("success", true, "ignored", true, "reason", "No ROSE order code in content");
        }
        String code = m.group(0);
        SepayOrder order = ordersByCode.get(code);
        if (order == null) {
            return Map.of("success", true, "ignored", true, "reason", "Order not found: " + code);
        }
        if ("PAID".equals(order.status())) {
            return Map.of("success", true, "duplicate", true, "orderCode", code);
        }
        if (transferAmount < order.amount()) {
            return Map.of("success", false, "reason", "Transfer amount smaller than order amount");
        }

        String txRef = (sepayTxId == null || sepayTxId.isBlank()) ? ("SEPAY-" + randomHex(4).toUpperCase()) : sepayTxId;
        // Always credit the customer's current active card (handles card re-issuance safely)
        CardFleetService.CardState activeCard = fleet.findCardByCustomerNum(order.customerNum());
        CardFleetService.CardState updatedCard = fleet.creditFromSePay(activeCard.cardId(), order.amount(), code, txRef);
        processedSepayTxIds.add(txRef);
        SepayOrder paid = order.markPaid(activeCard.cardId(), txRef, LocalDateTime.now().format(TS_FMT));
        ordersByCode.put(code, paid);
        postgres.mirrorSepayOrder(
                paid.id(), paid.orderCode(), paid.customerNum(), paid.cardId(), paid.amount(),
                "PAID", txRef, paid.qrUrl()
        );
        return Map.of(
                "success", true,
                "orderCode", code,
                "sepayTxId", txRef,
                "balance", updatedCard.balance()
        );
    }

    synchronized void rebindCardForCustomer(long customerNum, String newCardId) {
        for (Map.Entry<String, BookingRecord> entry : bookings.entrySet()) {
            BookingRecord b = entry.getValue();
            if (b.customerNum() == customerNum && "CONFIRMED".equals(b.status())) {
                BookingRecord updated = b.withCardId(newCardId);
                entry.setValue(updated);
                postgres.mirrorBooking(
                        updated.id(), updated.customerNum(), updated.cardId(), updated.customerName(),
                        GSON.toJson(updated.services()), updated.totalAmount(), updated.eligibleAmount(),
                        updated.stylist(), updated.branchCode(), updated.appointmentTime(), updated.status(), updated.note()
                );
            }
        }
        for (Map.Entry<String, SepayOrder> entry : ordersByCode.entrySet()) {
            SepayOrder o = entry.getValue();
            if (o.customerNum() == customerNum && "PENDING".equals(o.status())) {
                SepayOrder updated = o.withCardId(newCardId);
                entry.setValue(updated);
                postgres.mirrorSepayOrder(
                        updated.id(), updated.orderCode(), updated.customerNum(), updated.cardId(),
                        updated.amount(), updated.status(), updated.sepayTxId(), updated.qrUrl()
                );
            }
        }
    }

    synchronized void syncAllToPostgres() {
        for (CustomerAccount acc : accountsByPhone.values()) {
            postgres.mirrorCustomerAccount(acc.phone(), acc.passwordHash(), acc.salt(), acc.customerNum(), acc.fullName());
        }
        for (BookingRecord b : bookings.values()) {
            postgres.mirrorBooking(
                    b.id(), b.customerNum(), b.cardId(), b.customerName(), GSON.toJson(b.services()),
                    b.totalAmount(), b.eligibleAmount(), b.stylist(), b.branchCode(), b.appointmentTime(), b.status(), b.note()
            );
        }
        for (SepayOrder o : ordersByCode.values()) {
            postgres.mirrorSepayOrder(
                    o.id(), o.orderCode(), o.customerNum(), o.cardId(), o.amount(),
                    o.status(), o.sepayTxId(), o.qrUrl()
            );
        }
    }

    private static String normalizePhone(String phone) {
        if (phone == null) throw new IllegalArgumentException("Thiếu số điện thoại");
        String digits = phone.replaceAll("[^0-9]", "");
        if (digits.length() < 9 || digits.length() > 11) {
            throw new IllegalArgumentException("Số điện thoại không hợp lệ (9–11 chữ số)");
        }
        return digits;
    }

    private String randomHex(int bytes) {
        byte[] b = new byte[bytes];
        random.nextBytes(b);
        return HEX.formatHex(b);
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HEX.formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String normalizeBranchCode(String raw) {
        if (raw == null || raw.isBlank()) return "RS01";
        String up = raw.trim().toUpperCase();
        for (CardFleetService.BranchInfo b : CardFleetService.BRANCHES) {
            if (b.code().equals(up)) return b.code();
        }
        return "RS01";
    }

    private static String resolveBranchName(String code) {
        for (CardFleetService.BranchInfo b : CardFleetService.BRANCHES) {
            if (b.code().equals(code)) return b.name();
        }
        return "Hà Nội — Cơ sở 1";
    }

    private record CustomerAccount(String phone, String passwordHash, String salt, long customerNum, String fullName) {}

    record BookingRecord(
            String id,
            long customerNum,
            String cardId,
            String customerName,
            List<CardFleetService.SalonMenuItem> services,
            int totalAmount,
            int eligibleAmount,
            String stylist,
            String branchCode,
            String branchName,
            String appointmentTime,
            String status,
            String note,
            String createdAt
    ) {
        BookingRecord withStatus(String nextStatus) {
            return new BookingRecord(id, customerNum, cardId, customerName, services, totalAmount, eligibleAmount,
                    stylist, branchCode, branchName, appointmentTime, nextStatus, note, createdAt);
        }

        BookingRecord withCardId(String nextCardId) {
            return new BookingRecord(id, customerNum, nextCardId, customerName, services, totalAmount, eligibleAmount,
                    stylist, branchCode, branchName, appointmentTime, status, note, createdAt);
        }
    }

    record SepayOrder(
            String id,
            String orderCode,
            long customerNum,
            String cardId,
            String customerName,
            int amount,
            String status,
            String sepayTxId,
            String bankName,
            String bankAccount,
            String accountName,
            String qrUrl,
            String createdAt,
            String paidAt
    ) {
        SepayOrder markPaid(String activeCardId, String txId, String paidTime) {
            return new SepayOrder(id, orderCode, customerNum, activeCardId, customerName, amount,
                    "PAID", txId, bankName, bankAccount, accountName, qrUrl, createdAt, paidTime);
        }

        SepayOrder withCardId(String nextCardId) {
            return new SepayOrder(id, orderCode, customerNum, nextCardId, customerName, amount,
                    status, sepayTxId, bankName, bankAccount, accountName, qrUrl, createdAt, paidAt);
        }
    }

    record CustomerDashboardPayload(
            String phone,
            CardFleetService.CardState card,
            List<CardFleetService.ServiceItem> redeemCatalog,
            List<CardFleetService.SalonMenuItem> serviceMenu,
            List<String> stylists,
            List<CardFleetService.BranchInfo> branches,
            List<BookingRecord> bookings,
            List<SepayOrder> sepayOrders,
            List<CardFleetService.TxRecord> transactions
    ) {}
}
