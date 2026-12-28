package in.pradeep.gatekeeper.gateway.event;

import in.pradeep.gatekeeper.gateway.dto.GatewayRoute;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import java.time.Instant;

@Component
public class GatewayRequestEventPublisher {
    private static final Logger log = LoggerFactory.getLogger(GatewayRequestEventPublisher.class);
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper;
    private final String topic;

    public record RequestEvent(String requestId, Long organizationId, String routeId, String method,
                               int status, long durationMs, Instant timestamp) { }

    public GatewayRequestEventPublisher(KafkaTemplate<String, String> kafka, ObjectMapper mapper,
                                       @Value("${gateway.analytics.topic}") String topic) {
        this.kafka = kafka; this.mapper = mapper; this.topic = topic;
    }

    public void publish(String requestId, GatewayRoute route, String method, int status, long durationMs) {
        try {
            String json = mapper.writeValueAsString(new RequestEvent(requestId, route.getOrganizationId(), route.getRouteId(), method, status, durationMs, Instant.now()));
            kafka.send(topic, route.getOrganizationId() + ":" + route.getRouteId(), json)
                    .whenComplete((result, error) -> { if (error != null) log.warn("Request event delivery failed, requestId={}", requestId); });
        } catch (Exception e) { log.warn("Request event could not be created, requestId={}", requestId); }
    }
}
