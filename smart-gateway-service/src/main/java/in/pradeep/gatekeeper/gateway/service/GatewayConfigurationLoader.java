package in.pradeep.gatekeeper.gateway.service;

import in.pradeep.gatekeeper.gateway.client.ManagementApiClient;
import in.pradeep.gatekeeper.gateway.dto.GatewayRoute;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;
import java.time.Instant;

@Component
public class GatewayConfigurationLoader implements ApplicationRunner {

    private final ManagementApiClient managementApiClient;
    private volatile List<GatewayRoute> routes = List.of();
    private volatile Instant refreshedAt = Instant.EPOCH;

    public GatewayConfigurationLoader(ManagementApiClient managementApiClient) {
        this.managementApiClient = managementApiClient;
    }

    @Override
    public void run(ApplicationArguments arguments) {
       refresh();
    }

    public synchronized void refresh() {
        List<GatewayRoute> fetched = managementApiClient.fetchActiveRoutes();
        if (fetched == null) throw new IllegalStateException("Management returned no route snapshot");
        routes = List.copyOf(fetched);
        refreshedAt = Instant.now();
    }

    /** Refresh periodically even if a Kafka notification is missed; stale data fails closed. */
    public List<GatewayRoute> routes() {
        if (refreshedAt.plusSeconds(15).isBefore(Instant.now())) refresh();
        return routes;
    }
}
