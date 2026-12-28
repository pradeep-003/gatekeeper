package in.pradeep.gatekeeper.analytics.service;

import in.pradeep.gatekeeper.analytics.event.GatewayRequestConsumer.RequestEvent;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.sql.Timestamp;

@Service
public class RequestEventStore {
    private final JdbcTemplate jdbc;
    public RequestEventStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void insert(RequestEvent event) {
        try {
            jdbc.update("INSERT INTO analytics_request_events (request_id, organization_id, route_id, http_method, response_status, duration_ms, occurred_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                    event.requestId(), event.organizationId(), event.routeId(), event.method(), event.status(), event.durationMs(), Timestamp.from(event.timestamp()));
        } catch (DuplicateKeyException duplicate) {
            // Kafka is at-least-once: request_id uniquely identifies an event.
        }
    }
}
