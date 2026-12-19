package salon.terminal;

import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Virtual Smart Card Reader TCP Port Simulator (similar to JCIDE/CREF port bridge).
 * Opens real TCP ServerSockets on 127.0.0.1:<port> so the terminal can connect over TCP
 * and exchange raw APDU frames with a simulated SalonApplet on jCardSim.
 */
final class VirtualPortManager {
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private final CardFleetService fleet;
    private final Map<Integer, PortInstance> ports = new ConcurrentHashMap<>();

    VirtualPortManager(CardFleetService fleet) {
        this.fleet = fleet;
    }

    private static final class PortInstance {
        final int port;
        final String label;
        final ServerSocket serverSocket;
        final String createdAt;
        final AtomicInteger apduCount = new AtomicInteger(0);
        volatile boolean running = true;
        volatile String boundCardId;
        volatile String lastAuthStatus = "Chưa xác thực";

        PortInstance(int port, String label, ServerSocket serverSocket, String boundCardId) {
            this.port = port;
            this.label = label;
            this.serverSocket = serverSocket;
            this.boundCardId = boundCardId;
            this.createdAt = LocalTime.now().format(TIME_FMT);
        }
    }

    synchronized void initDefaultPort(String defaultCardId) {
        if (!ports.isEmpty()) return;
        try {
            addPort(9025, "Đầu đọc ảo Quầy 1", defaultCardId);
        } catch (Exception ignored) {
        }
    }

    synchronized PortInfo addPort(int port, String label, String cardId) throws IOException {
        if (port < 9000 || port > 9999) {
            throw new IllegalArgumentException("Số cổng giả lập phải nằm trong khoảng 9000–9999");
        }
        if (ports.containsKey(port)) {
            throw new IllegalArgumentException("Cổng " + port + " đã được mở trước đó");
        }
        String cleanLabel = (label == null || label.isBlank()) ? ("Đầu đọc ảo Port " + port) : label.trim();
        ServerSocket ss = new ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"));
        PortInstance instance = new PortInstance(port, cleanLabel, ss, cardId);
        ports.put(port, instance);

        Thread acceptThread = new Thread(() -> acceptLoop(instance), "virtual-reader-" + port);
        acceptThread.setDaemon(true);
        acceptThread.start();
        return toInfo(instance);
    }

    synchronized void removePort(int port) {
        PortInstance instance = ports.remove(port);
        if (instance == null) throw new IllegalArgumentException("Không tìm thấy cổng " + port);
        instance.running = false;
        try {
            instance.serverSocket.close();
        } catch (IOException ignored) {
        }
    }

    synchronized List<PortInfo> listPorts() {
        List<PortInfo> list = new ArrayList<>();
        for (PortInstance p : ports.values()) {
            list.add(toInfo(p));
        }
        list.sort((a, b) -> Integer.compare(a.port(), b.port()));
        return list;
    }

    /** Connects as a real TCP client to 127.0.0.1:<port>, runs SELECT + 0x10 CHALLENGE + 0x11 AUTH_TERMINAL. */
    PortAuthResult authenticateOverPort(int port, String cardId, int role) throws Exception {
        PortInstance instance = ports.get(port);
        if (instance == null || !instance.running) {
            throw new IllegalArgumentException("Cổng " + port + " chưa được mở");
        }
        if (cardId != null && !cardId.isBlank()) {
            instance.boundCardId = cardId;
        }
        long start = System.nanoTime();
        List<String> steps = new ArrayList<>();
        try (Socket client = new Socket("127.0.0.1", port)) {
            client.setSoTimeout(4000);
            DataOutputStream out = new DataOutputStream(client.getOutputStream());
            DataInputStream in = new DataInputStream(client.getInputStream());

            SecureCard.Transport tcpTransport = (CommandAPDU cmd) -> {
                byte[] bytes = cmd.getBytes();
                out.writeInt(bytes.length);
                out.write(bytes);
                out.flush();
                int respLen = in.readInt();
                byte[] resp = new byte[respLen];
                in.readFully(resp);
                ResponseAPDU r = new ResponseAPDU(resp);
                steps.add("INS 0x%02X -> SW %04X (TX %dB / RX %dB)".formatted(cmd.getINS(), r.getSW(), bytes.length, resp.length));
                return r;
            };

            CardFleetService.CardState verified = fleet.authenticateViaExternalTransport(instance.boundCardId, role, tcpTransport);
            long ms = Math.max(1L, (System.nanoTime() - start) / 1_000_000L);
            String roleName = role == 2 ? "ADMIN (0x02)" : "TERMINAL (0x01)";
            instance.lastAuthStatus = "Đã xác thực " + roleName + " (" + ms + "ms)";
            return new PortAuthResult(
                    port,
                    instance.label,
                    verified.cardId(),
                    verified.name(),
                    roleName,
                    true,
                    ms,
                    "Xác thực 2 chiều qua TCP Port " + port + " thành công (SELECT -> 0x10 -> 0x11 -> SW 9000).",
                    steps
            );
        } catch (Exception e) {
            instance.lastAuthStatus = "Lỗi: " + e.getMessage();
            throw e;
        }
    }

    private void acceptLoop(PortInstance instance) {
        while (instance.running && !instance.serverSocket.isClosed()) {
            try (Socket socket = instance.serverSocket.accept()) {
                DataInputStream in = new DataInputStream(socket.getInputStream());
                DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                while (instance.running && !socket.isClosed()) {
                    int len;
                    try {
                        len = in.readInt();
                    } catch (IOException eof) {
                        break;
                    }
                    if (len <= 0 || len > 512) break;
                    byte[] cmd = new byte[len];
                    in.readFully(cmd);
                    byte[] resp = fleet.transmitRawOnSimulator(cmd);
                    instance.apduCount.incrementAndGet();
                    out.writeInt(resp.length);
                    out.write(resp);
                    out.flush();
                }
            } catch (IOException ignored) {
                if (!instance.running) break;
            }
        }
    }

    private static PortInfo toInfo(PortInstance p) {
        return new PortInfo(
                p.port,
                p.label,
                p.running && !p.serverSocket.isClosed(),
                p.boundCardId,
                p.apduCount.get(),
                p.lastAuthStatus,
                p.createdAt
        );
    }

    record PortInfo(
            int port,
            String label,
            boolean active,
            String boundCardId,
            int apduCount,
            String lastAuthStatus,
            String createdAt
    ) {}

    record PortAuthResult(
            int port,
            String label,
            String cardId,
            String customerName,
            String role,
            boolean ok,
            long durationMs,
            String message,
            List<String> steps
    ) {}
}
