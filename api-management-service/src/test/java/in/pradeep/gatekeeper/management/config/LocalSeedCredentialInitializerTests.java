package in.pradeep.gatekeeper.management.config;

import in.pradeep.gatekeeper.management.entity.ManagementUser;
import in.pradeep.gatekeeper.management.repository.ManagementUserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LocalSeedCredentialInitializerTests {
    @Test
    void preservesAlreadyCustomizedPasswords() {
        var repository = mock(ManagementUserRepository.class);
        var admin = new ManagementUser();
        var gateway = new ManagementUser();
        admin.setPasswordHash("already-customized-admin-hash");
        gateway.setPasswordHash("already-customized-gateway-hash");
        when(repository.findByUsername("platform-admin")).thenReturn(Optional.of(admin));
        when(repository.findByUsername("gateway-service")).thenReturn(Optional.of(gateway));
        var initializer = new LocalSeedCredentialInitializer(repository, new BCryptPasswordEncoder(),
                "admin-password-at-least-16", "gateway-password-at-least-16");
        initializer.run(null);
        assertEquals("already-customized-admin-hash", admin.getPasswordHash());
        assertEquals("already-customized-gateway-hash", gateway.getPasswordHash());
        verify(repository, never()).save(any());
    }
}
