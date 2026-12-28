package in.pradeep.gatekeeper.gateway.controller;

import com.sun.net.httpserver.HttpServer;
import in.pradeep.gatekeeper.gateway.dto.GatewayRoute;
import in.pradeep.gatekeeper.gateway.dto.HeaderRule;
import in.pradeep.gatekeeper.gateway.event.GatewayRequestEventPublisher;
import in.pradeep.gatekeeper.gateway.service.GatewayConfigurationLoader;
import in.pradeep.gatekeeper.gateway.service.RouteRateLimiter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GatewayProxyControllerTests {
    private HttpServer upstream;
    private GatewayRoute route;
    private GatewayConfigurationLoader configuration;
    private RouteRateLimiter limiter;
    private GatewayRequestEventPublisher events;
    private GatewayProxyController controller;
    private AtomicReference<String> forwardedAuth;

    @BeforeEach
    void setUp() throws Exception {
        upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        forwardedAuth = new AtomicReference<>();
        upstream.createContext("/items", exchange -> {
            forwardedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] bytes = "ok".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("X-Upstream", "yes");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        upstream.createContext("/slow", exchange -> {
            try { Thread.sleep(500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            try { exchange.sendResponseHeaders(200, -1); exchange.close(); } catch (Exception ignored) { }
        });
        upstream.createContext("/slow-body", exchange -> {
            exchange.sendResponseHeaders(200, 2);
            try { Thread.sleep(500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            try (var out = exchange.getResponseBody()) { out.write(new byte[]{'o', 'k'}); } catch (Exception ignored) { }
        });
        upstream.start();
        route = new GatewayRoute(); route.setId(5L); route.setOrganizationId(11L); route.setRouteId("demo");
        route.setPathPattern("/acme/demo/**"); route.setTargetBaseUrl("http://127.0.0.1:" + upstream.getAddress().getPort());
        route.setTargetPathPrefix("/"); route.setAllowedMethods(Set.of("GET")); route.setResponseTimeoutMs(1000); route.setActive(true);
        configuration = mock(GatewayConfigurationLoader.class); limiter = mock(RouteRateLimiter.class); events = mock(GatewayRequestEventPublisher.class);
        when(configuration.routes()).thenReturn(List.of(route)); when(limiter.allowed(route)).thenReturn(true);
        controller = new GatewayProxyController(configuration, limiter, events, "127.0.0.1:" + upstream.getAddress().getPort());
    }

    @AfterEach void tearDown() { upstream.stop(0); }

    private JwtAuthenticationToken tenant(long id) {
        return new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg", "HS256")
                .claim("organizationId", id).subject("tenant").issuedAt(Instant.now()).build());
    }

    private MockHttpServletResponse invoke(String path, long tenantId) throws Exception {
        var request = new MockHttpServletRequest("GET", path);
        request.setRequestURI(path); request.addHeader("Authorization", "Bearer must-not-forward");
        var response = new MockHttpServletResponse(); controller.proxy(request, response, tenant(tenantId)); return response;
    }

    @Test void forwardsAndAppliesSafeResponseRuleWithoutForwardingBearer() throws Exception {
        var rule = new HeaderRule(); rule.setDirection("RESPONSE"); rule.setAction("ADD"); rule.setHeaderName("X-Gateway-Test"); rule.setHeaderValue("set");
        route.setHeaderRules(List.of(rule));
        var response = invoke("/acme/demo/items", 11);
        assertEquals(200, response.getStatus()); assertEquals("ok", response.getContentAsString());
        assertEquals("set", response.getHeader("X-Gateway-Test")); assertNull(forwardedAuth.get());
        verify(events).publish(anyString(), eq(route), eq("GET"), eq(200), anyLong());
    }
    @Test void rejectsAnotherTenant() throws Exception { assertEquals(404, invoke("/acme/demo/items", 12).getStatus()); }
    @Test void rejectsUnallowlistedUpstream() throws Exception {
        route.setTargetBaseUrl("http://127.0.0.1:12345"); assertEquals(502, invoke("/acme/demo/items", 11).getStatus());
    }
    @Test void rejectsDnsNamesEvenIfListed() throws Exception {
        route.setTargetBaseUrl("http://localhost:" + upstream.getAddress().getPort());
        controller = new GatewayProxyController(configuration, limiter, events, "localhost:" + upstream.getAddress().getPort());
        assertEquals(502, invoke("/acme/demo/items", 11).getStatus());
    }
    @Test void headerPolicyCannotRestoreAuthorization() throws Exception {
        var rule = new HeaderRule(); rule.setDirection("REQUEST"); rule.setAction("ADD"); rule.setHeaderName("Authorization"); rule.setHeaderValue("should-not-pass");
        route.setHeaderRules(List.of(rule)); assertEquals(502, invoke("/acme/demo/items", 11).getStatus());
    }
    @Test void rejectsEncodedTraversal() throws Exception { assertEquals(400, invoke("/acme/demo/%2e%2e/items", 11).getStatus()); }
    @Test void rateLimitReturns429() throws Exception { when(limiter.allowed(route)).thenReturn(false); assertEquals(429, invoke("/acme/demo/items", 11).getStatus()); }
    @Test void timeoutReturns504() throws Exception { route.setResponseTimeoutMs(100); assertEquals(504, invoke("/acme/demo/slow", 11).getStatus()); }
    @Test void slowResponseBodyAlsoTimesOut() throws Exception { route.setResponseTimeoutMs(100); assertEquals(504, invoke("/acme/demo/slow-body", 11).getStatus()); }
}
