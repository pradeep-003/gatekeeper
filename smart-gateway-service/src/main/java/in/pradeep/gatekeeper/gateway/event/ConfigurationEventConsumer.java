package in.pradeep.gatekeeper.gateway.event;

import in.pradeep.gatekeeper.gateway.service.GatewayConfigurationLoader;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class ConfigurationEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(ConfigurationEventConsumer.class);
    private final GatewayConfigurationLoader configurationLoader;
    private final ObjectMapper objectMapper;

    public ConfigurationEventConsumer(GatewayConfigurationLoader configurationLoader, ObjectMapper objectMapper) {
        this.configurationLoader = configurationLoader;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = "${gateway.kafka.configuration-topic}",
            groupId = "${gateway.kafka.configuration-group}")
    public void configurationChanged(String event) {
        configurationLoader.refresh();
        try {
            JsonNode json = objectMapper.readTree(event);
            String routeId = json.path("routeId").asText("");
            JsonNode version = json.path("configurationVersion");
            if (routeId.matches("[A-Za-z0-9._-]{1,100}") && version.isIntegralNumber() && version.canConvertToLong()) {
                log.info("Gateway configuration updated routeId={} configurationVersion={}", routeId, version.asLong());
            } else {
                log.info("Gateway configuration updated");
            }
        } catch (Exception ignored) {
            log.info("Gateway configuration updated");
        }
    }
}
