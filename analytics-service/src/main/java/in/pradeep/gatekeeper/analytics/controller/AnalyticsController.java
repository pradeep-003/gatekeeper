package in.pradeep.gatekeeper.analytics.controller;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {
    private final JdbcTemplate jdbc;
    public AnalyticsController(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public record Bucket(String label, long count) { }
    public record Recent(String requestId, String routeId, String method, int status, long durationMs, Instant timestamp) { }
    public record Overview(long totalRequests, long successfulRequests, long failedRequests, long rateLimitedRequests,
                           double averageLatencyMs, long p95LatencyMs, List<Bucket> statusDistribution,
                           List<Bucket> perRoute, List<Bucket> traffic) { }
    private record Filter(String clause, Object[] args) { }

    @GetMapping("/overview")
    public Overview overview(JwtAuthenticationToken auth, @RequestParam(required=false) String from,
                             @RequestParam(required=false) String to, @RequestParam(required=false) String routeId) {
        Filter filter = filter(auth, from, to, routeId);
        String where = filter.clause(); Object[] args = filter.args();
        var totals = jdbc.queryForObject("SELECT COUNT(*), COALESCE(SUM(CASE WHEN response_status < 400 THEN 1 ELSE 0 END),0), COALESCE(SUM(CASE WHEN response_status >= 400 THEN 1 ELSE 0 END),0), COALESCE(SUM(CASE WHEN response_status = 429 THEN 1 ELSE 0 END),0), COALESCE(AVG(duration_ms),0) FROM analytics_request_events " + where,
                (rs, n) -> new double[]{rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getDouble(5)}, args);
        long count = (long) totals[0]; long p95 = 0;
        if (count > 0) {
            long offset = Math.max(0, (long) Math.ceil(count * .95) - 1);
            List<Object> p95Args = new ArrayList<>(List.of(args)); p95Args.add(offset);
            Long value = jdbc.queryForObject("SELECT duration_ms FROM analytics_request_events " + where + " ORDER BY duration_ms LIMIT 1 OFFSET ?", Long.class, p95Args.toArray());
            p95 = value == null ? 0 : value;
        }
        var statuses = jdbc.query("SELECT response_status, COUNT(*) FROM analytics_request_events " + where + " GROUP BY response_status ORDER BY response_status", (rs,n) -> new Bucket(rs.getString(1), rs.getLong(2)), args);
        var routes = jdbc.query("SELECT route_id, COUNT(*) FROM analytics_request_events " + where + " GROUP BY route_id ORDER BY COUNT(*) DESC, route_id", (rs,n) -> new Bucket(rs.getString(1), rs.getLong(2)), args);
        var traffic = jdbc.query("SELECT CAST(occurred_at AS DATE), COUNT(*) FROM analytics_request_events " + where + " GROUP BY CAST(occurred_at AS DATE) ORDER BY CAST(occurred_at AS DATE)", (rs,n) -> new Bucket(rs.getObject(1, LocalDate.class).toString(), rs.getLong(2)), args);
        return new Overview(count, (long) totals[1], (long) totals[2], (long) totals[3], totals[4], p95, statuses, routes, traffic);
    }

    @GetMapping("/recent")
    public List<Recent> recent(JwtAuthenticationToken auth, @RequestParam(required=false) String from,
                               @RequestParam(required=false) String to, @RequestParam(required=false) String routeId) {
        Filter filter = filter(auth, from, to, routeId);
        return jdbc.query("SELECT request_id, route_id, http_method, response_status, duration_ms, occurred_at FROM analytics_request_events " + filter.clause() + " ORDER BY occurred_at DESC LIMIT 100",
                (rs,n) -> new Recent(rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4), rs.getLong(5), rs.getTimestamp(6).toInstant()), filter.args());
    }

    private Filter filter(JwtAuthenticationToken auth, String from, String to, String routeId) {
        Object claim = auth.getToken().getClaim("organizationId");
        if (!(claim instanceof Number) || ((Number) claim).longValue() <= 0) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tenant identity required");
        Instant end; Instant start;
        try { end = to == null ? Instant.now() : Instant.parse(to); start = from == null ? end.minus(Duration.ofDays(7)) : Instant.parse(from); }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use ISO-8601 UTC timestamps"); }
        if (!start.isBefore(end) || Duration.between(start, end).compareTo(Duration.ofDays(90)) > 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Date range must be positive and at most 90 days");
        if (routeId != null && (routeId.isBlank() || routeId.length() > 100)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid route filter");
        List<Object> args = new ArrayList<>(); args.add(((Number) claim).longValue()); args.add(Timestamp.from(start)); args.add(Timestamp.from(end));
        String where = "WHERE organization_id = ? AND occurred_at >= ? AND occurred_at < ?";
        if (routeId != null) { where += " AND route_id = ?"; args.add(routeId); }
        return new Filter(where, args.toArray());
    }
}
