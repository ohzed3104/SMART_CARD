package salon.terminal;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Local-only API for the React demo; all card operations use the real jCardSim applet. */
public final class DemoServer {
    private static final Pattern LOCAL_ORIGIN = Pattern.compile("^https?://(localhost|127\\.0\\.0\\.1)(:\\d+)?$");

    private final VirtualCardService card = new VirtualCardService();

    private DemoServer() {}

    public static void main(String[] args) throws Exception {
        DemoServer app = new DemoServer();
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8081;
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/api/health", app::health);
        server.createContext("/api/card/state", app::state);
        server.createContext("/api/card/tap", app::tap);
        server.createContext("/api/card/reset", app::reset);
        server.createContext("/api/card/credit", app::credit);
        server.createContext("/api/card/debit", app::debit);
        server.createContext("/api/card/redeem", app::redeem);
        server.createContext("/api/card/verify-pin", app::verifyPin);
        server.createContext("/api/card/change-pin", app::changePin);
        server.createContext("/api/card/idempotency-demo", app::idempotencyDemo);
        server.createContext("/api/admin/overview", app::overview);
        server.createContext("/api/admin/profile", app::updateProfile);
        server.createContext("/api/admin/lock-pin", app::lockPin);
        server.createContext("/api/admin/unblock-pin", app::unblockPin);
        server.createContext("/api/database/overview", app::overview);
        server.start();
        System.out.println("Virtual card API: http://localhost:" + port);
    }

    private void health(HttpExchange exchange) throws IOException {
        if (!method(exchange, "GET")) return;
        respond(exchange, 200, "{\"ok\":true,\"mode\":\"virtual\"}");
    }

    private void state(HttpExchange exchange) throws IOException {
        if (!method(exchange, "GET")) return;
        try {
            respond(exchange, 200, json(card.state()));
        } catch (Exception e) {
            error(exchange, e);
        }
    }

    private void tap(HttpExchange exchange) throws IOException {
        if (!method(exchange, "POST")) return;
        try {
            respond(exchange, 200, json(card.tap()));
        } catch (Exception e) {
            error(exchange, e);
        }
    }

    private void reset(HttpExchange exchange) throws IOException {
        if (!method(exchange, "POST")) return;
        try {
            respond(exchange, 200, json(card.reset()));
        } catch (Exception e) {
            error(exchange, e);
        }
    }

    private void credit(HttpExchange exchange) throws IOException {
        if (!method(exchange, "POST")) return;
        try {
            String body = readBody(exchange);
            int amount = parseRequiredInt(body, "amount", 1, 1_000_000, "Số tiền");
            String pin = parseOptionalString(body, "pin");
            respond(exchange, 200, json(card.credit(amount, pin)));
        } catch (Exception e) {
            error(exchange, e);
        }
    }

    private void debit(HttpExchange exchange) throws IOException {
        if (!method(exchange, "POST")) return;
        try {
            String body = readBody(exchange);
            int amount = parseRequiredInt(body, "amount", 1, 1_000_000, "Số tiền");
            Integer eligible = parseOptionalInt(body, "eligibleAmount");
            String pin = parseOptionalString(body, "pin");
            respond(exchange, 200, json(card.debit(amount, eligible, pin)));
        } catch (Exception e) {
            error(exchange, e);
        }
    }

    private void redeem(HttpExchange exchange) throws IOException {
        if (!method(exchange, "POST")) return;
        try {
            String body = readBody(exchange);
            Integer serviceId = parseOptionalInt(body, "serviceId");
            String pin = parseOptionalString(body, "pin");
            respond(exchange, 200, json(card.redeem(serviceId == null ? 1 : serviceId, pin)));
        } catch (Exception e) {
            error(exchange, e);
        }
    }

    private void verifyPin(HttpExchange exchange) throws IOException {
        if (!method(exchange, "POST")) return;
        try {
            String body = readBody(exchange);
            String pin = parseOptionalString(body, "pin");
            respond(exchange, 200, json(card.verifyPinDemo(pin)));
        } catch (Exception e) {
            error(exchange, e);
        }
    }

    private void changePin(HttpExchange exchange) throws IOException {
        if (!method(exchange, "POST")) return;
        try {
            String body = readBody(exchange);
            String oldPin = parseOptionalString(body, "currentPin");
            String newPin = parseOptionalString(body, "newPin");
            respond(exchange, 200, json(card.changePin(oldPin, newPin)));
        } catch (Exception e) {
            error(exchange, e);
        }
    }

    private void idempotencyDemo(HttpExchange exchange) throws IOException {
        if (!method(exchange, "POST")) return;
        try {
            String body = readBody(exchange);
            Integer amount = parseOptionalInt(body, "amount");
            respond(exchange, 200, json(card.idempotencyDemo(amount == null ? 10_000 : amount)));
        } catch (Exception e) {
            error(exchange, e);
        }
    }

    private void updateProfile(HttpExchange exchange) throws IOException {
        if (!method(exchange, "POST")) return;
        try {
            String body = readBody(exchange);
            String name = parseOptionalString(body, "name");
            int tier = parseRequiredInt(body, "tier", 0, 2, "Hạng thành viên");
            respond(exchange, 200, json(card.updateProfile(name, tier)));
        } catch (Exception e) {
            error(exchange, e);
        }
    }

    private void lockPin(HttpExchange exchange) throws IOException {
        if (!method(exchange, "POST")) return;
        try {
            respond(exchange, 200, json(card.lockPinDemo()));
        } catch (Exception e) {
            error(exchange, e);
        }
    }

    private void unblockPin(HttpExchange exchange) throws IOException {
        if (!method(exchange, "POST")) return;
        try {
            respond(exchange, 200, json(card.unblockPinDemo()));
        } catch (Exception e) {
            error(exchange, e);
        }
    }

    private void overview(HttpExchange exchange) throws IOException {
        if (!method(exchange, "GET")) return;
        try {
            VirtualCardService.CardState current = card.state();
            String body = "{\"connected\":true,\"source\":\"jCardSim mirror\",\"card\":" + json(current)
                    + ",\"services\":" + jsonServices(VirtualCardService.CATALOG)
                    + ",\"transactions\":" + jsonHistory(card.history()) + "}";
            respond(exchange, 200, body);
        } catch (Exception e) {
            error(exchange, e);
        }
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static int parseRequiredInt(String body, String key, int min, int max, String label) {
        Integer value = parseOptionalInt(body, key);
        if (value == null) throw new IllegalArgumentException(label + " phải là số nguyên hợp lệ");
        if (value < min || value > max) {
            throw new IllegalArgumentException(label + " phải nằm trong khoảng " + min + " đến " + max);
        }
        return value;
    }

    private static Integer parseOptionalInt(String body, String key) {
        if (body == null || body.isBlank()) return null;
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(-?\\d+)(?!\\.)");
        Matcher m = p.matcher(body);
        if (!m.find()) return null;
        try {
            long parsed = Long.parseLong(m.group(1));
            if (parsed < Integer.MIN_VALUE || parsed > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Giá trị vượt giới hạn số nguyên");
            }
            return (int) parsed;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Số không hợp lệ");
        }
    }

    private static String parseOptionalString(String body, String key) {
        if (body == null || body.isBlank()) return null;
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
        Matcher m = p.matcher(body);
        if (!m.find()) return null;
        String raw = m.group(1);
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\\' && i + 1 < raw.length()) {
                char next = raw.charAt(++i);
                switch (next) {
                    case '"' -> out.append('"');
                    case '\\' -> out.append('\\');
                    case 'n' -> out.append('\n');
                    case 'r' -> out.append('\r');
                    case 't' -> out.append('\t');
                    case 'u' -> {
                        if (i + 4 < raw.length()) {
                            out.append((char) Integer.parseInt(raw.substring(i + 1, i + 5), 16));
                            i += 4;
                        }
                    }
                    default -> out.append(next);
                }
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private boolean method(HttpExchange exchange, String expected) throws IOException {
        addCorsHeaders(exchange);
        if ("OPTIONS".equals(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return false;
        }
        if (expected.equals(exchange.getRequestMethod())) return true;
        respond(exchange, 405, "{\"error\":\"Method not allowed\"}");
        return false;
    }

    private void addCorsHeaders(HttpExchange exchange) {
        String origin = exchange.getRequestHeaders().getFirst("Origin");
        String allowed = (origin != null && LOCAL_ORIGIN.matcher(origin).matches())
                ? origin
                : "http://localhost:5173";
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", allowed);
        exchange.getResponseHeaders().set("Vary", "Origin");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
    }

    private void error(HttpExchange exchange, Exception e) throws IOException {
        respond(exchange, 400, "{\"error\":\"" + escape(e.getMessage()) + "\"}");
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        addCorsHeaders(exchange);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private static String json(VirtualCardService.CardState s) {
        return "{\"cardId\":\"" + s.cardId()
                + "\",\"customerId\":\"" + s.customerId()
                + "\",\"name\":\"" + escape(s.name())
                + "\",\"tier\":" + s.tier()
                + ",\"balance\":" + s.balance()
                + ",\"points\":" + s.points()
                + ",\"transaction\":" + s.transaction()
                + ",\"limit\":" + s.limit()
                + ",\"personalized\":" + s.personalized()
                + ",\"pinLocked\":" + s.pinLocked()
                + ",\"pinTriesRemaining\":" + s.pinTriesRemaining()
                + ",\"demoPinHint\":\"" + escape(s.demoPinHint()) + "\"}";
    }

    private static String jsonServices(List<VirtualCardService.ServiceItem> items) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < items.size(); i++) {
            VirtualCardService.ServiceItem item = items.get(i);
            if (i > 0) sb.append(',');
            sb.append("{\"id\":").append(item.id())
                    .append(",\"name\":\"").append(escape(item.name()))
                    .append("\",\"points\":").append(item.points()).append('}');
        }
        return sb.append(']').toString();
    }

    private static String jsonHistory(List<VirtualCardService.TxRecord> records) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < records.size(); i++) {
            VirtualCardService.TxRecord r = records.get(i);
            if (i > 0) sb.append(',');
            sb.append("{\"id\":").append(r.id())
                    .append(",\"time\":\"").append(escape(r.time()))
                    .append("\",\"cardId\":\"").append(escape(r.cardId()))
                    .append("\",\"type\":\"").append(escape(r.type()))
                    .append("\",\"role\":\"").append(escape(r.role()))
                    .append("\",\"ins\":\"").append(escape(r.ins()))
                    .append("\",\"description\":\"").append(escape(r.description()))
                    .append("\",\"amount\":").append(r.amount() == null ? "null" : r.amount())
                    .append(",\"eligibleAmount\":").append(r.eligibleAmount() == null ? "null" : r.eligibleAmount())
                    .append(",\"balanceBefore\":").append(r.balanceBefore())
                    .append(",\"balanceAfter\":").append(r.balanceAfter())
                    .append(",\"pointsBefore\":").append(r.pointsBefore())
                    .append(",\"pointsAfter\":").append(r.pointsAfter())
                    .append(",\"ok\":").append(r.ok())
                    .append(",\"statusWord\":\"").append(escape(r.statusWord()))
                    .append("\",\"durationMs\":").append(r.durationMs())
                    .append(",\"apdus\":").append(jsonApdus(r.apdus()))
                    .append('}');
        }
        return sb.append(']').toString();
    }

    private static String jsonApdus(List<VirtualCardService.ApduStep> steps) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < steps.size(); i++) {
            VirtualCardService.ApduStep s = steps.get(i);
            if (i > 0) sb.append(',');
            sb.append("{\"ins\":\"").append(escape(s.ins()))
                    .append("\",\"name\":\"").append(escape(s.name()))
                    .append("\",\"txBytes\":").append(s.txBytes())
                    .append(",\"rxBytes\":").append(s.rxBytes())
                    .append(",\"sw\":\"").append(escape(s.sw()))
                    .append("\",\"durationMs\":").append(s.durationMs()).append('}');
        }
        return sb.append(']').toString();
    }

    private static String escape(String value) {
        if (value == null) return "error";
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '"' -> sb.append("\\\"");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        return sb.toString();
    }
}
