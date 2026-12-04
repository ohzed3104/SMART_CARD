package salon.terminal;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.util.HashMap;
import java.util.Map;

/** Optional PostgreSQL mirror writer; gracefully falls back to in-memory when Docker is offline. */
final class PostgresMirror {
    private final String url;
    private final String user;
    private final String password;
    private volatile boolean connected;
    private volatile String statusMessage;

    PostgresMirror() {
        Map<String, String> env = loadDotEnv();
        String host = env.getOrDefault("POSTGRES_HOST", "127.0.0.1");
        String port = env.getOrDefault("POSTGRES_PORT", "5432");
        String db = env.getOrDefault("POSTGRES_DB", "salon");
        this.user = env.getOrDefault("POSTGRES_USER", "salon");
        this.password = env.getOrDefault("POSTGRES_PASSWORD", "salon_dev_only");
        this.url = "jdbc:postgresql://" + host + ":" + port + "/" + db;
        probe();
    }

    synchronized boolean probe() {
        DriverManager.setLoginTimeout(2);
        try (Connection conn = DriverManager.getConnection(url, user, password)) {
            connected = conn.isValid(2);
            statusMessage = connected ? "PostgreSQL Connected (" + url + ")" : "In-Memory Mirror";
        } catch (Exception e) {
            connected = false;
            statusMessage = "In-Memory Mirror (PostgreSQL offline)";
        }
        return connected;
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
            connected = false;
            statusMessage = "In-Memory Mirror (PostgreSQL disconnected)";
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
            connected = false;
            statusMessage = "In-Memory Mirror (PostgreSQL disconnected)";
        }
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
                // ignore .env read errors
            }
        }
        return result;
    }
}
