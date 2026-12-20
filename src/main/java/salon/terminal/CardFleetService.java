package salon.terminal;

import com.licel.jcardsim.base.Simulator;
import javacard.framework.AID;
import salon.card.SalonApplet;

import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Deque;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Multi-card virtual fleet manager backed by real SalonApplet instances on jCardSim. */
final class CardFleetService {
    private static final HexFormat HEX = HexFormat.of();
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final byte[] BOOTSTRAP = HEX.parseHex("2b7e151628aed2a6abf7158809cf4f3c");
    private static final byte[] ROOT = HEX.parseHex("11111111111111111111111111111111");
    private static final byte[] ADMIN_ROOT = HEX.parseHex("22222222222222222222222222222222");
    private static final byte[] TEMP_PIN = "123456".getBytes(StandardCharsets.US_ASCII);
    private static final String DEFAULT_USER_PIN = "654321";
    private static final byte[] WRONG_PIN = "000000".getBytes(StandardCharsets.US_ASCII);
    private static final int DEFAULT_LIMIT = 1_000_000;
    private static final int MAX_HISTORY = 150;
    private static final Path PHOTO_DIR = Path.of("salon-data", "photos");
    private static final Path PENDING_DIR = Path.of(".demo-runtime", "pending");

    static final List<BranchInfo> BRANCHES = List.of(
            new BranchInfo("RS01", "Cơ sở 1 — Hà Nội"),
            new BranchInfo("RS02", "Cơ sở 2 — TP.HCM"),
            new BranchInfo("RS03", "Cơ sở 3 — Đà Nẵng")
    );

    static final List<ServiceItem> CATALOG = List.of(
            new ServiceItem(1, "Gội dưỡng sinh thảo mộc", 1),
            new ServiceItem(2, "Hấp dầu phục hồi Keratin", 3),
            new ServiceItem(3, "Cắt & tạo kiểu VIP", 5)
    );

    static final List<SalonMenuItem> POS_MENU = List.of(
            new SalonMenuItem(1, "Cắt tóc thiết kế", 120_000, true),
            new SalonMenuItem(2, "Gội đầu dưỡng sinh", 80_000, true),
            new SalonMenuItem(3, "Uốn / Nhuộm cao cấp", 450_000, true),
            new SalonMenuItem(4, "Phục hồi tóc Keratin", 250_000, true),
            new SalonMenuItem(5, "Tinh dầu dưỡng (Hàng bán lẻ - KM)", 150_000, false)
    );

    private final Simulator sharedSimulator = new Simulator();
    private final AtomicInteger aidSeq = new AtomicInteger(1);
    private final AtomicInteger cardOrderSeq = new AtomicInteger(0);
    private final Map<String, CardSlot> fleet = new LinkedHashMap<>();
    private final Deque<TxRecord> history = new ArrayDeque<>();
    private final AtomicInteger logSeq = new AtomicInteger(1);
    private final AtomicLong customerSeq = new AtomicLong(22);
    private final PostgresMirror postgres;

    private String primaryCardId;
    private String activeCardId;
    private List<ApduStep> activeTrace = new ArrayList<>();

    CardFleetService(PostgresMirror postgres) {
        this.postgres = postgres;
    }

    private static final class CardSlot {
        final String cardId;
        final byte[] aidBytes;
        final long customerNum;
        final String customerIdHex;
        final int limit;
        SecureCard card;
        String currentPin = DEFAULT_USER_PIN;
        String name;
        int tier;
        int lastBalance;
        int lastPoints;
        long lastTx;
        boolean personalized;
        boolean pinLocked;
        boolean revoked;
        boolean reportedLost;
        int pinTriesRemaining = 3;
        String photoPath;
        boolean hasPendingTx;
        int pendingAmount;

        CardSlot(String cardId, byte[] aidBytes, long customerNum, String name, int tier, int limit) {
            this.cardId = cardId;
            this.aidBytes = aidBytes;
            this.customerNum = customerNum;
            this.customerIdHex = String.format("%016x", customerNum);
            this.name = name;
            this.tier = tier;
            this.limit = limit;
        }
    }

    private byte[] nextAidBytes() {
        int seq = aidSeq.getAndIncrement();
        byte[] aid = new byte[SecureCard.AID.length + 2];
        System.arraycopy(SecureCard.AID, 0, aid, 0, SecureCard.AID.length);
        aid[SecureCard.AID.length] = (byte) ((seq >> 8) & 0xFF);
        aid[SecureCard.AID.length + 1] = (byte) (seq & 0xFF);
        return aid;
    }

    private void selectSlot(CardSlot slot) throws Exception {
        slot.card = new SecureCard(tracingTransport(sharedSimulator), slot.aidBytes);
    }

    private SecureCard.Transport tracingTransport(Simulator sim) {
        return (CommandAPDU command) -> {
            long start = System.nanoTime();
            byte[] cmdBytes = command.getBytes();
            ResponseAPDU response = new ResponseAPDU(sim.transmitCommand(cmdBytes));
            byte[] resBytes = response.getBytes();
            long elapsedMs = Math.max(1L, (System.nanoTime() - start) / 1_000_000L);
            activeTrace.add(new ApduStep(
                    "0x%02X".formatted(command.getINS()),
                    insName(command.getINS()),
                    command.getData().length,
                    response.getData().length,
                    hexPreview(cmdBytes),
                    hexPreview(resBytes),
                    "%04X".formatted(response.getSW()),
                    elapsedMs
            ));
            return response;
        };
    }

    private void beginTrace() {
        activeTrace = new ArrayList<>();
    }

    /** Generates structured 16-byte ASCII Card ID: <UNIT 4B><YYYYMMDD 8B><SEQ 4B>, e.g. RS01202612190001. */
    private String generateStructuredCardId(String branchCode) {
        String unit = normalizeBranch(branchCode);
        String datePart = LocalDate.now().format(DATE_FMT);
        String candidate;
        do {
            int seq = cardOrderSeq.incrementAndGet();
            candidate = unit + datePart + String.format("%04d", seq % 10000);
        } while (fleet.containsKey(candidate));
        return candidate;
    }

    private static String normalizeBranch(String branchCode) {
        if (branchCode == null || branchCode.isBlank()) return "RS01";
        String clean = branchCode.trim().toUpperCase().replaceAll("[^A-Z0-9]", "");
        if (clean.length() < 4) clean = (clean + "0000").substring(0, 4);
        return clean.substring(0, 4);
    }

    synchronized String activeCardId() {
        return activeCardId;
    }

    synchronized byte[] transmitRawOnSimulator(byte[] cmdBytes) {
        return sharedSimulator.transmitCommand(cmdBytes);
    }

    CardState authenticateViaExternalTransport(String cardId, int role, SecureCard.Transport transport) throws Exception {
        CardSlot slot;
        byte[] aidBytes;
        synchronized (this) {
            slot = resolveSlot(cardId);
            aidBytes = slot.aidBytes;
        }
        byte[] key = (role == 2) ? ADMIN_ROOT : ROOT;
        SecureCard external = new SecureCard(transport, aidBytes);
        long start = System.nanoTime();
        external.authenticate(role == 2 ? 2 : 1, key);
        synchronized (this) {
            record(slot, "PORT_AUTH", role == 2 ? "ADMIN" : "TERMINAL", "0x11",
                    "Xác thực 2 chiều qua cổng TCP đầu đọc ảo (Role " + (role == 2 ? "ADMIN" : "TERMINAL") + ")",
                    null, null, slot.lastBalance, slot.lastBalance, slot.lastPoints, slot.lastPoints,
                    true, 0x9000, elapsed(start), "admin", "Chủ Salon", null, null, null);
            return toCardState(slot);
        }
    }

    synchronized void ensureInitialized() throws Exception {
        if (!fleet.isEmpty()) return;
        postgres.resetMirrorForFreshSession();
        primaryCardId = generateStructuredCardId("RS01");
        String secondId = generateStructuredCardId("RS02");
        initSlot(primaryCardId, 21L, "Nguyễn Minh Anh", 0, DEFAULT_LIMIT, DEFAULT_USER_PIN);
        initSlot(secondId, 22L, "Trần Gia Huy", 1, DEFAULT_LIMIT, DEFAULT_USER_PIN);
        CardSlot second = fleet.get(secondId);
        if (second != null) {
            seedSecondaryCard(second);
        }
        activeCardId = primaryCardId;
    }

    private void seedSecondaryCard(CardSlot slot) throws Exception {
        long start1 = System.nanoTime();
        beginTrace();
        slot.card.authenticate(1, ROOT);
        verifyPinInternal(slot, slot.currentPin);
        long tx1 = readStatusTx(slot) + 1;
        slot.card.command(0x31, ByteBuffer.allocate(12).putLong(tx1).putInt(150_000).array()).requireSuccess();
        readStateOnOpenSession(slot);
        record(slot, "CREDIT", "TERMINAL", "0x31", "Nạp tiền khởi tạo (Tiền mặt · Mã NAP-INIT)", 150_000, null,
                0, 150_000, 0, 0, true, 0x9000, elapsed(start1),
                "staff01", "Thu ngân Lan (Quầy 1)", "NAP-INIT", "CASH", "Dữ liệu mẫu khởi tạo");
        postgres.mirrorTransaction(slot.cardId, tx1, 0x31, 150_000, 0, 0x9000);

        long start2 = System.nanoTime();
        beginTrace();
        long tx2 = readStatusTx(slot) + 1;
        slot.card.command(0x32, ByteBuffer.allocate(16).putLong(tx2).putInt(25_000).putInt(25_000).array()).requireSuccess();
        readStateOnOpenSession(slot);
        record(slot, "DEBIT", "TERMINAL", "0x32", "Thanh toán mẫu khởi tạo", 25_000, 25_000,
                150_000, 125_000, 0, 2, true, 0x9000, elapsed(start2),
                "staff01", "Thu ngân Lan (Quầy 1)", null, null, "Dữ liệu mẫu khởi tạo");
        postgres.mirrorCard(slot.customerNum, slot.cardId, slot.name, slot.tier, slot.photoPath);
        postgres.mirrorTransaction(slot.cardId, tx2, 0x32, 25_000, 2, 0x9000);
    }

    synchronized void syncAllToPostgres() {
        for (CardSlot slot : fleet.values()) {
            postgres.mirrorCard(slot.customerNum, slot.cardId, slot.name, slot.tier, slot.photoPath);
        }
    }

    private CardSlot initSlot(
            String cardIdHex, long customerNum, String fullName, int tier, int limit, String finalPin
    ) throws Exception {
        byte[] aidBytes = nextAidBytes();
        CardSlot slot = new CardSlot(cardIdHex, aidBytes, customerNum, fullName, tier, limit);
        AID aid = new AID(aidBytes, (short) 0, (byte) aidBytes.length);
        byte[] install = ByteBuffer.allocate(19).put((byte) 0).put((byte) 0).put((byte) 16).put(BOOTSTRAP).array();
        sharedSimulator.installApplet(aid, SalonApplet.class, install, (short) 0, (byte) install.length);

        byte[] cardIdBytes = cardIdHex.getBytes(StandardCharsets.US_ASCII);
        if (cardIdBytes.length != 16) {
            throw new IllegalArgumentException("Mã thẻ cấu trúc phải đúng 16 byte ASCII");
        }
        selectSlot(slot);
        slot.card.authenticate(0, BOOTSTRAP);
        ByteBuffer cfg = ByteBuffer.allocate(54 + 6 * CATALOG.size())
                .put(cardIdBytes).put((byte) 1)
                .put(SecureCard.derive(ROOT, cardIdBytes, 1, 1))
                .put(SecureCard.derive(ADMIN_ROOT, cardIdBytes, 1, 2))
                .putInt(limit)
                .put((byte) CATALOG.size());
        for (ServiceItem item : CATALOG) {
            cfg.putShort((short) item.id()).putInt(item.points());
        }
        slot.card.command(0x1F, cfg.array()).requireSuccess();
        slot.personalized = true;

        selectSlot(slot);
        slot.card.authenticate(2, ADMIN_ROOT);
        byte[] nameBytes = fullName.getBytes(StandardCharsets.UTF_8);
        byte[] profile = ByteBuffer.allocate(15 + nameBytes.length).putLong(customerNum).put((byte) nameBytes.length)
                .put(nameBytes).put(TEMP_PIN).array();
        slot.card.command(0x20, profile).requireSuccess();

        selectSlot(slot);
        slot.card.authenticate(1, ROOT);
        slot.card.command(0x12, TEMP_PIN).requireSuccess();
        slot.currentPin = finalPin;
        slot.card.command(0x13, finalPin.getBytes(StandardCharsets.US_ASCII)).requireSuccess();

        if (tier > 0) {
            selectSlot(slot);
            slot.card.authenticate(2, ADMIN_ROOT);
            verifyPinInternal(slot, slot.currentPin);
            byte[] upd = ByteBuffer.allocate(nameBytes.length + 2).put((byte) nameBytes.length)
                    .put(nameBytes).put((byte) tier).array();
            slot.card.command(0x22, upd).requireSuccess();
        }

        slot.pinLocked = false;
        slot.pinTriesRemaining = 3;
        slot.revoked = false;
        slot.reportedLost = false;
        slot.photoPath = detectExistingPhoto(slot.customerIdHex);
        readStateInternal(slot, true);
        fleet.put(cardIdHex, slot);
        postgres.mirrorCard(slot.customerNum, slot.cardId, slot.name, slot.tier, slot.photoPath);
        return slot;
    }

    private CardSlot resolveSlot(String cardId) throws Exception {
        ensureInitialized();
        String target = (cardId == null || cardId.isBlank()) ? activeCardId : cardId.trim().toUpperCase().replace("-", "");
        CardSlot slot = fleet.get(target);
        if (slot == null) {
            throw new IllegalArgumentException("Không tìm thấy thẻ ảo: " + target);
        }
        return slot;
    }

    synchronized CardState reset(String cardId, String actorId, String actorName) throws Exception {
        ensureInitialized();
        String target = (cardId == null || cardId.isBlank()) ? activeCardId : cardId.trim().toUpperCase().replace("-", "");
        CardSlot existing = fleet.get(target);
        long custNum = existing != null ? existing.customerNum : 21L;
        String defaultName = target.equals(primaryCardId)
                ? "Nguyễn Minh Anh"
                : existing != null ? existing.name : "Khách demo";
        int defaultTier = existing != null ? existing.tier : 0;
        int limit = existing != null ? existing.limit : DEFAULT_LIMIT;
        long start = System.nanoTime();
        beginTrace();
        clearPendingFile(target);
        CardSlot fresh = initSlot(target, custNum, defaultName, defaultTier, limit, DEFAULT_USER_PIN);
        activeCardId = fresh.cardId;
        CardState state = toCardState(fresh);
        record(fresh, "RESET", "BOOTSTRAP+ADMIN", "0x1F", "Reset & cá thể hóa lại thẻ ảo",
                null, null, 0, 0, 0, 0, true, 0x9000, elapsed(start),
                actorId, actorName, null, null, null);
        return state;
    }

    synchronized CardState issueCard(
            String fullName, int tier, int limit, String pin, String actorId, String actorName
    ) throws Exception {
        return issueCard(fullName, "RS01", tier, limit, pin, actorId, actorName);
    }

    synchronized CardState issueCard(
            String fullName, String branchCode, int tier, int limit, String pin, String actorId, String actorName
    ) throws Exception {
        ensureInitialized();
        if (fullName == null || fullName.isBlank()) throw new IllegalArgumentException("Họ tên không được để trống");
        byte[] nameBytes = fullName.trim().getBytes(StandardCharsets.UTF_8);
        if (nameBytes.length > 64) throw new IllegalArgumentException("Họ tên tối đa 64 byte UTF-8");
        if (tier < 0 || tier > 2) throw new IllegalArgumentException("Hạng phải từ 0 (Bạc) đến 2 (Kim Cương)");
        if (limit < 10_000 || limit > 10_000_000) throw new IllegalArgumentException("Hạn mức ví từ 10.000 đến 10.000.000 ₫");
        String finalPin = (pin == null || pin.isBlank()) ? DEFAULT_USER_PIN : pin.trim();
        validatePinFormat(finalPin);

        long start = System.nanoTime();
        beginTrace();
        String newId = generateStructuredCardId(branchCode);
        long custNum = customerSeq.incrementAndGet();
        CardSlot created = initSlot(newId, custNum, fullName.trim(), tier, limit, finalPin);
        activeCardId = created.cardId;
        CardState state = toCardState(created);
        record(created, "ISSUE_CARD", "BOOTSTRAP+ADMIN", "0x1F",
                "Phát hành thẻ " + formatCardId(newId) + " cho " + created.name + " (" + tierLabel(tier) + ")",
                null, null, 0, 0, 0, 0, true, 0x9000, elapsed(start),
                actorId, actorName, null, null, null);
        return state;
    }

    synchronized ReissueResult reissueCardWithDiff(String oldCardId, String branchCode, String actorId, String actorName) throws Exception {
        CardSlot oldSlot = resolveSlot(oldCardId);
        if (oldSlot.revoked) throw new IllegalStateException("Thẻ này đã bị thu hồi trước đó");
        long start = System.nanoTime();
        beginTrace();
        CardState oldState = readStateInternal(oldSlot, false);
        CryptoSnapshot oldCrypto = inspectCryptoInternal(oldSlot);
        oldSlot.revoked = true;
        CardState oldRevoked = toCardState(oldSlot);

        String unit = (branchCode == null || branchCode.isBlank()) ? oldSlot.cardId.substring(0, 4) : branchCode;
        String newId = generateStructuredCardId(unit);

        CardSlot newSlot = initSlot(newId, oldSlot.customerNum, oldSlot.name, oldSlot.tier, oldSlot.limit, DEFAULT_USER_PIN);
        newSlot.photoPath = oldSlot.photoPath;
        if (oldState.balance() > 0) {
            selectSlot(newSlot);
            newSlot.card.authenticate(1, ROOT);
            verifyPinInternal(newSlot, newSlot.currentPin);
            long tx1 = readStatusTx(newSlot) + 1;
            newSlot.card.command(0x31, ByteBuffer.allocate(12).putLong(tx1).putInt(oldState.balance()).array()).requireSuccess();
            readStateOnOpenSession(newSlot);
            postgres.mirrorTransaction(newSlot.cardId, tx1, 0x31, oldState.balance(), 0, 0x9000);
        }
        CryptoSnapshot newCrypto = inspectCryptoInternal(newSlot);
        activeCardId = newSlot.cardId;
        CardState newState = toCardState(newSlot);
        postgres.mirrorCard(newSlot.customerNum, newSlot.cardId, newSlot.name, newSlot.tier, newSlot.photoPath);
        record(newSlot, "REISSUE_CARD", "ADMIN", "0x1F",
                "Cấp lại thẻ " + formatCardId(newId) + " (thu hồi " + formatCardId(oldSlot.cardId) + ", chuyển số dư " + oldState.balance() + " ₫)",
                oldState.balance() > 0 ? oldState.balance() : null, null,
                0, newState.balance(), 0, newState.points(), true, 0x9000, elapsed(start),
                actorId, actorName, null, null, null);
        return new ReissueResult(oldRevoked, newState, oldCrypto, newCrypto);
    }

    synchronized CryptoSnapshot inspectCrypto(String cardId) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        beginTrace();
        return inspectCryptoInternal(slot);
    }

    private CryptoSnapshot inspectCryptoInternal(CardSlot slot) throws Exception {
        selectSlot(slot);
        slot.card.authenticate(2, ADMIN_ROOT);
        byte[] raw = slot.card.command(0x23, new byte[0]).requireSuccess();
        return new CryptoSnapshot(
                slot.cardId,
                HEX.formatHex(raw, 0, 16).toUpperCase(),
                HEX.formatHex(raw, 16, 32).toUpperCase(),
                HEX.formatHex(raw, 32, 48).toUpperCase(),
                HEX.formatHex(raw, 48, 64).toUpperCase(),
                HEX.formatHex(raw, 64, 96).toUpperCase()
        );
    }

    private static String formatCardId(String id) {
        if (id != null && id.length() == 16) {
            return id.substring(0, 4) + "-" + id.substring(4, 12) + "-" + id.substring(12, 16);
        }
        return id;
    }

    synchronized CardState state(String cardId) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        beginTrace();
        return readStateInternal(slot, false);
    }

    synchronized CardState tap(String cardId, String actorId, String actorName) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        activeCardId = slot.cardId;
        long start = System.nanoTime();
        beginTrace();
        if (slot.revoked) {
            record(slot, "TAP", "TERMINAL", "0xA4", "Quẹt thẻ đã bị thu hồi (REVOKED)", null, null,
                    slot.lastBalance, slot.lastBalance, slot.lastPoints, slot.lastPoints, false, 0x6985, elapsed(start),
                    actorId, actorName, null, null, null);
            throw new IOException("Thẻ này đã bị thu hồi sau khi cấp lại thẻ mới");
        }
        if (slot.reportedLost) {
            record(slot, "TAP", "TERMINAL", "0xA4", "Quẹt thẻ đang bị khách báo mất (tạm khóa)", null, null,
                    slot.lastBalance, slot.lastBalance, slot.lastPoints, slot.lastPoints, false, 0x6985, elapsed(start),
                    actorId, actorName, null, null, null);
            throw new IOException("Thẻ này đang bị khách báo mất và tạm khóa. Vui lòng liên hệ Quản trị viên để cấp lại thẻ.");
        }
        selectSlot(slot);
        CardState current = readStateInternal(slot, true);
        record(slot, "TAP", slot.pinLocked ? "ADMIN" : "TERMINAL", "0x30",
                "Quẹt thẻ NFC — đọc hồ sơ & trạng thái ví", null, null,
                current.balance(), current.balance(), current.points(), current.points(), true, 0x9000, elapsed(start),
                actorId, actorName, null, null, null);
        return current;
    }

    synchronized CardState credit(
            String cardId, int amount, String pinOverride, String receiptCode, String paymentMethod, String note,
            String actorId, String actorName
    ) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        requireNotRevoked(slot);
        requireAmount(amount, slot.limit);
        if (slot.pinLocked) throw new IOException("Thẻ đang bị khóa PIN. Hãy nhờ Admin mở khóa trước.");
        long start = System.nanoTime();
        beginTrace();
        int balBefore = slot.lastBalance;
        int ptsBefore = slot.lastPoints;
        selectSlot(slot);
        slot.card.authenticate(1, ROOT);
        verifyPinWithInput(slot, pinOverride, "CREDIT", "Nạp tiền", amount, null, start, actorId, actorName, receiptCode, paymentMethod, note);
        long nextTx = readStatusTx(slot) + 1;
        SecureCard.Reply reply = slot.card.command(0x31, ByteBuffer.allocate(12).putLong(nextTx).putInt(amount).array());
        if (reply.status() != SecureCard.OK) {
            record(slot, "CREDIT", "TERMINAL", "0x31", "Nạp tiền thất bại", amount, null,
                    balBefore, balBefore, ptsBefore, ptsBefore, false, reply.status(), elapsed(start),
                    actorId, actorName, receiptCode, paymentMethod, note);
            throw new IOException(explainSw(reply.status()));
        }
        CardState after = readStateOnOpenSession(slot);
        String methodText = "TRANSFER".equalsIgnoreCase(paymentMethod) ? "Chuyển khoản" : "Tiền mặt";
        String desc = receiptCode != null && !receiptCode.isBlank()
                ? "Nạp tiền (" + methodText + " · Mã " + receiptCode + ")"
                : "Nạp tiền vào ví thẻ";
        record(slot, "CREDIT", "TERMINAL", "0x31", desc, amount, null,
                balBefore, after.balance(), ptsBefore, after.points(), true, reply.status(), elapsed(start),
                actorId, actorName, receiptCode, paymentMethod, note);
        postgres.mirrorTransaction(slot.cardId, after.transaction(), 0x31, amount, 0, reply.status());
        return after;
    }

    synchronized CardState debit(
            String cardId, int amount, Integer eligibleOverride, String pinOverride, String note,
            String actorId, String actorName
    ) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        requireNotRevoked(slot);
        requireAmount(amount, slot.limit);
        int eligible = eligibleOverride == null ? amount : eligibleOverride;
        if (eligible < 0 || eligible > amount) {
            throw new IllegalArgumentException("Tiền đủ điều kiện tích điểm phải từ 0 đến " + amount);
        }
        if (slot.pinLocked) throw new IOException("Thẻ đang bị khóa PIN. Hãy nhờ Admin mở khóa trước.");
        long start = System.nanoTime();
        beginTrace();
        int balBefore = slot.lastBalance;
        int ptsBefore = slot.lastPoints;
        selectSlot(slot);
        slot.card.authenticate(1, ROOT);
        verifyPinWithInput(slot, pinOverride, "DEBIT", "Thanh toán", amount, eligible, start, actorId, actorName, null, null, note);
        long nextTx = readStatusTx(slot) + 1;
        SecureCard.Reply reply = slot.card.command(0x32,
                ByteBuffer.allocate(16).putLong(nextTx).putInt(amount).putInt(eligible).array());
        if (reply.status() != SecureCard.OK) {
            record(slot, "DEBIT", "TERMINAL", "0x32", "Thanh toán thất bại", amount, eligible,
                    balBefore, balBefore, ptsBefore, ptsBefore, false, reply.status(), elapsed(start),
                    actorId, actorName, null, null, note);
            throw new IOException(explainSw(reply.status()));
        }
        CardState after = readStateOnOpenSession(slot);
        String desc = (note != null && !note.isBlank())
                ? "Thanh toán: " + note.trim()
                : (eligible == amount ? "Thanh toán dịch vụ" : "Thanh toán (tích điểm trên " + eligible + " ₫)");
        record(slot, "DEBIT", "TERMINAL", "0x32", desc, amount, eligible,
                balBefore, after.balance(), ptsBefore, after.points(), true, reply.status(), elapsed(start),
                actorId, actorName, null, null, note);
        postgres.mirrorTransaction(slot.cardId, after.transaction(), 0x32, amount, after.points() - ptsBefore, reply.status());
        return after;
    }

    synchronized CardState redeem(
            String cardId, int serviceId, String pinOverride, String actorId, String actorName
    ) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        requireNotRevoked(slot);
        ServiceItem service = CATALOG.stream()
                .filter(s -> s.id() == serviceId)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Mã dịch vụ không hợp lệ (#" + serviceId + ")"));
        if (slot.pinLocked) throw new IOException("Thẻ đang bị khóa PIN. Hãy nhờ Admin mở khóa trước.");
        long start = System.nanoTime();
        beginTrace();
        int balBefore = slot.lastBalance;
        int ptsBefore = slot.lastPoints;
        selectSlot(slot);
        slot.card.authenticate(1, ROOT);
        verifyPinWithInput(slot, pinOverride, "REDEEM", "Đổi điểm", null, null, start, actorId, actorName, null, null, null);
        long nextTx = readStatusTx(slot) + 1;
        SecureCard.Reply reply = slot.card.command(0x33,
                ByteBuffer.allocate(10).putLong(nextTx).putShort((short) serviceId).array());
        if (reply.status() != SecureCard.OK) {
            record(slot, "REDEEM", "TERMINAL", "0x33", "Đổi " + service.name() + " thất bại", null, null,
                    balBefore, balBefore, ptsBefore, ptsBefore, false, reply.status(), elapsed(start),
                    actorId, actorName, null, null, null);
            throw new IOException(explainSw(reply.status()));
        }
        CardState after = readStateOnOpenSession(slot);
        record(slot, "REDEEM", "TERMINAL", "0x33", "Đổi điểm: " + service.name() + " (-" + service.points() + " điểm)",
                null, null, balBefore, after.balance(), ptsBefore, after.points(), true, reply.status(), elapsed(start),
                actorId, actorName, null, null, null);
        postgres.mirrorTransaction(slot.cardId, after.transaction(), 0x33, null, -service.points(), reply.status());
        return after;
    }

    synchronized CardState verifyPinDemo(String cardId, String pin, String actorId, String actorName) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        requireNotRevoked(slot);
        validatePinFormat(pin);
        long start = System.nanoTime();
        beginTrace();
        selectSlot(slot);
        slot.card.authenticate(1, ROOT);
        SecureCard.Reply reply = slot.card.command(0x12, pin.getBytes(StandardCharsets.US_ASCII));
        if (reply.status() == SecureCard.OK) {
            slot.pinLocked = false;
            slot.pinTriesRemaining = 3;
            CardState after = readStateOnOpenSession(slot);
            record(slot, "VERIFY_PIN", "TERMINAL", "0x12", "Xác thực PIN thành công", null, null,
                    after.balance(), after.balance(), after.points(), after.points(), true, 0x9000, elapsed(start),
                    actorId, actorName, null, null, null);
            return after;
        }
        if ((reply.status() & 0xFFF0) == 0x63C0) {
            slot.pinTriesRemaining = reply.status() & 0x0F;
        } else if (reply.status() == 0x6983) {
            slot.pinTriesRemaining = 0;
            slot.pinLocked = true;
        }
        record(slot, "VERIFY_PIN", "TERMINAL", "0x12", explainSw(reply.status()), null, null,
                slot.lastBalance, slot.lastBalance, slot.lastPoints, slot.lastPoints, false, reply.status(), elapsed(start),
                actorId, actorName, null, null, null);
        throw new IOException(explainSw(reply.status()));
    }

    synchronized CardState changePin(
            String cardId, String oldPin, String newPin, String actorId, String actorName
    ) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        requireNotRevoked(slot);
        validatePinFormat(oldPin);
        validatePinFormat(newPin);
        if (slot.pinLocked) throw new IOException("Thẻ đang bị khóa PIN. Hãy mở khóa tại Cổng Admin trước.");
        long start = System.nanoTime();
        beginTrace();
        selectSlot(slot);
        slot.card.authenticate(1, ROOT);
        verifyPinWithInput(slot, oldPin, "CHANGE_PIN", "Đổi mã PIN", null, null, start, actorId, actorName, null, null, null);
        SecureCard.Reply reply = slot.card.command(0x13, newPin.getBytes(StandardCharsets.US_ASCII));
        if (reply.status() != SecureCard.OK) {
            record(slot, "CHANGE_PIN", "TERMINAL", "0x13", "Đổi mã PIN thất bại", null, null,
                    slot.lastBalance, slot.lastBalance, slot.lastPoints, slot.lastPoints, false, reply.status(), elapsed(start),
                    actorId, actorName, null, null, null);
            throw new IOException(explainSw(reply.status()));
        }
        slot.currentPin = newPin;
        CardState after = readStateInternal(slot, false);
        record(slot, "CHANGE_PIN", "TERMINAL", "0x13", "Đổi mã PIN khách hàng thành công", null, null,
                after.balance(), after.balance(), after.points(), after.points(), true, 0x9000, elapsed(start),
                actorId, actorName, null, null, null);
        return after;
    }

    synchronized OverwriteResult updateProfileWithDiff(
            String cardId, String newName, int newTier, String actorId, String actorName
    ) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        requireNotRevoked(slot);
        if (newName == null || newName.isBlank()) throw new IllegalArgumentException("Họ tên không được để trống");
        byte[] nameBytes = newName.trim().getBytes(StandardCharsets.UTF_8);
        if (nameBytes.length > 64) throw new IllegalArgumentException("Họ tên tối đa 64 byte UTF-8");
        if (newTier < 0 || newTier > 2) throw new IllegalArgumentException("Hạng thành viên phải từ 0 đến 2");
        if (slot.pinLocked) throw new IOException("Thẻ đang bị khóa PIN. Hãy mở khóa trước khi cập nhật hồ sơ.");
        long start = System.nanoTime();
        beginTrace();
        CardState before = toCardState(slot);
        CryptoSnapshot cryptoBefore = inspectCryptoInternal(slot);

        selectSlot(slot);
        slot.card.authenticate(2, ADMIN_ROOT);
        verifyPinWithInput(slot, null, "UPDATE_PROFILE", "Ghi đè hồ sơ", null, null, start, actorId, actorName, null, null, null);
        byte[] payload = ByteBuffer.allocate(nameBytes.length + 2)
                .put((byte) nameBytes.length).put(nameBytes).put((byte) newTier).array();
        SecureCard.Reply reply = slot.card.command(0x22, payload);
        if (reply.status() != SecureCard.OK) {
            record(slot, "UPDATE_PROFILE", "ADMIN", "0x22", "Ghi đè hồ sơ thất bại", null, null,
                    slot.lastBalance, slot.lastBalance, slot.lastPoints, slot.lastPoints, false, reply.status(), elapsed(start),
                    actorId, actorName, null, null, null);
            throw new IOException(explainSw(reply.status()));
        }
        CardState after = readStateInternal(slot, true);
        CryptoSnapshot cryptoAfter = inspectCryptoInternal(slot);
        postgres.mirrorCard(slot.customerNum, slot.cardId, slot.name, slot.tier, slot.photoPath);
        record(slot, "UPDATE_PROFILE", "ADMIN", "0x22",
                "Ghi đè hồ sơ: " + before.name() + " → " + after.name() + " (" + tierLabel(after.tier()) + ")",
                null, null, after.balance(), after.balance(), after.points(), after.points(), true, 0x9000, elapsed(start),
                actorId, actorName, null, null, null);
        return new OverwriteResult(before, after, cryptoBefore, cryptoAfter);
    }

    synchronized CardState uploadPhoto(
            String cardId, String dataUrl, String actorId, String actorName
    ) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        requireNotRevoked(slot);
        if (dataUrl == null || dataUrl.isBlank()) throw new IllegalArgumentException("Thiếu dữ liệu ảnh");
        String base64 = dataUrl.contains(",") ? dataUrl.substring(dataUrl.indexOf(',') + 1) : dataUrl;
        byte[] bytes = Base64.getDecoder().decode(base64);
        if (bytes.length < 4 || bytes.length > 2 * 1024 * 1024) {
            throw new IllegalArgumentException("Kích thước ảnh không hợp lệ (tối đa 2MB)");
        }
        String ext;
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            ext = ".jpg";
        } else if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
            ext = ".png";
        } else {
            throw new IllegalArgumentException("Chỉ chấp nhận tệp ảnh JPEG hoặc PNG hợp lệ");
        }
        Files.createDirectories(PHOTO_DIR);
        Path target = PHOTO_DIR.resolve(slot.customerIdHex + ext);
        Path tmp = Files.createTempFile(PHOTO_DIR, "photo-", ".tmp");
        try {
            Files.write(tmp, bytes);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
        slot.photoPath = target.toString();
        postgres.mirrorCard(slot.customerNum, slot.cardId, slot.name, slot.tier, slot.photoPath);
        record(slot, "UPLOAD_PHOTO", "ADMIN", "0x21",
                "Cập nhật ảnh hồ sơ khách hàng (" + (bytes.length / 1024) + " KB)", null, null,
                slot.lastBalance, slot.lastBalance, slot.lastPoints, slot.lastPoints, true, 0x9000, 1L,
                actorId, actorName, null, null, null);
        return toCardState(slot);
    }

    synchronized PhotoPayload readPhoto(String cardId) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        if (slot.photoPath == null) return null;
        Path p = Path.of(slot.photoPath);
        if (!Files.isRegularFile(p)) return null;
        String mime = slot.photoPath.endsWith(".png") ? "image/png" : "image/jpeg";
        return new PhotoPayload(mime, Files.readAllBytes(p));
    }

    synchronized CardState lockPinDemo(String cardId, String actorId, String actorName) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        requireNotRevoked(slot);
        if (slot.pinLocked) return readStateInternal(slot, false);
        long start = System.nanoTime();
        beginTrace();
        selectSlot(slot);
        slot.card.authenticate(1, ROOT);
        for (int i = 0; i < 3; i++) {
            SecureCard.Reply r = slot.card.command(0x12, WRONG_PIN);
            if ((r.status() & 0xFFF0) == 0x63C0) {
                slot.pinTriesRemaining = r.status() & 0x0F;
            } else if (r.status() == 0x6983) {
                slot.pinTriesRemaining = 0;
                slot.pinLocked = true;
                break;
            }
        }
        CardState after = readStateInternal(slot, false);
        record(slot, "LOCK_PIN", "TERMINAL", "0x12", "Giả lập nhập sai PIN 3 lần — khóa thẻ (SW 6983)", null, null,
                after.balance(), after.balance(), after.points(), after.points(), true, 0x6983, elapsed(start),
                actorId, actorName, null, null, null);
        return after;
    }

    synchronized CardState unblockPinDemo(String cardId, String actorId, String actorName) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        requireNotRevoked(slot);
        if (!slot.pinLocked) throw new IOException("PIN hiện đang hoạt động bình thường (chưa bị khóa).");
        long start = System.nanoTime();
        beginTrace();
        selectSlot(slot);
        slot.card.authenticate(2, ADMIN_ROOT);
        slot.card.command(0x14, TEMP_PIN).requireSuccess();
        slot.card.authenticate(1, ROOT);
        slot.card.command(0x12, TEMP_PIN).requireSuccess();
        slot.currentPin = DEFAULT_USER_PIN;
        slot.card.command(0x13, slot.currentPin.getBytes(StandardCharsets.US_ASCII)).requireSuccess();
        slot.pinLocked = false;
        slot.pinTriesRemaining = 3;
        CardState after = readStateInternal(slot, true);
        record(slot, "UNBLOCK_PIN", "ADMIN", "0x14",
                "Mở khóa PIN bằng quyền Admin & đặt lại PIN mặc định (654321)", null, null,
                after.balance(), after.balance(), after.points(), after.points(), true, 0x9000, elapsed(start),
                actorId, actorName, null, null, null);
        return after;
    }

    synchronized CardState idempotencyDemo(String cardId, int amount, String actorId, String actorName) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        requireNotRevoked(slot);
        requireAmount(amount, slot.limit);
        if (slot.pinLocked) throw new IOException("Thẻ đang bị khóa PIN. Hãy mở khóa trước.");
        long start = System.nanoTime();
        beginTrace();
        int balBefore = slot.lastBalance;
        int ptsBefore = slot.lastPoints;
        selectSlot(slot);
        slot.card.authenticate(1, ROOT);
        verifyPinWithInput(slot, null, "RETRY_DEMO", "Thử chống trừ trùng", amount, amount, start, actorId, actorName, null, null, null);
        long txId = readStatusTx(slot) + 1;
        byte[] payload = ByteBuffer.allocate(16).putLong(txId).putInt(amount).putInt(amount).array();
        SecureCard.Reply first = slot.card.command(0x32, payload);
        if (first.status() != SecureCard.OK) {
            record(slot, "RETRY_DEMO", "TERMINAL", "0x32", "Thử chống trừ trùng thất bại", amount, amount,
                    balBefore, balBefore, ptsBefore, ptsBefore, false, first.status(), elapsed(start),
                    actorId, actorName, null, null, null);
            throw new IOException(explainSw(first.status()));
        }
        SecureCard.Reply retry = slot.card.command(0x32, payload);
        retry.requireSuccess();
        CardState after = readStateOnOpenSession(slot);
        record(slot, "RETRY_DEMO", "TERMINAL", "0x32",
                "Gửi trùng tx #" + txId + " (2 lần APDU 0x32) — chỉ trừ 1 lần", amount, amount,
                balBefore, after.balance(), ptsBefore, after.points(), true, 0x9000, elapsed(start),
                actorId, actorName, null, null, null);
        return after;
    }

    /** Security Lab: Replay Attack (re-send captured valid encrypted frame). */
    synchronized SecurityLabResult simulateReplayAttack(String cardId, String actorId, String actorName) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        requireNotRevoked(slot);
        long start = System.nanoTime();
        beginTrace();
        CommandAPDU[] captured = new CommandAPDU[1];
        SecureCard.Transport base = tracingTransport(sharedSimulator);
        SecureCard.Transport sniffing = cmd -> {
            if (cmd.getINS() == 0x12) captured[0] = cmd;
            return base.send(cmd);
        };
        SecureCard temp = new SecureCard(sniffing, slot.aidBytes);
        temp.authenticate(1, ROOT);
        temp.command(0x12, slot.currentPin.getBytes(StandardCharsets.US_ASCII)).requireSuccess();
        // Replay exact same frame
        ResponseAPDU replayed = base.send(captured[0]);
        int sw = replayed.getSW();
        boolean blocked = (sw == 0x6982);
        String msg = blocked
                ? "Phòng thủ thành công! SalonApplet phát hiện Counter phát lại và từ chối (SW 6982)."
                : "Cảnh báo: Thẻ trả SW %04X".formatted(sw);
        record(slot, "ATTACK_REPLAY", "ATTACKER", "0x12",
                "Mô phỏng Replay Attack (phát lại frame APDU cũ) → " + (blocked ? "Bị chặn SW 6982" : "SW %04X".formatted(sw)),
                null, null, slot.lastBalance, slot.lastBalance, slot.lastPoints, slot.lastPoints, blocked, sw, elapsed(start),
                actorId, actorName, null, null, null);
        return new SecurityLabResult("REPLAY", blocked, "SW %04X".formatted(sw), msg, toCardState(slot));
    }

    /** Security Lab: Tamper / MITM Attack (flip 1 bit in encrypted ciphertext). */
    synchronized SecurityLabResult simulateTamperAttack(String cardId, String actorId, String actorName) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        requireNotRevoked(slot);
        long start = System.nanoTime();
        beginTrace();
        CommandAPDU[] captured = new CommandAPDU[1];
        SecureCard.Transport base = tracingTransport(sharedSimulator);
        SecureCard.Transport sniffing = cmd -> {
            if (cmd.getINS() == 0x12) captured[0] = cmd;
            return base.send(cmd);
        };
        SecureCard temp = new SecureCard(sniffing, slot.aidBytes);
        temp.authenticate(1, ROOT);
        temp.command(0x12, slot.currentPin.getBytes(StandardCharsets.US_ASCII)).requireSuccess();
        byte[] corrupted = captured[0].getData();
        corrupted[21] ^= 0x01;
        ResponseAPDU tampered = base.send(new CommandAPDU(0x80, 0x12, 0, 0, corrupted, 256));
        int sw = tampered.getSW();
        boolean blocked = (sw == 0x6982);
        String msg = blocked
                ? "Phòng thủ thành công! AES-CMAC phát hiện 1 bit bị sửa và từ chối trước khi giải mã (SW 6982)."
                : "Cảnh báo: Thẻ trả SW %04X".formatted(sw);
        record(slot, "ATTACK_TAMPER", "ATTACKER", "0x12",
                "Mô phỏng Tamper/MITM (sửa 1 bit ciphertext) → " + (blocked ? "Bị chặn SW 6982" : "SW %04X".formatted(sw)),
                null, null, slot.lastBalance, slot.lastBalance, slot.lastPoints, slot.lastPoints, blocked, sw, elapsed(start),
                actorId, actorName, null, null, null);
        return new SecurityLabResult("TAMPER", blocked, "SW %04X".formatted(sw), msg, toCardState(slot));
    }

    /** Security Lab: Simulate network drop after card processed DEBIT using real WalletJournal. */
    synchronized SecurityLabResult simulateNetworkDrop(
            String cardId, int amount, String actorId, String actorName
    ) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        requireNotRevoked(slot);
        requireAmount(amount, slot.limit);
        if (slot.pinLocked) throw new IOException("Thẻ đang bị khóa PIN. Hãy mở khóa trước.");
        if (slot.hasPendingTx) throw new IOException("Thẻ đang có giao dịch chờ đối soát. Hãy Retry hoặc Reconcile trước.");
        long start = System.nanoTime();
        beginTrace();
        int balBefore = slot.lastBalance;
        int ptsBefore = slot.lastPoints;
        SecureCard.Transport base = tracingTransport(sharedSimulator);
        boolean[] drop = {true};
        SecureCard.Transport unreliable = cmd -> {
            ResponseAPDU reply = base.send(cmd);
            if (cmd.getINS() == 0x32 && drop[0]) {
                drop[0] = false;
                throw new IOException("Giả lập mất phản hồi mạng sau khi thẻ đã trừ tiền");
            }
            return reply;
        };
        SecureCard dropping = new SecureCard(unreliable, slot.aidBytes);
        dropping.authenticate(1, ROOT);
        dropping.command(0x12, slot.currentPin.getBytes(StandardCharsets.US_ASCII)).requireSuccess();
        WalletJournal journal = new WalletJournal(dropping, PENDING_DIR);
        try {
            journal.create(0x32, ByteBuffer.allocate(8).putInt(amount).putInt(amount).array());
        } catch (IOException expected) {
            slot.hasPendingTx = true;
            slot.pendingAmount = amount;
        }
        CardState after = readStateInternal(slot, false);
        record(slot, "NET_DROP", "TERMINAL", "0x32",
                "Giả lập đứt mạng sau khi thẻ trừ " + amount + " ₫ — giữ file .pending chờ đối soát",
                amount, amount, balBefore, after.balance(), ptsBefore, after.points(), true, 0x9000, elapsed(start),
                actorId, actorName, null, null, null);
        return new SecurityLabResult(
                "NETWORK_DROP", true, "PENDING",
                "Thẻ đã xử lý trừ tiền nhưng phản hồi bị rơi! File .pending đang chờ Retry (có PIN) hoặc Admin Reconcile (không cần PIN).",
                after
        );
    }

    synchronized SecurityLabResult retryPending(
            String cardId, String pinOverride, String actorId, String actorName
    ) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        requireNotRevoked(slot);
        if (!slot.hasPendingTx) throw new IOException("Không có giao dịch chờ (.pending) trên thẻ này.");
        long start = System.nanoTime();
        beginTrace();
        int balBefore = slot.lastBalance;
        int ptsBefore = slot.lastPoints;
        selectSlot(slot);
        slot.card.authenticate(1, ROOT);
        String pin = (pinOverride == null || pinOverride.isBlank()) ? slot.currentPin : pinOverride.trim();
        verifyPinInternal(slot, pin);
        WalletJournal journal = new WalletJournal(slot.card, PENDING_DIR);
        SecureCard.Reply reply = journal.retry();
        slot.hasPendingTx = false;
        slot.pendingAmount = 0;
        CardState after = readStateOnOpenSession(slot);
        record(slot, "RETRY_PENDING", "TERMINAL", "0x32",
                "Retry giao dịch chờ — thẻ trả lại kết quả cũ, KHÔNG trừ tiền lần 2",
                null, null, balBefore, after.balance(), ptsBefore, after.points(), reply.status() == SecureCard.OK, reply.status(), elapsed(start),
                actorId, actorName, null, null, null);
        return new SecurityLabResult(
                "RETRY", reply.status() == SecureCard.OK, "SW %04X".formatted(reply.status()),
                "Retry thành công! Số dư giữ nguyên " + after.balance() + " ₫ (không bị trừ trùng) và đã xóa file .pending.",
                after
        );
    }

    synchronized SecurityLabResult reconcilePending(String cardId, String actorId, String actorName) throws Exception {
        CardSlot slot = resolveSlot(cardId);
        requireNotRevoked(slot);
        if (!slot.hasPendingTx) throw new IOException("Không có giao dịch chờ (.pending) trên thẻ này.");
        long start = System.nanoTime();
        beginTrace();
        int balBefore = slot.lastBalance;
        int ptsBefore = slot.lastPoints;
        selectSlot(slot);
        slot.card.authenticate(2, ADMIN_ROOT);
        WalletJournal journal = new WalletJournal(slot.card, PENDING_DIR);
        SecureCard.Reply reply = journal.reconcile();
        slot.hasPendingTx = false;
        slot.pendingAmount = 0;
        CardState after = readStateInternal(slot, false);
        record(slot, "RECONCILE_PENDING", "ADMIN", "0x30",
                "Admin đối soát giao dịch chờ không cần PIN khách — khôi phục kết quả thành công",
                null, null, balBefore, after.balance(), ptsBefore, after.points(), reply.status() == SecureCard.OK, reply.status(), elapsed(start),
                actorId, actorName, null, null, null);
        return new SecurityLabResult(
                "RECONCILE", reply.status() == SecureCard.OK, "SW %04X".formatted(reply.status()),
                "Admin đối soát thành công bằng lệnh 0x30 mà không cần PIN khách hàng! Đã khôi phục SW %04X và xóa file .pending.".formatted(reply.status()),
                after
        );
    }

    synchronized OverviewPayload overview(String cardId) throws Exception {
        ensureInitialized();
        CardSlot active = resolveSlot(cardId);
        List<CardState> cards = new ArrayList<>();
        long totalBalance = 0;
        long totalPoints = 0;
        int activeCount = 0;
        int lockedCount = 0;
        int revokedCount = 0;
        for (CardSlot slot : fleet.values()) {
            CardState s = toCardState(slot);
            cards.add(s);
            if (slot.revoked) {
                revokedCount++;
            } else {
                activeCount++;
                totalBalance += s.balance();
                totalPoints += s.points();
                if (slot.pinLocked) lockedCount++;
            }
        }
        long cashTopup = 0;
        long transferTopup = 0;
        long sepayTopup = 0;
        long totalDebit = 0;
        Map<String, StaffTopupSummary> byStaff = new LinkedHashMap<>();
        for (TxRecord tx : history) {
            if (!tx.ok()) continue;
            if ("CREDIT".equals(tx.type()) && tx.amount() != null) {
                boolean isSepay = "SEPAY".equalsIgnoreCase(tx.paymentMethod());
                boolean isTransfer = "TRANSFER".equalsIgnoreCase(tx.paymentMethod());
                if (isSepay) {
                    sepayTopup += tx.amount();
                } else if (isTransfer) {
                    transferTopup += tx.amount();
                } else {
                    cashTopup += tx.amount();
                }
                if (!isSepay) {
                    String sid = tx.actorId() != null ? tx.actorId() : "system";
                    String sname = tx.actorName() != null ? tx.actorName() : "Hệ thống";
                    StaffTopupSummary prev = byStaff.get(sid);
                    byStaff.put(sid, new StaffTopupSummary(
                            sid, sname,
                            (prev == null ? 0 : prev.count()) + 1,
                            (prev == null ? 0 : prev.cashTotal()) + (isTransfer ? 0 : tx.amount()),
                            (prev == null ? 0 : prev.transferTotal()) + (isTransfer ? tx.amount() : 0),
                            (prev == null ? 0 : prev.grandTotal()) + tx.amount()
                    ));
                }
            } else if ("DEBIT".equals(tx.type()) && tx.amount() != null) {
                totalDebit += tx.amount();
            }
        }
        DashboardStats stats = new DashboardStats(
                cards.size(), activeCount, lockedCount, revokedCount,
                totalBalance, totalPoints, cashTopup, transferTopup, sepayTopup, totalDebit,
                new ArrayList<>(byStaff.values())
        );
        return new OverviewPayload(
                true,
                postgres.statusMessage(),
                postgres.isConnected(),
                toCardState(active),
                cards,
                CATALOG,
                POS_MENU,
                stats,
                new ArrayList<>(history)
        );
    }

    private CardState readStateInternal(CardSlot slot, boolean refreshProfile) throws Exception {
        if (slot.revoked) return toCardState(slot);
        selectSlot(slot);
        if (slot.pinLocked) {
            slot.card.authenticate(2, ADMIN_ROOT);
            byte[] status = slot.card.command(0x30, new byte[0]).requireSuccess();
            return updateSlotFromStatus(slot, status);
        }
        slot.card.authenticate(1, ROOT);
        verifyPinInternal(slot, slot.currentPin);
        if (refreshProfile) {
            loadProfileOnOpenSession(slot);
        }
        return readStateOnOpenSession(slot);
    }

    private CardState readStateOnOpenSession(CardSlot slot) throws Exception {
        byte[] status = slot.card.command(0x30, new byte[0]).requireSuccess();
        return updateSlotFromStatus(slot, status);
    }

    private long readStatusTx(CardSlot slot) throws Exception {
        byte[] status = slot.card.command(0x30, new byte[0]).requireSuccess();
        return ByteBuffer.wrap(status).getLong(8);
    }

    private void loadProfileOnOpenSession(CardSlot slot) throws Exception {
        byte[] profile = slot.card.command(0x21, new byte[0]).requireSuccess();
        if (profile.length >= 10) {
            int nameLen = Byte.toUnsignedInt(profile[8]);
            if (profile.length >= 10 + nameLen) {
                slot.name = new String(profile, 9, nameLen, StandardCharsets.UTF_8);
                slot.tier = Byte.toUnsignedInt(profile[9 + nameLen]);
            }
        }
    }

    private CardState updateSlotFromStatus(CardSlot slot, byte[] status) {
        ByteBuffer b = ByteBuffer.wrap(status);
        slot.lastBalance = b.getInt(0);
        slot.lastPoints = b.getInt(4);
        slot.lastTx = b.getLong(8);
        return toCardState(slot);
    }

    synchronized CardState findCardByCustomerNum(long customerNum) throws Exception {
        ensureInitialized();
        CardSlot fallback = null;
        for (CardSlot slot : fleet.values()) {
            if (slot.customerNum == customerNum) {
                if (!slot.revoked) return toCardState(slot);
                fallback = slot;
            }
        }
        if (fallback != null) return toCardState(fallback);
        throw new IllegalArgumentException("Không tìm thấy thẻ thành viên cho khách hàng #" + customerNum);
    }

    synchronized CardState reportCardLost(long customerNum, String actorId, String actorName) throws Exception {
        ensureInitialized();
        CardSlot target = null;
        for (CardSlot slot : fleet.values()) {
            if (slot.customerNum == customerNum && !slot.revoked) {
                target = slot;
                break;
            }
        }
        if (target == null) throw new IllegalArgumentException("Không tìm thấy thẻ đang hoạt động để khóa");
        target.reportedLost = true;
        record(target, "REPORT_LOST", "CUSTOMER", "0x00",
                "Khách hàng báo mất thẻ & tạm khóa khẩn cấp từ App", null, null,
                target.lastBalance, target.lastBalance, target.lastPoints, target.lastPoints,
                true, 0x9000, 1L, actorId, actorName, null, null, "Chờ Admin cấp lại thẻ");
        return toCardState(target);
    }

    synchronized CardState creditFromSePay(String cardId, int amount, String orderCode, String sepayTxId) throws Exception {
        return credit(
                cardId, amount, null, orderCode, "SEPAY",
                "SePay tự động (" + sepayTxId + ")", "sepay", "SePay Tự Động"
        );
    }

    synchronized List<TxRecord> transactionsForCustomer(long customerNum) {
        List<String> ownedCardIds = new ArrayList<>();
        for (CardSlot slot : fleet.values()) {
            if (slot.customerNum == customerNum) ownedCardIds.add(slot.cardId);
        }
        List<TxRecord> out = new ArrayList<>();
        for (TxRecord tx : history) {
            if (ownedCardIds.contains(tx.cardId())) {
                if ("CREDIT".equals(tx.type()) || "DEBIT".equals(tx.type()) || "REDEEM".equals(tx.type())
                        || "CHANGE_PIN".equals(tx.type()) || "REPORT_LOST".equals(tx.type()) || "REISSUE_CARD".equals(tx.type())) {
                    out.add(tx);
                }
            }
        }
        return out;
    }

    synchronized List<TxRecord> transactionsForActor(String actorId) {
        List<TxRecord> out = new ArrayList<>();
        for (TxRecord tx : history) {
            if (actorId != null && actorId.equals(tx.actorId())) {
                if ("CREDIT".equals(tx.type()) || "DEBIT".equals(tx.type()) || "REDEEM".equals(tx.type())) {
                    out.add(tx);
                }
            }
        }
        return out;
    }

    private CardState toCardState(CardSlot slot) {
        return new CardState(
                slot.cardId,
                slot.customerIdHex,
                slot.customerNum,
                slot.name,
                slot.tier,
                slot.lastBalance,
                slot.lastPoints,
                slot.lastTx,
                slot.limit,
                slot.personalized,
                slot.pinLocked,
                slot.revoked,
                slot.reportedLost,
                slot.pinTriesRemaining,
                slot.currentPin,
                slot.photoPath != null,
                slot.hasPendingTx,
                slot.pendingAmount
        );
    }

    private void verifyPinInternal(CardSlot slot, String pin) throws Exception {
        SecureCard.Reply reply = slot.card.command(0x12, pin.getBytes(StandardCharsets.US_ASCII));
        if (reply.status() == SecureCard.OK) {
            slot.pinTriesRemaining = 3;
            slot.pinLocked = false;
            return;
        }
        if ((reply.status() & 0xFFF0) == 0x63C0) {
            slot.pinTriesRemaining = reply.status() & 0x0F;
        } else if (reply.status() == 0x6983) {
            slot.pinTriesRemaining = 0;
            slot.pinLocked = true;
        }
        throw new IOException(explainSw(reply.status()));
    }

    private void verifyPinWithInput(
            CardSlot slot, String pinOverride, String type, String label, Integer amount, Integer eligible,
            long start, String actorId, String actorName, String receiptCode, String paymentMethod, String note
    ) throws Exception {
        String pinToUse = (pinOverride == null || pinOverride.isBlank()) ? slot.currentPin : pinOverride.trim();
        validatePinFormat(pinToUse);
        try {
            verifyPinInternal(slot, pinToUse);
        } catch (IOException e) {
            int sw = slot.pinLocked ? 0x6983 : (0x63C0 | slot.pinTriesRemaining);
            record(slot, type, "TERMINAL", "0x12", label + " — " + e.getMessage(), amount, eligible,
                    slot.lastBalance, slot.lastBalance, slot.lastPoints, slot.lastPoints, false, sw, elapsed(start),
                    actorId, actorName, receiptCode, paymentMethod, note);
            throw e;
        }
    }

    private void record(
            CardSlot slot, String type, String role, String ins, String description,
            Integer amount, Integer eligibleAmount,
            int balBefore, int balAfter, int ptsBefore, int ptsAfter,
            boolean ok, int sw, long durationMs,
            String actorId, String actorName, String receiptCode, String paymentMethod, String note
    ) {
        history.addFirst(new TxRecord(
                logSeq.getAndIncrement(),
                LocalTime.now().format(TIME_FMT),
                slot.cardId,
                slot.name,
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
                actorId,
                actorName,
                receiptCode,
                paymentMethod,
                note,
                List.copyOf(activeTrace)
        ));
        while (history.size() > MAX_HISTORY) history.removeLast();
    }

    private static void clearPendingFile(String cardId) {
        try {
            Files.deleteIfExists(PENDING_DIR.resolve(cardId + ".pending"));
            String hexId = HEX.formatHex(cardId.getBytes(StandardCharsets.US_ASCII));
            Files.deleteIfExists(PENDING_DIR.resolve(hexId + ".pending"));
        } catch (IOException ignored) {
        }
    }

    private static String detectExistingPhoto(String customerIdHex) {
        Path jpg = PHOTO_DIR.resolve(customerIdHex + ".jpg");
        if (Files.isRegularFile(jpg)) return jpg.toString();
        Path png = PHOTO_DIR.resolve(customerIdHex + ".png");
        if (Files.isRegularFile(png)) return png.toString();
        return null;
    }

    private static void requireNotRevoked(CardSlot slot) throws IOException {
        if (slot.revoked) throw new IOException("Thẻ này đã bị thu hồi và không thể giao dịch.");
        if (slot.reportedLost) throw new IOException("Thẻ này đang bị khách báo mất và tạm khóa.");
    }

    private static long elapsed(long startNano) {
        return Math.max(1L, (System.nanoTime() - startNano) / 1_000_000L);
    }

    private static void validatePinFormat(String pin) {
        if (pin == null || !pin.matches("^\\d{6}$")) {
            throw new IllegalArgumentException("Mã PIN phải gồm đúng 6 chữ số (0–9)");
        }
    }

    private static void requireAmount(int amount, int limit) {
        if (amount < 1 || amount > limit) {
            throw new IllegalArgumentException("Số tiền phải từ 1 đến " + limit + " đồng");
        }
    }

    private static String hexPreview(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return "";
        int cap = Math.min(bytes.length, 24);
        String hex = HEX.formatHex(bytes, 0, cap).toUpperCase();
        return bytes.length > cap ? hex + "…" : hex;
    }

    private static String tierLabel(int tier) {
        return switch (tier) {
            case 0 -> "Hạng Bạc";
            case 1 -> "Hạng Vàng";
            case 2 -> "Hạng Kim Cương";
            default -> "Hạng " + tier;
        };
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
            case 0x23 -> "INSPECT_CRYPTO";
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
            case 0x6F13 -> "Vượt hạn mức ví tối đa (SW 6F13)";
            case 0x6982 -> "Không có quyền hoặc xác thực/MAC không hợp lệ (SW 6982)";
            case 0x6983 -> "Thẻ đã bị khóa PIN do nhập sai 3 lần (SW 6983)";
            case 0x6985 -> "Trạng thái thẻ không hợp lệ (SW 6985)";
            default -> "Lỗi từ thẻ (SW %04X)".formatted(sw);
        };
    }

    record BranchInfo(String code, String name) {}

    record CryptoSnapshot(
            String cardId,
            String pinSaltHex,
            String wrappedMkUserHex,
            String wrappedMkAdminHex,
            String profileIvHex,
            String encryptedProfileHex
    ) {}

    record OverwriteResult(
            CardState before,
            CardState after,
            CryptoSnapshot cryptoBefore,
            CryptoSnapshot cryptoAfter
    ) {}

    record ReissueResult(
            CardState oldCard,
            CardState newCard,
            CryptoSnapshot oldCrypto,
            CryptoSnapshot newCrypto
    ) {}

    record ServiceItem(int id, String name, int points) {}

    record SalonMenuItem(int id, String name, int price, boolean eligibleForPoints) {}

    record PhotoPayload(String contentType, byte[] bytes) {}

    record ApduStep(String ins, String name, int txBytes, int rxBytes, String cmdHex, String resHex, String sw, long durationMs) {}

    record CardState(
            String cardId,
            String customerId,
            long customerNum,
            String name,
            int tier,
            int balance,
            int points,
            long transaction,
            int limit,
            boolean personalized,
            boolean pinLocked,
            boolean revoked,
            boolean reportedLost,
            int pinTriesRemaining,
            String demoPinHint,
            boolean hasPhoto,
            boolean hasPendingTx,
            int pendingAmount
    ) {}

    record TxRecord(
            int id,
            String time,
            String cardId,
            String customerName,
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
            String actorId,
            String actorName,
            String receiptCode,
            String paymentMethod,
            String note,
            List<ApduStep> apdus
    ) {}

    record StaffTopupSummary(String staffId, String staffName, int count, long cashTotal, long transferTotal, long grandTotal) {}

    record DashboardStats(
            int totalCards,
            int activeCards,
            int lockedCards,
            int revokedCards,
            long totalBalance,
            long totalPoints,
            long cashTopupTotal,
            long transferTopupTotal,
            long sepayTopupTotal,
            long debitTotal,
            List<StaffTopupSummary> staffTopups
    ) {}

    record OverviewPayload(
            boolean connected,
            String source,
            boolean postgresConnected,
            CardState card,
            List<CardState> cards,
            List<ServiceItem> services,
            List<SalonMenuItem> posMenu,
            DashboardStats stats,
            List<TxRecord> transactions
    ) {}

    record SecurityLabResult(String scenario, boolean passed, String statusWord, String message, CardState card) {}
}
