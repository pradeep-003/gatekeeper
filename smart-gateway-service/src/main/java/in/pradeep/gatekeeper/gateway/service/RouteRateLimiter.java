package in.pradeep.gatekeeper.gateway.service;

import in.pradeep.gatekeeper.gateway.dto.GatewayRoute;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import java.util.List;

@Component
public class RouteRateLimiter {
    private static final DefaultRedisScript<Long> INCREMENT = new DefaultRedisScript<>(
            "local n=redis.call('INCR',KEYS[1]); if n==1 then redis.call('EXPIRE',KEYS[1],60) end; return n", Long.class);
    private final StringRedisTemplate redis;

    public RouteRateLimiter(StringRedisTemplate redis) { this.redis = redis; }

    public boolean allowed(GatewayRoute route) {
        if (route.getRequestsPerMinute() == null) return true;
        Long count = redis.execute(INCREMENT, List.of("gatekeeper:rate:" + route.getOrganizationId() + ":" + route.getId()));
        if (count == null) throw new IllegalStateException("Redis rate limit unavailable");
        return count <= route.getRequestsPerMinute();
    }
}
