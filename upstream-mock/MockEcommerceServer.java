import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.Executors;

public class MockEcommerceServer {
    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8081"));
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());

        server.createContext("/health", ex -> respond(ex, 200, "{\"status\":\"UP\",\"service\":\"upstream-ecommerce\"}"));
        server.createContext("/api/products", ex -> respond(ex, 200,
            "{\"service\":\"catalog\",\"items\":[{\"id\":\"SKU-101\",\"name\":\"Mechanical Keyboard\",\"price\":79.99},{\"id\":\"SKU-102\",\"name\":\"USB-C Hub\",\"price\":34.50}],\"timestamp\":\"" + Instant.now() + "\"}"));
        server.createContext("/api/orders", ex -> respond(ex, 200,
            "{\"service\":\"orders\",\"orderId\":\"ORD-2026-8841\",\"status\":\"CONFIRMED\",\"timestamp\":\"" + Instant.now() + "\"}"));
        server.createContext("/api/payments", ex -> respond(ex, 200,
            "{\"service\":\"payments\",\"transactionId\":\"TXN-99301\",\"state\":\"AUTHORIZED\",\"timestamp\":\"" + Instant.now() + "\"}"));
        server.createContext("/api/auth", ex -> respond(ex, 200,
            "{\"service\":\"auth\",\"authenticated\":true,\"timestamp\":\"" + Instant.now() + "\"}"));

        server.start();
        System.out.println("Mock E-Commerce Upstream listening on port " + port);
    }

    private static void respond(HttpExchange ex, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
