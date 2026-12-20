package salon.terminal;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

/** Optional PostgreSQL mirror writer; auto-creates schema and gracefully falls back when Docker is offline. */
final class PostgresMirror {
    private final Map<String, String> env;
    private final String url;
    private final String user;
    private final String password;
    private volatile boolean connected;
    private volatile String statusMessage;

    PostgresMirror() {
        this.env = loadDotEnv();
        String host = env.getOrDefault("POSTGRES_HOST", "127.0.0.1");
        String port = env.getOrDefault("POSTGRES_PORT", "5439");
        String db = env.getOrDefault("POSTGRES_DB", "salon");
        this.user = env.getOrDefault("POSTGRES_USER", "salon");
        this.password = env.getOrDefault("POSTGRES_PASSWORD", "salon_dev_only");
        this.url = "jdbc:postgresql://" + host + ":" + port + "/" + db;
        probe();
    }

    String envValue(String key, String fallback) {
        String v = env.get(key);
        return (v == null || v.isBlank()) ? fallback : v.trim();
    }

    synchronized boolean probe() {
        DriverManager.setLoginTimeout(2);
        try (Connection conn = DriverManager.getConnection(url, user, password)) {
            connected = conn.isValid(2);
            if (connected) {
                ensureTables(conn);
                statusMessage = "PostgreSQL Connected (" + url + ")";
            } else {
                statusMessage = "In-Memory Mirror";
            }
        } catch (Exception e) {
            connected = false;
            System.err.println("[PostgresMirror] Connect failed (" + url + "): " + e);
            statusMessage = "In-Memory Mirror (" + e.getClass().getSimpleName() + ")";
        }
        return connected;
    }

    private static void ensureTables(Connection conn) throws Exception {
        try (Statement st = conn.createStatement()) {
            st.execute("""
                    CREATE TABLE IF NOT EXISTS customer_card_mirror (
                      customer_id BIGINT PRIMARY KEY,
                      card_id VARCHAR(32) NOT NULL UNIQUE,
                      full_name VARCHAR(64) NOT NULL,
                      tier SMALLINT NOT NULL CHECK (tier BETWEEN 0 AND 2),
                      photo_path TEXT,
                      created_at TIMESTAMPTZ NOT NULL DEFAULT now()
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS wallet_transaction_mirror (
                      id BIGSERIAL PRIMARY KEY,
                      card_id VARCHAR(32) NOT NULL,
                      tx_id BIGINT NOT NULL,
                      instruction SMALLINT NOT NULL,
                      amount BIGINT,
                      points BIGINT,
                      status INTEGER NOT NULL,
                      created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                      UNIQUE (card_id, tx_id)
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS customer_accounts (
                      phone VARCHAR(20) PRIMARY KEY,
                      password_hash VARCHAR(128) NOT NULL,
                      salt VARCHAR(64) NOT NULL,
                      customer_id BIGINT NOT NULL UNIQUE,
                      full_name VARCHAR(64) NOT NULL,
                      created_at TIMESTAMPTZ NOT NULL DEFAULT now()
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS salon_bookings (
                      id VARCHAR(24) PRIMARY KEY,
                      customer_id BIGINT NOT NULL,
                      card_id VARCHAR(32) NOT NULL,
                      customer_name VARCHAR(64) NOT NULL,
                      services_json TEXT NOT NULL,
                      total_amount BIGINT NOT NULL,
                      eligible_amount BIGINT NOT NULL,
                      stylist VARCHAR(64) NOT NULL,
                      branch_code VARCHAR(8) NOT NULL DEFAULT 'RS01',
                      appointment_time VARCHAR(40) NOT NULL,
                      status VARCHAR(20) NOT NULL,
                      note TEXT,
                      created_at TIMESTAMPTZ NOT NULL DEFAULT now()
                    )""");
            st.execute("ALTER TABLE salon_bookings ADD COLUMN IF NOT EXISTS branch_code VARCHAR(8) NOT NULL DEFAULT 'RS01'");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS sepay_topup_orders (
                      id VARCHAR(24) PRIMARY KEY,
                      order_code VARCHAR(32) NOT NULL UNIQUE,
                      customer_id BIGINT NOT NULL,
                      card_id VARCHAR(32) NOT NULL,
                      amount BIGINT NOT NULL,
                      status VARCHAR(20) NOT NULL,
                      sepay_tx_id VARCHAR(64) UNIQUE,
                      qr_url TEXT NOT NULL,
                      created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                      paid_at TIMESTAMPTZ
                    )""");
            st.execute("ALTER TABLE customer_card_mirror ALTER COLUMN card_id TYPE VARCHAR(32) USING trim(card_id)");
            st.execute("ALTER TABLE wallet_transaction_mirror ALTER COLUMN card_id TYPE VARCHAR(32) USING trim(card_id)");
            st.execute("ALTER TABLE salon_bookings ALTER COLUMN card_id TYPE VARCHAR(32) USING trim(card_id)");
            st.execute("ALTER TABLE sepay_topup_orders ALTER COLUMN card_id TYPE VARCHAR(32) USING trim(card_id)");
        }
    }

    /** Clears stale simulator mirror rows when a fresh in-memory jCardSim session starts so DB matches live chip 1:1. */
    void resetMirrorForFreshSession() {
        if (!connected) return;
        try (Connection conn = DriverManager.getConnection(url, user, password);
             Statement st = conn.createStatement()) {
            st.execute("TRUNCATE TABLE wallet_transaction_mirror, salon_bookings, sepay_topup_orders, customer_card_mirror, customer_accounts RESTART IDENTITY");
        } catch (Exception e) {
            markDisconnected(e);
        }
    }

    boolean isConnected() {
        return connected;
    }

    String statusMessage() {
        return statusMessage;
    }

    void mirrorCard(long customerId, String cardId, String fullName, int tier, String photoPath) {
        if (!connected) return;
        String sql = """
                INSERT INTO customer_card_mirror (customer_id, card_id, full_name, tier, photo_path)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (customer_id) DO UPDATE SET
                    card_id = EXCLUDED.card_id,
                    full_name = EXCLUDED.full_name,
                    tier = EXCLUDED.tier,
                    photo_path = COALESCE(EXCLUDED.photo_path, customer_card_mirror.photo_path)
                """;
        try (Connection conn = DriverManager.getConnection(url, user, password);
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, customerId);
            ps.setString(2, cardId);
            ps.setString(3, fullName);
            ps.setShort(4, (short) tier);
            ps.setString(5, photoPath);
            ps.executeUpdate();
        } catch (Exception e) {
            markDisconnected(e);
        }
    }

    void mirrorTransaction(String cardId, long txId, int ins, Integer amount, Integer points, int status) {
        if (!connected || txId <= 0) return;
        String sql = """
                INSERT INTO wallet_transaction_mirror (card_id, tx_id, instruction, amount, points, status)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (card_id, tx_id) DO NOTHING
                """;
        try (Connection conn = DriverManager.getConnection(url, user, password);
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, cardId);
            ps.setLong(2, txId);
            ps.setShort(3, (short) ins);
            if (amount == null) ps.setNull(4, java.sql.Types.BIGINT);
            else ps.setLong(4, amount);
            if (points == null) ps.setNull(5, java.sql.Types.BIGINT);
            else ps.setLong(5, points);
            ps.setInt(6, status);
            ps.executeUpdate();
        } catch (Exception e) {
            markDisconnected(e);
        }
    }

    void mirrorCustomerAccount(String phone, String hash, String salt, long customerId, String fullName) {
        if (!connected) return;
        String sql = """
                INSERT INTO customer_accounts (phone, password_hash, salt, customer_id, full_name)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (phone) DO UPDATE SET
                    full_name = EXCLUDED.full_name
                """;
        try (Connection conn = DriverManager.getConnection(url, user, password);
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, phone);
            ps.setString(2, hash);
            ps.setString(3, salt);
            ps.setLong(4, customerId);
            ps.setString(5, fullName);
            ps.executeUpdate();
        } catch (Exception e) {
            markDisconnected(e);
        }
    }

    void mirrorBooking(
            String id, long customerId, String cardId, String customerName, String servicesJson,
            long totalAmount, long eligibleAmount, String stylist, String branchCode, String appointmentTime, String status, String note
    ) {
        if (!connected) return;
        String sql = """
                INSERT INTO salon_bookings
                    (id, customer_id, card_id, customer_name, services_json, total_amount, eligible_amount, stylist, branch_code, appointment_time, status, note)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET
                    status = EXCLUDED.status,
                    card_id = EXCLUDED.card_id,
                    branch_code = EXCLUDED.branch_code
                """;
        try (Connection conn = DriverManager.getConnection(url, user, password);
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, id);
            ps.setLong(2, customerId);
            ps.setString(3, cardId);
            ps.setString(4, customerName);
            ps.setString(5, servicesJson);
            ps.setLong(6, totalAmount);
            ps.setLong(7, eligibleAmount);
            ps.setString(8, stylist);
            ps.setString(9, branchCode == null || branchCode.isBlank() ? "RS01" : branchCode);
            ps.setString(10, appointmentTime);
            ps.setString(11, status);
            ps.setString(12, note);
            ps.executeUpdate();
        } catch (Exception e) {
            markDisconnected(e);
        }
    }

    void mirrorSepayOrder(
            String id, String orderCode, long customerId, String cardId, long amount,
            String status, String sepayTxId, String qrUrl
    ) {
        if (!connected) return;
        String sql = """
                INSERT INTO sepay_topup_orders
                    (id, order_code, customer_id, card_id, amount, status, sepay_tx_id, qr_url, paid_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, CASE WHEN ? = 'PAID' THEN now() ELSE NULL END)
                ON CONFLICT (id) DO UPDATE SET
                    card_id = EXCLUDED.card_id,
                    status = EXCLUDED.status,
                    sepay_tx_id = COALESCE(EXCLUDED.sepay_tx_id, sepay_topup_orders.sepay_tx_id),
                    paid_at = CASE WHEN EXCLUDED.status = 'PAID' THEN COALESCE(sepay_topup_orders.paid_at, now()) ELSE sepay_topup_orders.paid_at END
                """;
        try (Connection conn = DriverManager.getConnection(url, user, password);
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, id);
            ps.setString(2, orderCode);
            ps.setLong(3, customerId);
            ps.setString(4, cardId);
            ps.setLong(5, amount);
            ps.setString(6, status);
            if (sepayTxId == null) ps.setNull(7, java.sql.Types.VARCHAR);
            else ps.setString(7, sepayTxId);
            ps.setString(8, qrUrl);
            ps.setString(9, status);
            ps.executeUpdate();
        } catch (Exception e) {
            markDisconnected(e);
        }
    }

    private void markDisconnected(Exception e) {
        System.err.println("[PostgresMirror] Write failed: " + e.getMessage());
        connected = false;
        statusMessage = "In-Memory Mirror (PostgreSQL disconnected)";
    }

    private static Map<String, String> loadDotEnv() {
        Map<String, String> result = new HashMap<>(System.getenv());
        Path dotEnv = Path.of(".env");
        if (Files.isRegularFile(dotEnv)) {
            try {
                for (String line : Files.readAllLines(dotEnv)) {
                    String trimmed = line.trim();
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
                    int idx = trimmed.indexOf('=');
                    if (idx > 0) {
                        String k = trimmed.substring(0, idx).trim();
                        String v = trimmed.substring(idx + 1).trim();
                        result.putIfAbsent(k, v);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return result;
    }
}
