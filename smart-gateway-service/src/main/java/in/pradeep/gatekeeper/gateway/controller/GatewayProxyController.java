package in.pradeep.gatekeeper.gateway.controller;

import in.pradeep.gatekeeper.gateway.dto.GatewayRoute;
import in.pradeep.gatekeeper.gateway.dto.HeaderRule;
import in.pradeep.gatekeeper.gateway.event.GatewayRequestEventPublisher;
import in.pradeep.gatekeeper.gateway.service.GatewayConfigurationLoader;
import in.pradeep.gatekeeper.gateway.service.RouteRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@RestController
public class GatewayProxyController {
    private static final Logger log = LoggerFactory.getLogger(GatewayProxyController.class);
    private static final int MAX_BODY = 1024 * 1024;
    private static final Set<String> BLOCKED = Set.of("authorization", "proxy-authorization", "cookie", "set-cookie", "host", "connection", "content-length", "transfer-encoding", "keep-alive", "proxy-authenticate", "te", "trailer", "upgrade", "expect", "x-request-id", "forwarded");
    private final GatewayConfigurationLoader configuration;
    private final RouteRateLimiter limiter;
    private final GatewayRequestEventPublisher events;
    private final Set<String> allowed;
    private final AntPathMatcher matcher = new AntPathMatcher();
    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
            .proxy(ProxySelector.of(null)).connectTimeout(Duration.ofSeconds(5)).build();

    public GatewayProxyController(GatewayConfigurationLoader configuration, RouteRateLimiter limiter,
                                  GatewayRequestEventPublisher events,
                                  @Value("${gateway.upstream-allowlist:}") String allowlist) {
        this.configuration = configuration; this.limiter = limiter; this.events = events;
        this.allowed = new HashSet<>();
        for (String entry : allowlist.split(",")) if (!entry.isBlank()) allowed.add(entry.trim());
    }

    @RequestMapping("/**")
    public void proxy(HttpServletRequest request, HttpServletResponse response, JwtAuthenticationToken auth) throws IOException {
        String requestId = UUID.randomUUID().toString();
        response.setHeader("X-Request-Id", requestId);
        long start = System.nanoTime();
        GatewayRoute route = null;
        int status = 500;
        try {
            Object claim = auth.getToken().getClaim("organizationId");
            if (!(claim instanceof Number)) { status = 403; error(response, status, "Tenant identity required"); return; }
            long tenantId = ((Number) claim).longValue();
            String path = request.getRequestURI();
            if (!safePath(path)) { status = 400; error(response, status, "Invalid request path"); return; }
            List<GatewayRoute> matching = configuration.routes().stream()
                    .filter(r -> r.isActive() && Objects.equals(r.getOrganizationId(), tenantId)
                            && r.getPathPattern() != null && matcher.match(r.getPathPattern(), path))
                    .sorted((a, b) -> matcher.getPatternComparator(path).compare(a.getPathPattern(), b.getPathPattern()))
                    .toList();
            if (matching.isEmpty()) { status = 404; error(response, status, "Route not found"); return; }
            route = matching.get(0);
            if (matching.size() > 1 && matcher.getPatternComparator(path).compare(route.getPathPattern(), matching.get(1).getPathPattern()) == 0) {
                status = 409; error(response, status, "Ambiguous route configuration"); return;
            }
            if (!route.getAllowedMethods().contains(request.getMethod())) { status = 405; error(response, status, "Method not allowed"); return; }
            URI target = targetUri(route, path, request.getQueryString());
            if (!limiter.allowed(route)) { status = 429; response.setHeader("Retry-After", "60"); error(response, status, "Rate limit exceeded"); return; }
            byte[] body = request.getInputStream().readNBytes(MAX_BODY + 1);
            if (body.length > MAX_BODY) { status = 413; error(response, status, "Request body too large"); return; }
            if (route.getResponseTimeoutMs() == null || route.getResponseTimeoutMs() < 1) throw new IllegalArgumentException("Invalid timeout");
            HttpRequest.Builder upstream = HttpRequest.newBuilder(target).timeout(Duration.ofMillis(route.getResponseTimeoutMs()));
            Set<String> excluded = connectionTokens(Collections.list(request.getHeaders("Connection")));
            Map<String, List<String>> headers = new LinkedHashMap<>();
            for (String name : Collections.list(request.getHeaderNames())) {
                if (permittedHeader(name) && !excluded.contains(name.toLowerCase(Locale.ROOT))) headers.put(name.toLowerCase(Locale.ROOT), new ArrayList<>(Collections.list(request.getHeaders(name))));
            }
            applyRules(headers, route.getHeaderRules(), "REQUEST");
            headers.forEach((name, values) -> values.forEach(value -> upstream.header(name, value)));
            upstream.header("X-Request-Id", requestId);
            upstream.method(request.getMethod(), body.length == 0 ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
            HttpResponse<byte[]> result = sendWithTimeout(upstream.build(), route.getResponseTimeoutMs());
            status = result.statusCode();
            Map<String, List<String>> returned = new LinkedHashMap<>();
            Set<String> responseExcluded = connectionTokens(result.headers().allValues("connection"));
            result.headers().map().forEach((name, values) -> {
                if (permittedHeader(name) && !responseExcluded.contains(name.toLowerCase(Locale.ROOT))) returned.put(name.toLowerCase(Locale.ROOT), new ArrayList<>(values));
            });
            applyRules(returned, route.getHeaderRules(), "RESPONSE");
            response.setStatus(status);
            returned.forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
            response.getOutputStream().write(result.body());
        } catch (HttpTimeoutException e) { status = 504; error(response, status, "Upstream timeout");
        } catch (IllegalArgumentException e) { status = 502; error(response, status, "Invalid or disallowed upstream configuration");
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); status = 503; error(response, status, "Request interrupted");
        } catch (IOException e) { status = 502; error(response, status, "Upstream unavailable or response too large");
        } catch (Exception e) { status = 503; error(response, status, "Gateway dependency unavailable");
        } finally {
            long duration = (System.nanoTime() - start) / 1_000_000;
            log.info("Gateway requestId={} organizationId={} routeId={} method={} status={} durationMs={}", requestId,
                    route == null ? null : route.getOrganizationId(), route == null ? null : safeLog(route.getRouteId()), safeLog(request.getMethod()), status, duration);
            if (route != null) events.publish(requestId, route, request.getMethod(), status, duration);
        }
    }

    private HttpResponse<byte[]> sendWithTimeout(HttpRequest request, int timeoutMs) throws IOException, InterruptedException {
        CompletableFuture<HttpResponse<byte[]>> future = client.sendAsync(request, info -> new LimitedBodySubscriber(MAX_BODY));
        try { return future.get(timeoutMs, TimeUnit.MILLISECONDS); }
        catch (TimeoutException e) { future.cancel(true); throw new HttpTimeoutException("Upstream response timed out"); }
        catch (ExecutionException e) {
            if (e.getCause() instanceof IOException io) throw io;
            throw new IOException("Upstream request failed", e.getCause());
        }
        catch (InterruptedException e) { future.cancel(true); throw e; }
    }

    private static String safeLog(String value) {
        return value == null ? "" : value.replaceAll("[\\p{Cntrl}]", "_");
    }

    private URI targetUri(GatewayRoute route, String path, String query) throws Exception {
        URI base = URI.create(route.getTargetBaseUrl());
        String host = base.getHost();
        if (host == null || !host.matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}") || !InetAddress.getByName(host).getHostAddress().equals(host)
                || base.getPort() < 1 || !allowed.contains(host + ":" + base.getPort())
                || !("http".equalsIgnoreCase(base.getScheme()) || "https".equalsIgnoreCase(base.getScheme()))
                || base.getUserInfo() != null || base.getRawQuery() != null || base.getRawFragment() != null) throw new IllegalArgumentException("Disallowed target");
        String prefix = route.getTargetPathPrefix();
        String basePath = base.getRawPath();
        if (!safePath(prefix) || (!basePath.isEmpty() && !safePath(basePath))) throw new IllegalArgumentException("Invalid target path");
        String rest = matcher.extractPathWithinPattern(route.getPathPattern(), path);
        String combined = (basePath + "/" + prefix + "/" + rest).replaceAll("/{2,}", "/");
        if (!safePath(combined)) throw new IllegalArgumentException("Invalid combined path");
        return URI.create(base.getScheme() + "://" + host + ":" + base.getPort() + combined + (query == null ? "" : "?" + query));
    }

    private static boolean safePath(String path) {
        if (path == null || !path.startsWith("/") || path.indexOf('%') >= 0 || path.indexOf('\\') >= 0 || path.indexOf('?') >= 0 || path.indexOf('#') >= 0) return false;
        for (String segment : path.split("/", -1)) if (segment.equals(".") || segment.equals("..")) return false;
        return path.chars().noneMatch(c -> c < 32 || c == 127);
    }

    private static boolean permittedHeader(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.matches("[a-z0-9!#$%&'*+.^_`|~-]+") && !BLOCKED.contains(n) && !n.startsWith("x-forwarded-");
    }

    private static Set<String> connectionTokens(List<String> values) {
        Set<String> result = new HashSet<>();
        for (String value : values) for (String token : value.split(",")) result.add(token.trim().toLowerCase(Locale.ROOT));
        return result;
    }

    private static void applyRules(Map<String, List<String>> headers, List<HeaderRule> rules, String direction) {
        if (rules == null) return;
        for (HeaderRule rule : rules) {
            if (!direction.equals(rule.getDirection())) continue;
            if (rule.getHeaderName() == null || !permittedHeader(rule.getHeaderName())) throw new IllegalArgumentException("Unsafe header rule");
            String name = rule.getHeaderName().toLowerCase(Locale.ROOT);
            if ("REMOVE".equals(rule.getAction())) headers.remove(name);
            else if ("ADD".equals(rule.getAction()) && rule.getHeaderValue() != null && !rule.getHeaderValue().contains("\r") && !rule.getHeaderValue().contains("\n")) headers.computeIfAbsent(name, k -> new ArrayList<>()).add(rule.getHeaderValue());
            else throw new IllegalArgumentException("Invalid header rule");
        }
    }

    private static void error(HttpServletResponse response, int status, String message) throws IOException {
        if (response.isCommitted()) return;
        response.resetBuffer(); response.setStatus(status); response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }

    private static class LimitedBodySubscriber implements HttpResponse.BodySubscriber<byte[]> {
        private final int limit;
        private final ByteArrayOutputStream body = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private Flow.Subscription subscription;
        LimitedBodySubscriber(int limit) { this.limit = limit; }
        public CompletionStage<byte[]> getBody() { return result; }
        public void onSubscribe(Flow.Subscription subscription) { this.subscription = subscription; subscription.request(1); }
        public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                if (buffer.remaining() > limit - body.size()) { subscription.cancel(); result.completeExceptionally(new IOException("Upstream response too large")); return; }
                byte[] chunk = new byte[buffer.remaining()]; buffer.get(chunk); body.writeBytes(chunk);
            }
            subscription.request(1);
        }
        public void onError(Throwable error) { result.completeExceptionally(error); }
        public void onComplete() { result.complete(body.toByteArray()); }
    }
}
