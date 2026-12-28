package in.pradeep.gatekeeper.management.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class SecurityConfigTest {
    private final SecurityConfig security = new SecurityConfig();
    private final String key = "test-only-key-at-least-32-bytes-long";

    @Test
    void enforcesMinimumSecretLength() {
        assertThrows(IllegalArgumentException.class, () -> security.jwtEncoder("short"));
        assertThrows(IllegalArgumentException.class, () -> security.jwtDecoder("short"));
    }

    @Test
    void validatesJwtIssuer() {
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        var valid = JwtClaimsSet.builder().issuer("gatekeeper-api-management").subject("user")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        var invalid = JwtClaimsSet.builder().issuer("wrong-issuer").subject("user")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        var encoder = security.jwtEncoder(key);
        var decoder = security.jwtDecoder(key);
        assertEquals("user", decoder.decode(encoder.encode(JwtEncoderParameters.from(header, valid)).getTokenValue()).getSubject());
        assertThrows(JwtException.class, () -> decoder.decode(encoder.encode(JwtEncoderParameters.from(header, invalid)).getTokenValue()));
    }
}
