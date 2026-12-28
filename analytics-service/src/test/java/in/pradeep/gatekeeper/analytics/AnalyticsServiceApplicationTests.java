package in.pradeep.gatekeeper.analytics;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {"spring.kafka.listener.auto-startup=false", "GATEKEEPER_JWT_SECRET=only-for-tests-a-signing-key-longer-than-32-bytes"})
class AnalyticsServiceApplicationTests {

	@Test
	void contextLoads() {
	}

}
