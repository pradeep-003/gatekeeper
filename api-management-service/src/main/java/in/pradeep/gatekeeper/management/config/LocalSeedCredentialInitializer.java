package in.pradeep.gatekeeper.management.config;

import in.pradeep.gatekeeper.management.entity.ManagementUser;
import in.pradeep.gatekeeper.management.repository.ManagementUserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** Replaces only the original migration's demo hashes in an explicitly enabled local setup. */
@Component
@ConditionalOnProperty(name = "gatekeeper.local-bootstrap", havingValue = "true")
public class LocalSeedCredentialInitializer implements ApplicationRunner {
    private static final String ORIGINAL_ADMIN_HASH = "$2y$10$E/Qaay/8upXkzOQivswrx.i9qy/DkCljpmBCfZZpLIDCo.SZnNybO";
    private static final String ORIGINAL_GATEWAY_HASH = "$2y$10$kgkpKYK3zLNzLV54ObZbee68JvjRjy79J6kATSfD0grUXKDd6jxOO";
    private final ManagementUserRepository users;
    private final PasswordEncoder encoder;
    private final String adminPassword;
    private final String gatewayPassword;

    public LocalSeedCredentialInitializer(ManagementUserRepository users, PasswordEncoder encoder,
            @Value("${GATEKEEPER_PLATFORM_PASSWORD}") String adminPassword,
            @Value("${GATEKEEPER_GATEWAY_PASSWORD}") String gatewayPassword) {
        this.users = users;
        this.encoder = encoder;
        this.adminPassword = adminPassword;
        this.gatewayPassword = gatewayPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (adminPassword.length() < 16 || gatewayPassword.length() < 16 || adminPassword.equals(gatewayPassword)) {
            throw new IllegalStateException("Local bootstrap requires distinct passwords of at least 16 characters");
        }
        replaceOriginalHash("platform-admin", ORIGINAL_ADMIN_HASH, adminPassword);
        replaceOriginalHash("gateway-service", ORIGINAL_GATEWAY_HASH, gatewayPassword);
    }

    private void replaceOriginalHash(String username, String originalHash, String password) {
        ManagementUser user = users.findByUsername(username)
                .orElseThrow(() -> new IllegalStateException("Seed user is missing: " + username));
        if (originalHash.equals(user.getPasswordHash())) {
            user.setPasswordHash(encoder.encode(password));
            user.setUpdatedAt(LocalDateTime.now());
            users.save(user);
        }
    }
}
