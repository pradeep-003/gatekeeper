package in.pradeep.gatekeeper.analytics;

import in.pradeep.gatekeeper.analytics.event.GatewayRequestConsumer;
import in.pradeep.gatekeeper.analytics.event.GatewayRequestConsumer.RequestEvent;
import in.pradeep.gatekeeper.analytics.service.RequestEventStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "GATEKEEPER_JWT_SECRET=only-for-tests-a-signing-key-longer-than-32-bytes")
class AnalyticsIntegrationTests {
    @Autowired RequestEventStore store;
    @Autowired GatewayRequestConsumer consumer;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @LocalServerPort int port;

    private String token(long organization, String role) {
        var secret = new SecretKeySpec("only-for-tests-a-signing-key-longer-than-32-bytes".getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        var encoder = NimbusJwtEncoder.withSecretKey(secret).algorithm(MacAlgorithm.HS256).build();
        var claims = JwtClaimsSet.builder().issuer("gatekeeper-api-management").subject("test-user")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).claim("role", role).claim("organizationId", organization).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET();
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void eventsAreIdempotentScopedAndAggregated() throws Exception {
        String id = UUID.randomUUID().toString(); Instant now = Instant.now().minusSeconds(2);
        RequestEvent first = new RequestEvent(id, 321L, "orders", "GET", 200, 10, now);
        store.insert(first); store.insert(first);
        store.insert(new RequestEvent(UUID.randomUUID().toString(), 321L, "orders", "POST", 429, 30, now));
        store.insert(new RequestEvent(UUID.randomUUID().toString(), 654L, "other", "GET", 500, 999, now));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM analytics_request_events WHERE organization_id=321", Integer.class));
        var response = get("/api/analytics/overview", token(321L, "TENANT_ADMIN"));
        assertEquals(200, response.statusCode());
        var body = mapper.readTree(response.body());
        assertEquals(2, body.get("totalRequests").asInt());
        assertEquals(1, body.get("successfulRequests").asInt());
        assertEquals(1, body.get("failedRequests").asInt());
        assertEquals(1, body.get("rateLimitedRequests").asInt());
        assertEquals(20, body.get("averageLatencyMs").asInt());
        assertEquals(30, body.get("p95LatencyMs").asInt());
        assertEquals(2, mapper.readTree(get("/api/analytics/recent?routeId=orders", token(321L, "TENANT_ADMIN")).body()).size());
        assertEquals(0, mapper.readTree(get("/api/analytics/overview?routeId=other", token(321L, "TENANT_ADMIN")).body()).get("totalRequests").asInt());
        assertEquals(401, get("/api/analytics/overview", null).statusCode());
        assertEquals(403, get("/api/analytics/overview", token(321L, "PLATFORM_ADMIN")).statusCode());
        assertEquals(400, get("/api/analytics/overview?from=invalid", token(321L, "TENANT_ADMIN")).statusCode());
        consumer.receive("not-json");
    }
}
