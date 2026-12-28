package in.pradeep.gatekeeper.analytics.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.UUID;
import in.pradeep.gatekeeper.analytics.service.RequestEventStore;

/** Consume only the explicit metadata contract; payloads and credentials are never persisted. */
@Component
public class GatewayRequestConsumer {
    private static final Logger log = LoggerFactory.getLogger(GatewayRequestConsumer.class);
    private final ObjectMapper mapper;
    private final RequestEventStore store;
    public record RequestEvent(String requestId, Long organizationId, String routeId, String method,
                               int status, long durationMs, Instant timestamp) { }
    public GatewayRequestConsumer(ObjectMapper mapper, RequestEventStore store) { this.mapper = mapper; this.store = store; }

    @KafkaListener(topics = "${gateway.analytics.topic}", groupId = "${gateway.analytics.group}")
    public void receive(String json) {
        RequestEvent event;
        try {
            event = mapper.readValue(json, RequestEvent.class);
            UUID.fromString(event.requestId());
            if (event.organizationId() == null || event.organizationId() <= 0 || event.routeId() == null || event.routeId().isBlank() || event.routeId().length() > 100
                    || event.method() == null || !event.method().matches("[A-Z]{1,10}") || event.status() < 100 || event.status() > 599
                    || event.durationMs() < 0 || event.timestamp() == null) throw new IllegalArgumentException();
        } catch (Exception exception) { log.warn("Ignored invalid gateway request event"); return; }
        store.insert(event);
        log.info("Gateway event requestId={} organizationId={} routeId={} method={} status={} durationMs={} timestamp={}",
                clean(event.requestId()), event.organizationId(), clean(event.routeId()), clean(event.method()), event.status(), event.durationMs(), event.timestamp());
    }

    private static String clean(String value) { return value.replaceAll("[\\p{Cntrl}]", "_"); }
}
