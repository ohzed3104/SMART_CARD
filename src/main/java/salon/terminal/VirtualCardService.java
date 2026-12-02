package salon.terminal;

import com.licel.jcardsim.base.Simulator;
import javacard.framework.AID;
import salon.card.SalonApplet;

import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** In-memory demo card backed by the real SalonApplet and jCardSim with full APDU tracing. */
final class VirtualCardService {
    private static final HexFormat HEX = HexFormat.of();
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    private static final byte[] BOOTSTRAP = HEX.parseHex("2b7e151628aed2a6abf7158809cf4f3c");
    private static final byte[] ROOT = HEX.parseHex("11111111111111111111111111111111");
    private static final byte[] ADMIN_ROOT = HEX.parseHex("22222222222222222222222222222222");
    private static final byte[] TEMP_PIN = "123456".getBytes(StandardCharsets.US_ASCII);
    private static final String DEFAULT_USER_PIN = "654321";
    private static final byte[] WRONG_PIN = "000000".getBytes(StandardCharsets.US_ASCII);
    private static final int WALLET_LIMIT = 1_000_000;
    private static final int MAX_HISTORY = 80;

    static final List<ServiceItem> CATALOG = List.of(
            new ServiceItem(1, "Gội dưỡng sinh thảo mộc", 1),
            new ServiceItem(2, "Hấp dầu phục hồi Keratin", 3),
            new ServiceItem(3, "Cắt & tạo kiểu VIP", 5)
    );

    private final byte[] cardId = HEX.parseHex("1234567890abcdef1234567890abcdef");
    private final Deque<TxRecord> history = new ArrayDeque<>();
    private final AtomicInteger logSeq = new AtomicInteger(1);
    private List<ApduStep> activeTrace = new ArrayList<>();

    private Simulator simulator;
    private SecureCard card;
    private String currentPin = DEFAULT_USER_PIN;
    private String customerId = "0000000000000015";
    private String name = "Khách demo";
    private int tier = 0;
    private int lastBalance = 0;
    private int lastPoints = 0;
    private boolean personalized;
    private boolean pinLocked;
    private int pinTriesRemaining = 3;

    private SecureCard.Transport tracingTransport() {
        return (CommandAPDU command) -> {
            long start = System.nanoTime();
            ResponseAPDU response = new ResponseAPDU(simulator.transmitCommand(command.getBytes()));
            long elapsedMs = Math.max(1L, (System.nanoTime() - start) / 1_000_000L);
            activeTrace.add(new ApduStep(
                    "0x%02X".formatted(command.getINS()),
                    insName(command.getINS()),
                    command.getData().length,
                    response.getData().length,
                    "%04X".formatted(response.getSW()),
                    elapsedMs
            ));
            return response;
        };
    }

    private void beginTrace() {
        activeTrace = new ArrayList<>();
    }

    synchronized CardState reset() throws Exception {
        long start = System.nanoTime();
        beginTrace();
        simulator = new Simulator();
        AID aid = new AID(SecureCard.AID, (short) 0, (byte) SecureCard.AID.length);
        byte[] install = ByteBuffer.allocate(19).put((byte) 0).put((byte) 0).put((byte) 16).put(BOOTSTRAP).array();
        simulator.installApplet(aid, SalonApplet.class, install, (short) 0, (byte) install.length);

        card = new SecureCard(tracingTransport());
        card.authenticate(0, BOOTSTRAP);
        ByteBuffer cfg = ByteBuffer.allocate(54 + 6 * CATALOG.size())
                .put(cardId).put((byte) 1)
                .put(SecureCard.derive(ROOT, cardId, 1, 1))
                .put(SecureCard.derive(ADMIN_ROOT, cardId, 1, 2))
                .putInt(WALLET_LIMIT)
                .put((byte) CATALOG.size());
        for (ServiceItem item : CATALOG) {
            cfg.putShort((short) item.id()).putInt(item.points());
        }
        card.command(0x1F, cfg.array()).requireSuccess();
        personalized = true;

        card = new SecureCard(tracingTransport());
        card.authenticate(2, ADMIN_ROOT);
        byte[] demoName = "Nguyễn Minh Anh".getBytes(StandardCharsets.UTF_8);
        byte[] profile = ByteBuffer.allocate(15 + demoName.length).putLong(21).put((byte) demoName.length)
                .put(demoName).put(TEMP_PIN).array();
        card.command(0x20, profile).requireSuccess();

        card = new SecureCard(tracingTransport());
        card.authenticate(1, ROOT);
        card.command(0x12, TEMP_PIN).requireSuccess();
        currentPin = DEFAULT_USER_PIN;
        card.command(0x13, currentPin.getBytes(StandardCharsets.US_ASCII)).requireSuccess();

        pinLocked = false;
        pinTriesRemaining = 3;
        lastBalance = 0;
        lastPoints = 0;
        history.clear();
        CardState current = readStateInternal(true);
        record("RESET", "BOOTSTRAP+ADMIN", "0x1F", "Reset & cá thể hóa thẻ ảo (3 dịch vụ)", null, null,
                0, current.balance(), 0, current.points(), true, 0x9000, elapsed(start));
        return current;
    }

    synchronized void ensure() throws Exception {
        if (card == null) reset();
    }

    synchronized CardState state() throws Exception {
        ensure();
        beginTrace();
        return readStateInternal(false);
    }

    synchronized CardState tap() throws Exception {
        ensure();
        long start = System.nanoTime();
        beginTrace();
        card = new SecureCard(tracingTransport());
        CardState current = readStateInternal(true);
        record("TAP", pinLocked ? "ADMIN" : "TERMINAL", "0x30", "Quẹt thẻ ảo — đọc hồ sơ & trạng thái ví", null, null,
                current.balance(), current.balance(), current.points(), current.points(), true, 0x9000, elapsed(start));
        return current;
    }

    synchronized CardState credit(int amount, String pinOverride) throws Exception {
        requireAmount(amount);
        ensure();
        if (pinLocked) throw new IOException("Thẻ đang bị khóa PIN. Hãy mở khóa tại tab Admin.");
        long start = System.nanoTime();
        beginTrace();
        int balBefore = lastBalance;
        int ptsBefore = lastPoints;
        card.authenticate(1, ROOT);
        verifyPinWithInput(pinOverride, "CREDIT", "Nạp tiền", amount, null, start);
        long nextTx = readStatusTx() + 1;
        SecureCard.Reply reply = card.command(0x31, ByteBuffer.allocate(12).putLong(nextTx).putInt(amount).array());
        if (reply.status() != SecureCard.OK) {
            record("CREDIT", "TERMINAL", "0x31", "Nạp tiền thất bại", amount, null,
                    balBefore, balBefore, ptsBefore, ptsBefore, false, reply.status(), elapsed(start));
            throw new IOException(explainSw(reply.status()));
        }
        CardState after = readStateOnOpenSession();
        record("CREDIT", "TERMINAL", "0x31", "Nạp tiền vào ví thẻ", amount, null,
                balBefore, after.balance(), ptsBefore, after.points(), true, reply.status(), elapsed(start));
        return after;
    }

    synchronized CardState debit(int amount, Integer eligibleOverride, String pinOverride) throws Exception {
        requireAmount(amount);
        int eligible = eligibleOverride == null ? amount : eligibleOverride;
        if (eligible < 0 || eligible > amount) {
            throw new IllegalArgumentException("Tiền đủ điều kiện tích điểm phải từ 0 đến " + amount);
        }
        ensure();
        if (pinLocked) throw new IOException("Thẻ đang bị khóa PIN. Hãy mở khóa tại tab Admin.");
        long start = System.nanoTime();
        beginTrace();
        int balBefore = lastBalance;
        int ptsBefore = lastPoints;
        card.authenticate(1, ROOT);
        verifyPinWithInput(pinOverride, "DEBIT", "Thanh toán", amount, eligible, start);
        long nextTx = readStatusTx() + 1;
        SecureCard.Reply reply = card.command(0x32,
                ByteBuffer.allocate(16).putLong(nextTx).putInt(amount).putInt(eligible).array());
        if (reply.status() != SecureCard.OK) {
            record("DEBIT", "TERMINAL", "0x32", "Thanh toán thất bại", amount, eligible,
                    balBefore, balBefore, ptsBefore, ptsBefore, false, reply.status(), elapsed(start));
            throw new IOException(explainSw(reply.status()));
        }
        CardState after = readStateOnOpenSession();
        String desc = eligible == amount
                ? "Thanh toán dịch vụ"
                : "Thanh toán (tích điểm trên " + eligible + " ₫)";
        record("DEBIT", "TERMINAL", "0x32", desc, amount, eligible,
                balBefore, after.balance(), ptsBefore, after.points(), true, reply.status(), elapsed(start));
        return after;
    }

    synchronized CardState redeem(int serviceId, String pinOverride) throws Exception {
        ServiceItem service = CATALOG.stream()
                .filter(s -> s.id() == serviceId)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Mã dịch vụ không hợp lệ (#" + serviceId + ")"));
        ensure();
        if (pinLocked) throw new IOException("Thẻ đang bị khóa PIN. Hãy mở khóa tại tab Admin.");
        long start = System.nanoTime();
        beginTrace();
        int balBefore = lastBalance;
        int ptsBefore = lastPoints;
        card.authenticate(1, ROOT);
        verifyPinWithInput(pinOverride, "REDEEM", "Đổi điểm", null, null, start);
        long nextTx = readStatusTx() + 1;
        SecureCard.Reply reply = card.command(0x33,
                ByteBuffer.allocate(10).putLong(nextTx).putShort((short) serviceId).array());
        if (reply.status() != SecureCard.OK) {
            record("REDEEM", "TERMINAL", "0x33", "Đổi " + service.name() + " thất bại", null, null,
                    balBefore, balBefore, ptsBefore, ptsBefore, false, reply.status(), elapsed(start));
            throw new IOException(explainSw(reply.status()));
        }
        CardState after = readStateOnOpenSession();
        record("REDEEM", "TERMINAL", "0x33", "Đổi điểm: " + service.name() + " (-" + service.points() + " điểm)",
                null, null, balBefore, after.balance(), ptsBefore, after.points(), true, reply.status(), elapsed(start));
        return after;
    }

    synchronized CardState verifyPinDemo(String pin) throws Exception {
        validatePinFormat(pin);
        ensure();
        long start = System.nanoTime();
        beginTrace();
        card.authenticate(1, ROOT);
        SecureCard.Reply reply = card.command(0x12, pin.getBytes(StandardCharsets.US_ASCII));
        if (reply.status() == SecureCard.OK) {
            pinLocked = false;
            pinTriesRemaining = 3;
            CardState after = readStateOnOpenSession();
            record("VERIFY_PIN", "TERMINAL", "0x12", "Xác thực PIN thành công", null, null,
                    after.balance(), after.balance(), after.points(), after.points(), true, 0x9000, elapsed(start));
            return after;
        }
        if ((reply.status() & 0xFFF0) == 0x63C0) {
            pinTriesRemaining = reply.status() & 0x0F;
        } else if (reply.status() == 0x6983) {
            pinTriesRemaining = 0;
            pinLocked = true;
        }
        record("VERIFY_PIN", "TERMINAL", "0x12", explainSw(reply.status()), null, null,
                lastBalance, lastBalance, lastPoints, lastPoints, false, reply.status(), elapsed(start));
        throw new IOException(explainSw(reply.status()));
    }

    synchronized CardState changePin(String oldPin, String newPin) throws Exception {
        validatePinFormat(oldPin);
        validatePinFormat(newPin);
        ensure();
        if (pinLocked) throw new IOException("Thẻ đang bị khóa PIN. Hãy mở khóa tại tab Admin trước.");
        long start = System.nanoTime();
        beginTrace();
        card.authenticate(1, ROOT);
        verifyPinWithInput(oldPin, "CHANGE_PIN", "Đổi mã PIN", null, null, start);
        SecureCard.Reply reply = card.command(0x13, newPin.getBytes(StandardCharsets.US_ASCII));
        if (reply.status() != SecureCard.OK) {
            record("CHANGE_PIN", "TERMINAL", "0x13", "Đổi mã PIN thất bại", null, null,
                    lastBalance, lastBalance, lastPoints, lastPoints, false, reply.status(), elapsed(start));
            throw new IOException(explainSw(reply.status()));
        }
        currentPin = newPin;
        CardState after = readStateInternal(false);
        record("CHANGE_PIN", "TERMINAL", "0x13", "Đổi mã PIN khách hàng thành công", null, null,
                after.balance(), after.balance(), after.points(), after.points(), true, 0x9000, elapsed(start));
        return after;
    }

    synchronized CardState updateProfile(String newName, int newTier) throws Exception {
        if (newName == null || newName.isBlank()) throw new IllegalArgumentException("Họ tên không được để trống");
        byte[] nameBytes = newName.trim().getBytes(StandardCharsets.UTF_8);
        if (nameBytes.length > 64) throw new IllegalArgumentException("Họ tên tối đa 64 byte UTF-8");
        if (newTier < 0 || newTier > 2) throw new IllegalArgumentException("Hạng thành viên phải từ 0 đến 2");
        ensure();
        if (pinLocked) throw new IOException("Thẻ đang bị khóa PIN. Hãy mở khóa trước khi cập nhật hồ sơ.");
        long start = System.nanoTime();
        beginTrace();
        card.authenticate(2, ADMIN_ROOT);
        verifyPinWithInput(null, "UPDATE_PROFILE", "Cập nhật hồ sơ", null, null, start);
        byte[] payload = ByteBuffer.allocate(nameBytes.length + 2)
                .put((byte) nameBytes.length).put(nameBytes).put((byte) newTier).array();
        SecureCard.Reply reply = card.command(0x22, payload);
        if (reply.status() != SecureCard.OK) {
            record("UPDATE_PROFILE", "ADMIN", "0x22", "Cập nhật hồ sơ thất bại", null, null,
                    lastBalance, lastBalance, lastPoints, lastPoints, false, reply.status(), elapsed(start));
            throw new IOException(explainSw(reply.status()));
        }
        CardState after = readStateInternal(true);
        record("UPDATE_PROFILE", "ADMIN", "0x22", "Cập nhật hồ sơ: " + after.name() + " (Hạng " + after.tier() + ")",
                null, null, after.balance(), after.balance(), after.points(), after.points(), true, 0x9000, elapsed(start));
        return after;
    }

    synchronized CardState idempotencyDemo(int amount) throws Exception {
        requireAmount(amount);
        ensure();
        if (pinLocked) throw new IOException("Thẻ đang bị khóa PIN. Hãy mở khóa tại tab Admin.");
        long start = System.nanoTime();
        beginTrace();
        int balBefore = lastBalance;
        int ptsBefore = lastPoints;
        card.authenticate(1, ROOT);
        verifyPinWithInput(null, "RETRY_DEMO", "Thử chống trừ trùng", amount, amount, start);
        long txId = readStatusTx() + 1;
        byte[] payload = ByteBuffer.allocate(16).putLong(txId).putInt(amount).putInt(amount).array();
        // Lần 1: gửi thanh toán (giả lập mất phản hồi mạng)
        SecureCard.Reply first = card.command(0x32, payload);
        if (first.status() != SecureCard.OK) {
            record("RETRY_DEMO", "TERMINAL", "0x32", "Thử chống trừ trùng thất bại", amount, amount,
                    balBefore, balBefore, ptsBefore, ptsBefore, false, first.status(), elapsed(start));
            throw new IOException(explainSw(first.status()));
        }
        // Lần 2: gửi lại CÙNG txId — Applet phải trả lại kết quả cũ, KHÔNG trừ tiền lần 2
        SecureCard.Reply retry = card.command(0x32, payload);
        retry.requireSuccess();
        CardState after = readStateOnOpenSession();
        record("RETRY_DEMO", "TERMINAL", "0x32",
                "Gửi trùng tx #" + txId + " (2 lần APDU 0x32) — chỉ trừ 1 lần", amount, amount,
                balBefore, after.balance(), ptsBefore, after.points(), true, 0x9000, elapsed(start));
        return after;
    }

    synchronized CardState lockPinDemo() throws Exception {
        ensure();
        if (pinLocked) return readStateInternal(false);
        long start = System.nanoTime();
        beginTrace();
        card.authenticate(1, ROOT);
        for (int i = 0; i < 3; i++) {
            SecureCard.Reply r = card.command(0x12, WRONG_PIN);
            if ((r.status() & 0xFFF0) == 0x63C0) {
                pinTriesRemaining = r.status() & 0x0F;
            } else if (r.status() == 0x6983) {
                pinTriesRemaining = 0;
                pinLocked = true;
                break;
            }
        }
        CardState after = readStateInternal(false);
        record("LOCK_PIN", "TERMINAL", "0x12", "Giả lập nhập sai PIN 3 lần — khóa thẻ (SW 6983)", null, null,
                after.balance(), after.balance(), after.points(), after.points(), true, 0x6983, elapsed(start));
        return after;
    }

    synchronized CardState unblockPinDemo() throws Exception {
        ensure();
        if (!pinLocked) {
            throw new IOException("PIN hiện đang hoạt động bình thường (chưa bị khóa).");
        }
        long start = System.nanoTime();
        beginTrace();
        card.authenticate(2, ADMIN_ROOT);
        card.command(0x14, TEMP_PIN).requireSuccess();
        card.authenticate(1, ROOT);
        card.command(0x12, TEMP_PIN).requireSuccess();
        currentPin = DEFAULT_USER_PIN;
        card.command(0x13, currentPin.getBytes(StandardCharsets.US_ASCII)).requireSuccess();
        pinLocked = false;
        pinTriesRemaining = 3;
        CardState after = readStateInternal(true);
        record("UNBLOCK_PIN", "ADMIN", "0x14", "Mở khóa PIN bằng quyền Admin & đặt lại PIN mặc định (654321)", null, null,
                after.balance(), after.balance(), after.points(), after.points(), true, 0x9000, elapsed(start));
        return after;
    }

    synchronized List<TxRecord> history() {
        return new ArrayList<>(history);
    }

    private CardState readStateInternal(boolean refreshProfile) throws Exception {
        if (pinLocked) {
            card.authenticate(2, ADMIN_ROOT);
            byte[] status = card.command(0x30, new byte[0]).requireSuccess();
            return toCardState(status);
        }
        card.authenticate(1, ROOT);
        verifyPinInternal(currentPin);
        if (refreshProfile) {
            loadProfileOnOpenSession();
        }
        return readStateOnOpenSession();
    }

    private CardState readStateOnOpenSession() throws Exception {
        byte[] status = card.command(0x30, new byte[0]).requireSuccess();
        return toCardState(status);
    }

    private long readStatusTx() throws Exception {
        byte[] status = card.command(0x30, new byte[0]).requireSuccess();
        return ByteBuffer.wrap(status).getLong(8);
    }

    private void loadProfileOnOpenSession() throws Exception {
        byte[] profile = card.command(0x21, new byte[0]).requireSuccess();
        if (profile.length >= 10) {
            int nameLen = Byte.toUnsignedInt(profile[8]);
            if (profile.length >= 10 + nameLen) {
                customerId = HEX.formatHex(profile, 0, 8);
                name = new String(profile, 9, nameLen, StandardCharsets.UTF_8);
                tier = Byte.toUnsignedInt(profile[9 + nameLen]);
            }
        }
    }

    private CardState toCardState(byte[] status) {
        ByteBuffer b = ByteBuffer.wrap(status);
        lastBalance = b.getInt(0);
        lastPoints = b.getInt(4);
        long tx = b.getLong(8);
        return new CardState(
                HEX.formatHex(card.cardId()),
                customerId,
                name,
                tier,
                lastBalance,
                lastPoints,
                tx,
                WALLET_LIMIT,
                personalized,
                pinLocked,
                pinTriesRemaining,
                currentPin
        );
    }

    private void verifyPinInternal(String pin) throws Exception {
        SecureCard.Reply reply = card.command(0x12, pin.getBytes(StandardCharsets.US_ASCII));
        if (reply.status() == SecureCard.OK) {
            pinTriesRemaining = 3;
            pinLocked = false;
            return;
        }
        if ((reply.status() & 0xFFF0) == 0x63C0) {
            pinTriesRemaining = reply.status() & 0x0F;
        } else if (reply.status() == 0x6983) {
            pinTriesRemaining = 0;
            pinLocked = true;
        }
        throw new IOException(explainSw(reply.status()));
    }

    private void verifyPinWithInput(String pinOverride, String type, String label, Integer amount, Integer eligible, long start)
            throws Exception {
        String pinToUse = (pinOverride == null || pinOverride.isBlank()) ? currentPin : pinOverride.trim();
        validatePinFormat(pinToUse);
        try {
            verifyPinInternal(pinToUse);
        } catch (IOException e) {
            int sw = pinLocked ? 0x6983 : (0x63C0 | pinTriesRemaining);
            record(type, "TERMINAL", "0x12", label + " — " + e.getMessage(), amount, eligible,
                    lastBalance, lastBalance, lastPoints, lastPoints, false, sw, elapsed(start));
            throw e;
        }
    }

    private void record(
            String type, String role, String ins, String description, Integer amount, Integer eligibleAmount,
            int balBefore, int balAfter, int ptsBefore, int ptsAfter, boolean ok, int sw, long durationMs
    ) {
        List<ApduStep> snapshot = List.copyOf(activeTrace);
        history.addFirst(new TxRecord(
                logSeq.getAndIncrement(),
                LocalTime.now().format(TIME_FMT),
                HEX.formatHex(card.cardId()),
                type,
                role,
                ins,
                description,
                amount,
                eligibleAmount,
                balBefore,
                balAfter,
                ptsBefore,
                ptsAfter,
                ok,
                "SW %04X".formatted(sw),
                durationMs,
                snapshot
        ));
        while (history.size() > MAX_HISTORY) history.removeLast();
    }

    private static long elapsed(long startNano) {
        return Math.max(1L, (System.nanoTime() - startNano) / 1_000_000L);
    }

    private static void validatePinFormat(String pin) {
        if (pin == null || !pin.matches("^\\d{6}$")) {
            throw new IllegalArgumentException("Mã PIN phải gồm đúng 6 chữ số (0–9)");
        }
    }

    private static void requireAmount(int amount) {
        if (amount < 1 || amount > WALLET_LIMIT) {
            throw new IllegalArgumentException("Số tiền phải từ 1 đến 1.000.000 đồng");
        }
    }

    private static String insName(int ins) {
        return switch (ins) {
            case 0xA4 -> "SELECT";
            case 0x10 -> "CHALLENGE";
            case 0x11 -> "AUTHENTICATE";
            case 0x12 -> "VERIFY_PIN";
            case 0x13 -> "CHANGE_PIN";
            case 0x14 -> "UNBLOCK_PIN";
            case 0x1F -> "PERSONALIZE";
            case 0x20 -> "ENROLL";
            case 0x21 -> "READ_PROFILE";
            case 0x22 -> "UPDATE_PROFILE";
            case 0x30 -> "WALLET_STATUS";
            case 0x31 -> "CREDIT";
            case 0x32 -> "DEBIT";
            case 0x33 -> "REDEEM";
            default -> "APDU";
        };
    }

    private static String explainSw(int sw) {
        if ((sw & 0xFFF0) == 0x63C0) {
            int rem = sw & 0x0F;
            return "Sai mã PIN! Còn " + rem + " lần thử (SW %04X)".formatted(sw);
        }
        return switch (sw) {
            case 0x6F10 -> "Số dư không đủ để thanh toán (SW 6F10)";
            case 0x6F11 -> "Điểm thưởng không đủ để đổi dịch vụ này (SW 6F11)";
            case 0x6F12 -> "Xung đột mã giao dịch (SW 6F12)";
            case 0x6F13 -> "Vượt hạn mức ví tối đa 1.000.000 ₫ (SW 6F13)";
            case 0x6982 -> "Không có quyền hoặc chưa xác thực PIN (SW 6982)";
            case 0x6983 -> "Thẻ đã bị khóa PIN do nhập sai 3 lần (SW 6983)";
            case 0x6985 -> "Trạng thái thẻ không hợp lệ (SW 6985)";
            default -> "Lỗi từ thẻ (SW %04X)".formatted(sw);
        };
    }

    record ServiceItem(int id, String name, int points) {}

    record ApduStep(String ins, String name, int txBytes, int rxBytes, String sw, long durationMs) {}

    record CardState(
            String cardId,
            String customerId,
            String name,
            int tier,
            int balance,
            int points,
            long transaction,
            int limit,
            boolean personalized,
            boolean pinLocked,
            int pinTriesRemaining,
            String demoPinHint
    ) {}

    record TxRecord(
            int id,
            String time,
            String cardId,
            String type,
            String role,
            String ins,
            String description,
            Integer amount,
            Integer eligibleAmount,
            int balanceBefore,
            int balanceAfter,
            int pointsBefore,
            int pointsAfter,
            boolean ok,
            String statusWord,
            long durationMs,
            List<ApduStep> apdus
    ) {}
}
