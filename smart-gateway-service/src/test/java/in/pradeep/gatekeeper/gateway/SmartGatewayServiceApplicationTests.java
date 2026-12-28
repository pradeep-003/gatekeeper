package in.pradeep.gatekeeper.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import in.pradeep.gatekeeper.gateway.client.ManagementApiClient;

@SpringBootTest(properties = {"management.api.password=test-only-password", "GATEKEEPER_JWT_SECRET=only-for-tests-a-signing-key-longer-than-32-bytes", "spring.kafka.listener.auto-startup=false", "spring.kafka.admin.auto-create=false"})
class SmartGatewayServiceApplicationTests {

	@MockitoBean
	private ManagementApiClient managementApiClient;

	@Test
	void contextLoads() {
	}

}
