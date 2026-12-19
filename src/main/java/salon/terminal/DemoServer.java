package salon.terminal;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** REST API for Rosé Hair Salon (Web Staff/Admin + Android Customer App + SePay Webhook). */
public final class DemoServer {
    private static final Pattern LOCAL_ORIGIN = Pattern.compile("^https?://(localhost|127\\.0\\.0\\.1)(:\\d+)?$");
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();

    private final AuthService auth = new AuthService();
    private final PostgresMirror postgres = new PostgresMirror();
    private final CardFleetService fleet = new CardFleetService(postgres);
    private final CustomerPortalService customerPortal = new CustomerPortalService(fleet, auth, postgres);
    private final VirtualPortManager portManager = new VirtualPortManager(fleet);

    private DemoServer() {}

    public static void main(String[] args) throws Exception {
        DemoServer app = new DemoServer();
        app.fleet.ensureInitialized();
        app.customerPortal.seedDefaultAccounts();
        app.portManager.initDefaultPort(app.fleet.activeCardId());
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8081;
        // Bind 0.0.0.0 so Android Emulator (10.0.2.2) and LAN devices can reach the API
        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);

        // System & Staff/Admin Auth
        server.createContext("/api/health", app::health);
        server.createContext("/api/auth/accounts", app::demoAccounts);
        server.createContext("/api/auth/login", app::login);
        server.createContext("/api/auth/logout", app::logout);
        server.createContext("/api/auth/me", app::me);

        // Customer Android App Portal (RBAC: CUSTOMER)
        server.createContext("/api/customer/register", app::customerRegister);
        server.createContext("/api/customer/login", app::customerLogin);
        server.createContext("/api/customer/dashboard", app::customerDashboard);
        server.createContext("/api/customer/bookings", app::customerBookings);
        server.createContext("/api/customer/bookings/cancel", app::customerCancelBooking);
        server.createContext("/api/customer/sepay/create", app::customerCreateSepay);
        server.createContext("/api/customer/sepay/status", app::customerSepayStatus);
        server.createContext("/api/customer/report-lost", app::customerReportLost);
        server.createContext("/api/customer/change-pin", app::customerChangePin);
        server.createContext("/api/customer/photo", app::customerUploadPhoto);

        // SePay Automated Webhook
        server.createContext("/api/webhooks/sepay", app::sepayWebhook);

        // Staff POS Portal (RBAC: STAFF / ADMIN)
        server.createContext("/api/staff/overview", app::staffOverview);
        server.createContext("/api/staff/topup/challenge", app::topupChallenge);
        server.createContext("/api/staff/topup/confirm", app::topupConfirm);
        server.createContext("/api/staff/bookings/complete", app::staffCompleteBooking);

        // Card Operations (STAFF / ADMIN)
        server.createContext("/api/card/state", app::state);
        server.createContext("/api/card/tap", app::tap);
        server.createContext("/api/card/reset", app::reset);
        server.createContext("/api/card/credit", app::credit);
        server.createContext("/api/card/debit", app::debit);
        server.createContext("/api/card/redeem", app::redeem);
        server.createContext("/api/card/verify-pin", app::verifyPin);
        server.createContext("/api/card/change-pin", app::changePin);
        server.createContext("/api/card/idempotency-demo", app::idempotencyDemo);
        server.createContext("/api/card/photo", app::getPhoto);

        // Admin Portal (RBAC: ADMIN ONLY)
        server.createContext("/api/admin/overview", app::adminOverview);
        server.createContext("/api/admin/cards/issue", app::issueCard);
        server.createContext("/api/admin/cards/reissue", app::reissueCard);
        server.createContext("/api/admin/profile", app::updateProfile);
        server.createContext("/api/admin/photo", app::uploadPhoto);
        server.createContext("/api/admin/lock-pin", app::lockPin);
        server.createContext("/api/admin/unblock-pin", app::unblockPin);
        server.createContext("/api/admin/postgres/probe", app::probePostgres);
        server.createContext("/api/admin/sepay/simulate", app::adminSimulateSepay);

        // Security & Technical Lab (RBAC: ADMIN ONLY)
        server.createContext("/api/lab/replay", app::labReplay);
        server.createContext("/api/lab/tamper", app::labTamper);
        server.createContext("/api/lab/network-drop", app::labNetworkDrop);
        server.createContext("/api/lab/retry", app::labRetry);
        server.createContext("/api/lab/reconcile", app::labReconcile);
        server.createContext("/api/lab/crypto", app::labCryptoInspect);
        server.createContext("/api/lab/ports", app::labPorts);
        server.createContext("/api/lab/ports/remove", app::labPortRemove);
        server.createContext("/api/lab/ports/auth", app::labPortAuth);

        // Legacy/Full Overview (ADMIN or unauthenticated CLI test)
        server.createContext("/api/database/overview", app::overview);

        server.start();
        System.out.println("Rosé Salon API: http://0.0.0.0:" + port + " (" + app.postgres.statusMessage() + ")");
    }

    private void health(HttpExchange ex) throws IOException {
        if (!method(ex, "GET")) return;
        respondJson(ex, 200, Map.of(
                "ok", true,
                "mode", "virtual",
                "postgres", postgres.isConnected(),
                "mirrorStatus", postgres.statusMessage()
        ));
    }

    private void demoAccounts(HttpExchange ex) throws IOException {
        if (!method(ex, "GET")) return;
        respondJson(ex, 200, Map.of("accounts", auth.demoAccounts()));
    }

    private void login(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        try {
            JsonObject body = readJson(ex);
            respondJson(ex, 200, auth.login(optString(body, "username"), optString(body, "password")));
        } catch (Exception e) {
            error(ex, 401, e);
        }
    }

    private void logout(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        auth.logout(ex.getRequestHeaders().getFirst("X-Session-Token"));
        respondJson(ex, 200, Map.of("ok", true));
    }

    private void me(HttpExchange ex) throws IOException {
        if (!method(ex, "GET")) return;
        AuthService.SessionInfo session = resolveSession(ex);
        if (session == null) {
            respondJson(ex, 401, Map.of("error", "Chưa đăng nhập"));
            return;
        }
        respondJson(ex, 200, session);
    }

    /* ==================== CUSTOMER PORTAL (ANDROID APP) ==================== */
    private void customerRegister(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        try {
            JsonObject body = readJson(ex);
            AuthService.SessionInfo session = customerPortal.register(
                    optString(body, "phone"),
                    optString(body, "password"),
                    optString(body, "fullName"),
                    optString(body, "branchCode")
            );
            respondJson(ex, 200, session);
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void customerLogin(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        try {
            JsonObject body = readJson(ex);
            AuthService.SessionInfo session = customerPortal.login(
                    optString(body, "phone"),
                    optString(body, "password")
            );
            respondJson(ex, 200, session);
        } catch (Exception e) {
            error(ex, 401, e);
        }
    }

    private void customerDashboard(HttpExchange ex) throws IOException {
        if (!method(ex, "GET")) return;
        AuthService.SessionInfo customer = requireCustomer(ex);
        if (customer == null) return;
        try {
            respondJson(ex, 200, customerPortal.customerDashboard(customer.customerNum(), customer.phone()));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void customerBookings(HttpExchange ex) throws IOException {
        if ("GET".equals(ex.getRequestMethod())) {
            addCorsHeaders(ex);
            AuthService.SessionInfo customer = requireCustomer(ex);
            if (customer == null) return;
            try {
                var dash = customerPortal.customerDashboard(customer.customerNum(), customer.phone());
                respondJson(ex, 200, Map.of("bookings", dash.bookings()));
            } catch (Exception e) {
                error(ex, 400, e);
            }
            return;
        }
        if (!method(ex, "POST")) return;
        AuthService.SessionInfo customer = requireCustomer(ex);
        if (customer == null) return;
        try {
            JsonObject body = readJson(ex);
            List<Integer> serviceIds = new ArrayList<>();
            if (body.has("serviceIds") && body.get("serviceIds").isJsonArray()) {
                JsonArray arr = body.getAsJsonArray("serviceIds");
                for (JsonElement el : arr) serviceIds.add(el.getAsInt());
            }
            respondJson(ex, 200, customerPortal.createBooking(
                    customer.customerNum(),
                    serviceIds,
                    optString(body, "stylist"),
                    optString(body, "branchCode"),
                    optString(body, "appointmentTime"),
                    optString(body, "note")
            ));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void customerCancelBooking(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        AuthService.SessionInfo customer = requireCustomer(ex);
        if (customer == null) return;
        try {
            JsonObject body = readJson(ex);
            respondJson(ex, 200, customerPortal.cancelBooking(customer.customerNum(), optString(body, "bookingId")));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void customerCreateSepay(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        AuthService.SessionInfo customer = requireCustomer(ex);
        if (customer == null) return;
        try {
            JsonObject body = readJson(ex);
            int amount = reqInt(body, "amount");
            respondJson(ex, 200, customerPortal.createSepayOrder(customer.customerNum(), amount));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void customerSepayStatus(HttpExchange ex) throws IOException {
        if (!method(ex, "GET")) return;
        AuthService.SessionInfo customer = requireCustomer(ex);
        if (customer == null) return;
        try {
            String code = queryParam(ex, "orderCode");
            var order = customerPortal.getOrderForCustomer(customer.customerNum(), code);
            var card = fleet.findCardByCustomerNum(customer.customerNum());
            respondJson(ex, 200, Map.of("order", order, "card", card));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void customerReportLost(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        AuthService.SessionInfo customer = requireCustomer(ex);
        if (customer == null) return;
        try {
            var card = fleet.reportCardLost(customer.customerNum(), customer.username(), customer.fullName());
            respondJson(ex, 200, card);
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void customerChangePin(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        AuthService.SessionInfo customer = requireCustomer(ex);
        if (customer == null) return;
        try {
            JsonObject body = readJson(ex);
            var ownedCard = fleet.findCardByCustomerNum(customer.customerNum());
            var updated = fleet.changePin(
                    ownedCard.cardId(),
                    optString(body, "oldPin"),
                    optString(body, "newPin"),
                    customer.username(),
                    customer.fullName() + " (App)"
            );
            respondJson(ex, 200, updated);
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void customerUploadPhoto(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        AuthService.SessionInfo customer = requireCustomer(ex);
        if (customer == null) return;
        try {
            JsonObject body = readJson(ex);
            var ownedCard = fleet.findCardByCustomerNum(customer.customerNum());
            respondJson(ex, 200, fleet.uploadPhoto(
                    ownedCard.cardId(),
                    optString(body, "dataUrl"),
                    customer.username(),
                    customer.fullName() + " (App)"
            ));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    /* ==================== SEPAY WEBHOOK ==================== */
    private void sepayWebhook(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        String authHeader = ex.getRequestHeaders().getFirst("Authorization");
        if (!customerPortal.verifySepayApiKey(authHeader)) {
            respondJson(ex, 401, Map.of("success", false, "error", "Invalid SePay Apikey"));
            return;
        }
        try {
            JsonObject body = readJson(ex);
            String txId = body.has("id") && !body.get("id").isJsonNull() ? body.get("id").getAsString() : optString(body, "referenceCode");
            String transferType = optString(body, "transferType");
            int amount = reqInt(body, "transferAmount");
            String content = optString(body, "content");
            if (content == null || content.isBlank()) content = optString(body, "description");
            respondJson(ex, 200, customerPortal.handleSepayWebhook(txId, transferType, amount, content));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void adminSimulateSepay(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            String orderCode = optString(body, "orderCode");
            int amount = reqInt(body, "amount");
            respondJson(ex, 200, customerPortal.handleSepayWebhook(
                    "SIM-" + System.currentTimeMillis(), "in", amount, "Thanh toan " + orderCode
            ));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    /* ==================== STAFF POS PORTAL ==================== */
    private void staffOverview(HttpExchange ex) throws IOException {
        if (!method(ex, "GET")) return;
        AuthService.SessionInfo actor = requireStaffOrAdmin(ex);
        if (actor == null) return;
        try {
            CardFleetService.OverviewPayload full = fleet.overview(queryParam(ex, "cardId"));
            Map<String, Object> scoped = new LinkedHashMap<>();
            scoped.put("connected", true);
            scoped.put("card", full.card());
            scoped.put("cards", full.cards());
            scoped.put("services", full.services());
            scoped.put("posMenu", full.posMenu());
            scoped.put("bookings", customerPortal.allBookings());
            scoped.put("shiftTransactions", fleet.transactionsForActor(actor.username()));
            respondJson(ex, 200, scoped);
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void staffCompleteBooking(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (requireStaffOrAdmin(ex) == null) return;
        try {
            JsonObject body = readJson(ex);
            respondJson(ex, 200, customerPortal.completeBooking(optString(body, "bookingId")));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    /* ==================== CARD OPERATIONS ==================== */
    private void state(HttpExchange ex) throws IOException {
        if (!method(ex, "GET")) return;
        if (requireStaffOrAdmin(ex) == null) return;
        try {
            respondJson(ex, 200, fleet.state(queryParam(ex, "cardId")));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void tap(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        AuthService.SessionInfo actor = requireStaffOrAdmin(ex);
        if (actor == null) return;
        try {
            JsonObject body = readJson(ex);
            respondJson(ex, 200, fleet.tap(optString(body, "cardId"), actorId(actor), actorName(actor)));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void reset(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            AuthService.SessionInfo actor = resolveSession(ex);
            respondJson(ex, 200, fleet.reset(optString(body, "cardId"), actorId(actor), actorName(actor)));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void credit(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        AuthService.SessionInfo actor = requireStaffOrAdmin(ex);
        if (actor == null) return;
        try {
            JsonObject body = readJson(ex);
            int amount = reqInt(body, "amount");
            respondJson(ex, 200, fleet.credit(
                    optString(body, "cardId"),
                    amount,
                    optString(body, "pin"),
                    optString(body, "receiptCode"),
                    optString(body, "paymentMethod"),
                    optString(body, "note"),
                    actorId(actor),
                    actorName(actor)
            ));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void topupChallenge(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        AuthService.SessionInfo actor = requireStaffOrAdmin(ex);
        if (actor == null) return;
        try {
            JsonObject body = readJson(ex);
            String cardId = optString(body, "cardId");
            int amount = reqInt(body, "amount");
            CardFleetService.CardState current = fleet.state(cardId);
            if (current.revoked() || current.reportedLost()) throw new IllegalStateException("Thẻ đang bị khóa hoặc thu hồi");
            if (current.pinLocked()) throw new IllegalStateException("Thẻ đang bị khóa PIN");
            if (amount < 1 || amount > current.limit()) {
                throw new IllegalArgumentException("Số tiền nạp phải từ 1 đến " + current.limit() + " đồng");
            }
            if ((long) current.balance() + amount > current.limit()) {
                throw new IllegalArgumentException("Số dư sau nạp vượt hạn mức ví tối đa " + current.limit() + " đồng");
            }
            respondJson(ex, 200, auth.createTopupChallenge(
                    current.cardId(), current.name(), amount,
                    optString(body, "paymentMethod"), optString(body, "note"), actor
            ));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void topupConfirm(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        AuthService.SessionInfo actor = requireStaffOrAdmin(ex);
        if (actor == null) return;
        try {
            JsonObject body = readJson(ex);
            String challengeId = optString(body, "challengeId");
            String confirmCode = optString(body, "confirmCode");
            String cardId = optString(body, "cardId");
            int amount = reqInt(body, "amount");
            AuthService.TopupChallenge verified = auth.consumeTopupChallenge(challengeId, confirmCode, cardId, amount, actor);
            respondJson(ex, 200, fleet.credit(
                    verified.cardId(), verified.amount(), optString(body, "pin"),
                    verified.code(), verified.paymentMethod(), verified.note(),
                    actor.username(), actor.fullName()
            ));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void debit(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        AuthService.SessionInfo actor = requireStaffOrAdmin(ex);
        if (actor == null) return;
        try {
            JsonObject body = readJson(ex);
            int amount = reqInt(body, "amount");
            Integer eligible = optInt(body, "eligibleAmount");
            CardFleetService.CardState next = fleet.debit(
                    optString(body, "cardId"), amount, eligible, optString(body, "pin"),
                    optString(body, "note"), actorId(actor), actorName(actor)
            );
            String bookingId = optString(body, "bookingId");
            if (bookingId != null && !bookingId.isBlank()) {
                try {
                    customerPortal.completeBooking(bookingId);
                } catch (Exception ignored) {
                }
            }
            respondJson(ex, 200, next);
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void redeem(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        AuthService.SessionInfo actor = requireStaffOrAdmin(ex);
        if (actor == null) return;
        try {
            JsonObject body = readJson(ex);
            Integer serviceId = optInt(body, "serviceId");
            respondJson(ex, 200, fleet.redeem(
                    optString(body, "cardId"), serviceId == null ? 1 : serviceId,
                    optString(body, "pin"), actorId(actor), actorName(actor)
            ));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void verifyPin(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        AuthService.SessionInfo actor = requireStaffOrAdmin(ex);
        if (actor == null) return;
        try {
            JsonObject body = readJson(ex);
            respondJson(ex, 200, fleet.verifyPinDemo(
                    optString(body, "cardId"), optString(body, "pin"), actorId(actor), actorName(actor)
            ));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void changePin(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        AuthService.SessionInfo actor = requireStaffOrAdmin(ex);
        if (actor == null) return;
        try {
            JsonObject body = readJson(ex);
            respondJson(ex, 200, fleet.changePin(
                    optString(body, "cardId"), optString(body, "currentPin"), optString(body, "newPin"),
                    actorId(actor), actorName(actor)
            ));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void idempotencyDemo(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            Integer amount = optInt(body, "amount");
            AuthService.SessionInfo actor = resolveSession(ex);
            respondJson(ex, 200, fleet.idempotencyDemo(
                    optString(body, "cardId"), amount == null ? 10_000 : amount, actorId(actor), actorName(actor)
            ));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void getPhoto(HttpExchange ex) throws IOException {
        if (!method(ex, "GET")) return;
        try {
            CardFleetService.PhotoPayload photo = fleet.readPhoto(queryParam(ex, "cardId"));
            if (photo == null) {
                respondJson(ex, 404, Map.of("error", "Chưa có ảnh hồ sơ"));
                return;
            }
            addCorsHeaders(ex);
            ex.getResponseHeaders().set("Content-Type", photo.contentType());
            ex.getResponseHeaders().set("Cache-Control", "no-store");
            ex.sendResponseHeaders(200, photo.bytes().length);
            try (var out = ex.getResponseBody()) {
                out.write(photo.bytes());
            }
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    /* ==================== ADMIN PORTAL ==================== */
    private void adminOverview(HttpExchange ex) throws IOException {
        if (!method(ex, "GET")) return;
        if (!requireAdmin(ex)) return;
        try {
            CardFleetService.OverviewPayload ov = fleet.overview(queryParam(ex, "cardId"));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("connected", ov.connected());
            out.put("source", ov.source());
            out.put("postgresConnected", ov.postgresConnected());
            out.put("card", ov.card());
            out.put("cards", ov.cards());
            out.put("services", ov.services());
            out.put("posMenu", ov.posMenu());
            out.put("stats", ov.stats());
            out.put("transactions", ov.transactions());
            out.put("bookings", customerPortal.allBookings());
            out.put("sepayOrders", customerPortal.allSepayOrders());
            out.put("branches", CardFleetService.BRANCHES);
            out.put("ports", portManager.listPorts());
            respondJson(ex, 200, out);
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void issueCard(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            AuthService.SessionInfo actor = resolveSession(ex);
            String name = optString(body, "name");
            String branchCode = optString(body, "branchCode");
            int tier = optInt(body, "tier") == null ? 0 : optInt(body, "tier");
            int limit = optInt(body, "limit") == null ? 1_000_000 : optInt(body, "limit");
            String pin = optString(body, "pin");
            respondJson(ex, 200, fleet.issueCard(name, branchCode, tier, limit, pin, actorId(actor), actorName(actor)));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void reissueCard(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            AuthService.SessionInfo actor = resolveSession(ex);
            CardFleetService.ReissueResult result = fleet.reissueCardWithDiff(
                    optString(body, "cardId"), optString(body, "branchCode"), actorId(actor), actorName(actor)
            );
            customerPortal.rebindCardForCustomer(result.newCard().customerNum(), result.newCard().cardId());
            respondJson(ex, 200, result);
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void updateProfile(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            AuthService.SessionInfo actor = resolveSession(ex);
            respondJson(ex, 200, fleet.updateProfileWithDiff(
                    optString(body, "cardId"), optString(body, "name"), reqInt(body, "tier"),
                    actorId(actor), actorName(actor)
            ));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void uploadPhoto(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            AuthService.SessionInfo actor = resolveSession(ex);
            respondJson(ex, 200, fleet.uploadPhoto(
                    optString(body, "cardId"), optString(body, "dataUrl"), actorId(actor), actorName(actor)
            ));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void lockPin(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            AuthService.SessionInfo actor = resolveSession(ex);
            respondJson(ex, 200, fleet.lockPinDemo(optString(body, "cardId"), actorId(actor), actorName(actor)));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void unblockPin(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            AuthService.SessionInfo actor = resolveSession(ex);
            respondJson(ex, 200, fleet.unblockPinDemo(optString(body, "cardId"), actorId(actor), actorName(actor)));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void probePostgres(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        boolean ok = postgres.probe();
        if (ok) {
            fleet.syncAllToPostgres();
            customerPortal.syncAllToPostgres();
        }
        respondJson(ex, 200, Map.of("connected", ok, "status", postgres.statusMessage()));
    }

    /* ==================== SECURITY LAB (ADMIN ONLY) ==================== */
    private void labReplay(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            AuthService.SessionInfo actor = resolveSession(ex);
            respondJson(ex, 200, fleet.simulateReplayAttack(optString(body, "cardId"), actorId(actor), actorName(actor)));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void labTamper(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            AuthService.SessionInfo actor = resolveSession(ex);
            respondJson(ex, 200, fleet.simulateTamperAttack(optString(body, "cardId"), actorId(actor), actorName(actor)));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void labNetworkDrop(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            Integer amount = optInt(body, "amount");
            AuthService.SessionInfo actor = resolveSession(ex);
            respondJson(ex, 200, fleet.simulateNetworkDrop(
                    optString(body, "cardId"), amount == null ? 10_000 : amount, actorId(actor), actorName(actor)
            ));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void labRetry(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            AuthService.SessionInfo actor = resolveSession(ex);
            respondJson(ex, 200, fleet.retryPending(
                    optString(body, "cardId"), optString(body, "pin"), actorId(actor), actorName(actor)
            ));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void labReconcile(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            AuthService.SessionInfo actor = resolveSession(ex);
            respondJson(ex, 200, fleet.reconcilePending(optString(body, "cardId"), actorId(actor), actorName(actor)));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void labCryptoInspect(HttpExchange ex) throws IOException {
        if (!method(ex, "GET")) return;
        if (!requireAdmin(ex)) return;
        try {
            respondJson(ex, 200, fleet.inspectCrypto(queryParam(ex, "cardId")));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void labPorts(HttpExchange ex) throws IOException {
        if ("GET".equals(ex.getRequestMethod())) {
            addCorsHeaders(ex);
            if (!requireAdmin(ex)) return;
            respondJson(ex, 200, Map.of("ports", portManager.listPorts()));
            return;
        }
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            int port = reqInt(body, "port");
            String label = optString(body, "label");
            String cardId = optString(body, "cardId");
            if (cardId == null || cardId.isBlank()) cardId = fleet.activeCardId();
            respondJson(ex, 200, portManager.addPort(port, label, cardId));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void labPortRemove(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            portManager.removePort(reqInt(body, "port"));
            respondJson(ex, 200, Map.of("ok", true));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void labPortAuth(HttpExchange ex) throws IOException {
        if (!method(ex, "POST")) return;
        if (!requireAdmin(ex)) return;
        try {
            JsonObject body = readJson(ex);
            int port = reqInt(body, "port");
            String cardId = optString(body, "cardId");
            int role = optInt(body, "role") == null ? 1 : optInt(body, "role");
            respondJson(ex, 200, portManager.authenticateOverPort(port, cardId, role));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    private void overview(HttpExchange ex) throws IOException {
        if (!method(ex, "GET")) return;
        if (!requireAdmin(ex)) return;
        try {
            respondJson(ex, 200, fleet.overview(queryParam(ex, "cardId")));
        } catch (Exception e) {
            error(ex, 400, e);
        }
    }

    /* ==================== RBAC HELPERS ==================== */
    private AuthService.SessionInfo resolveSession(HttpExchange ex) {
        return auth.resolve(ex.getRequestHeaders().getFirst("X-Session-Token"));
    }

    private AuthService.SessionInfo requireCustomer(HttpExchange ex) throws IOException {
        AuthService.SessionInfo session = resolveSession(ex);
        if (session == null) {
            respondJson(ex, 401, Map.of("error", "Vui lòng đăng nhập tài khoản khách hàng"));
            return null;
        }
        if (!session.isCustomer()) {
            respondJson(ex, 403, Map.of("error", "API này chỉ dành cho ứng dụng Khách hàng"));
            return null;
        }
        return session;
    }

    private AuthService.SessionInfo requireStaffOrAdmin(HttpExchange ex) throws IOException {
        AuthService.SessionInfo session = resolveSession(ex);
        if (session == null) {
            respondJson(ex, 401, Map.of("error", "Vui lòng đăng nhập tài khoản Nhân viên hoặc Quản trị viên"));
            return null;
        }
        if (!session.isStaffOrAdmin()) {
            respondJson(ex, 403, Map.of("error", "Không có quyền truy cập nghiệp vụ quầy (403 Forbidden)"));
            return null;
        }
        return session;
    }

    private boolean requireAdmin(HttpExchange ex) throws IOException {
        String token = ex.getRequestHeaders().getFirst("X-Session-Token");
        if (token == null || token.isBlank()) {
            respondJson(ex, 401, Map.of("error", "Cần đăng nhập tài khoản Quản trị viên (ADMIN)"));
            return false;
        }
        AuthService.SessionInfo session = auth.resolve(token);
        if (session == null) {
            respondJson(ex, 401, Map.of("error", "Phiên đăng nhập không hợp lệ hoặc đã hết hạn"));
            return false;
        }
        if (!session.isAdmin()) {
            respondJson(ex, 403, Map.of("error", "Không đủ quyền (403 Forbidden): Chỉ tài khoản ADMIN mới được phép thực hiện thao tác này"));
            return false;
        }
        return true;
    }

    private static String actorId(AuthService.SessionInfo s) {
        return s == null ? "system" : s.username();
    }

    private static String actorName(AuthService.SessionInfo s) {
        return s == null ? "Hệ thống" : s.fullName();
    }

    private static JsonObject readJson(HttpExchange ex) throws IOException {
        String raw = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8).trim();
        if (raw.isEmpty()) return new JsonObject();
        try {
            return JsonParser.parseString(raw).getAsJsonObject();
        } catch (JsonSyntaxException | IllegalStateException e) {
            throw new IllegalArgumentException("Payload JSON không hợp lệ");
        }
    }

    private static String optString(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) return null;
        return obj.get(key).getAsString();
    }

    private static Integer optInt(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) return null;
        try {
            double d = obj.get(key).getAsDouble();
            if (d != Math.floor(d) || d < Integer.MIN_VALUE || d > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Trường " + key + " phải là số nguyên hợp lệ");
            }
            return (int) d;
        } catch (NumberFormatException | UnsupportedOperationException e) {
            throw new IllegalArgumentException("Trường " + key + " phải là số nguyên hợp lệ");
        }
    }

    private static int reqInt(JsonObject obj, String key) {
        Integer value = optInt(obj, key);
        if (value == null) throw new IllegalArgumentException("Thiếu trường số nguyên: " + key);
        return value;
    }

    private static String queryParam(HttpExchange ex, String key) {
        String query = ex.getRequestURI().getRawQuery();
        if (query == null || query.isBlank()) return null;
        for (String pair : query.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0 && pair.substring(0, idx).equals(key)) {
                return URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private boolean method(HttpExchange ex, String expected) throws IOException {
        addCorsHeaders(ex);
        if ("OPTIONS".equals(ex.getRequestMethod())) {
            ex.sendResponseHeaders(204, -1);
            ex.close();
            return false;
        }
        if (expected.equals(ex.getRequestMethod())) return true;
        respondJson(ex, 405, Map.of("error", "Method not allowed"));
        return false;
    }

    private void addCorsHeaders(HttpExchange ex) {
        String origin = ex.getRequestHeaders().getFirst("Origin");
        String allowed = (origin != null && LOCAL_ORIGIN.matcher(origin).matches())
                ? origin
                : "http://localhost:5173";
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", allowed);
        ex.getResponseHeaders().set("Vary", "Origin");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, X-Session-Token, Authorization");
    }

    private void error(HttpExchange ex, int status, Exception e) throws IOException {
        respondJson(ex, status, Map.of("error", e.getMessage() == null ? "Lỗi không xác định" : e.getMessage()));
    }

    private void respondJson(HttpExchange ex, int status, Object payload) throws IOException {
        addCorsHeaders(ex);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        byte[] bytes = GSON.toJson(payload).getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(status, bytes.length);
        try (var output = ex.getResponseBody()) {
            output.write(bytes);
        }
    }
}
