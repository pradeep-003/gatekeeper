import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;

/** Small upstream for local or explicitly isolated container demonstrations. */
public class DemoUpstream {
    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("GATEKEEPER_DEMO_PORT", "8090"));
        String bindAddress = System.getenv().getOrDefault("GATEKEEPER_DEMO_BIND_ADDRESS", "127.0.0.1");
        HttpServer server = HttpServer.create(new InetSocketAddress(bindAddress, port), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/health", exchange -> reply(exchange, 200, "{\"appStatus\":\"UP\"}"));
        server.createContext("/items", exchange -> {
            if ("GET".equals(exchange.getRequestMethod())) {
                boolean transformed = "yes".equals(exchange.getRequestHeaders().getFirst("X-Gateway-Demo"));
                reply(exchange, 200, "{\"items\":[{\"id\":1,\"name\":\"GateFlow demo\"}],\"requestHeaderApplied\":" + transformed + "}");
            } else if ("POST".equals(exchange.getRequestMethod())) {
                int count = exchange.getRequestBody().readNBytes(1048577).length;
                if (count > 1048576) reply(exchange, 413, "{\"error\":\"payload too large\"}");
                else reply(exchange, 201, "{\"created\":true,\"receivedBytes\":" + count + "}");
            } else reply(exchange, 405, "{\"error\":\"method not allowed\"}");
        });
        server.createContext("/delay", exchange -> {
            if (!"GET".equals(exchange.getRequestMethod())) { reply(exchange, 405, "{\"error\":\"method not allowed\"}"); return; }
            int delay = 2000;
            String query = exchange.getRequestURI().getRawQuery();
            if (query != null && query.matches("ms=[0-9]{1,5}")) delay = Math.min(10000, Integer.parseInt(query.substring(3)));
            try { Thread.sleep(delay); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            reply(exchange, 200, "{\"delayedMs\":" + delay + "}");
        });
        server.createContext("/error", exchange -> reply(exchange, 503, "{\"error\":\"simulated upstream failure\"}"));
        server.start();
        System.out.println("Demo upstream listening on " + bindAddress + ":" + port);
    }

    private static void reply(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var out = exchange.getResponseBody()) { out.write(bytes); }
    }
}
