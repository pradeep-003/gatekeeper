package in.pradeep.gatekeeper.management;

import in.pradeep.gatekeeper.management.dto.requestDto.LoginRequest;
import in.pradeep.gatekeeper.management.entity.ManagementUser;
import in.pradeep.gatekeeper.management.repository.ManagementUserRepository;
import in.pradeep.gatekeeper.management.service.AuthenticationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "gatekeeper.local-bootstrap=true",
        "GATEKEEPER_PLATFORM_PASSWORD=local-admin-test-password-123",
        "GATEKEEPER_GATEWAY_PASSWORD=local-gateway-test-password-456",
        "security.jwt.secret=only-for-tests-a-signing-key-longer-than-32-bytes",
        "security.jwt.expiration-seconds=3600",
        "gateway.kafka.configuration-topic=gateway-configuration-events",
        "spring.kafka.admin.auto-create=false"
})
class LocalSetupIntegrationTests {
    @Autowired AuthenticationService authentication;
    @Autowired ManagementUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JwtDecoder decoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper objectMapper;
    @LocalServerPort int port;

    @Test
    void migrationsBootstrapAndJwtLoginWorkTogether() {
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success = TRUE AND version IS NOT NULL", Integer.class));
        ManagementUser admin = users.findByUsername("platform-admin").orElseThrow();
        assertTrue(encoder.matches("local-admin-test-password-123", admin.getPasswordHash()));
        LoginRequest request = new LoginRequest();
        request.setUsername("platform-admin");
        request.setPassword("local-admin-test-password-123");
        var login = authentication.login(request);
        assertEquals("PLATFORM_ADMIN", login.getRole());
        assertEquals("platform-admin", decoder.decode(login.getToken()).getSubject());
        assertEquals("PLATFORM_ADMIN", decoder.decode(login.getToken()).getClaimAsString("role"));
        assertThrows(RuntimeException.class, () -> {
            request.setPassword("wrong-password");
            authentication.login(request);
        });
    }

    @Test
    void healthLoginAndRoleProtectedEndpointAreReachableOverHttp() throws Exception {
        var client = HttpClient.newHttpClient();
        var base = "http://127.0.0.1:" + port;
        var health = client.send(HttpRequest.newBuilder(URI.create(base + "/health")).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, health.statusCode());
        assertEquals("UP", objectMapper.readTree(health.body()).get("dbStatus").asText());
        var loginRequest = HttpRequest.newBuilder(URI.create(base + "/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"platform-admin\",\"password\":\"local-admin-test-password-123\"}"))
                .build();
        var login = client.send(loginRequest, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, login.statusCode());
        String token = objectMapper.readTree(login.body()).get("token").asText();
        var protectedUrl = URI.create(base + "/api/platform/organizations");
        assertEquals(401, client.send(HttpRequest.newBuilder(protectedUrl).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200, client.send(HttpRequest.newBuilder(protectedUrl).header("Authorization", "Bearer " + token).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
    }
}
