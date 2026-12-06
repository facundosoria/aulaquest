package com.utn.tpi.roadmap.clients.auth;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * The real {@code application.properties} always defines these keys, so without an M2M secret they
 * are blank, not absent. The test resources replace that file, so this states the case explicitly.
 */
@SpringBootTest(properties = {
        "authz.service-token.url=http://localhost:8080/api/users/public/auth/token",
        "authz.service-token.client-id=",
        "authz.service-token.client-secret="})
class BlankServiceTokenCredentialsBootTest {

    @Autowired
    private ServiceTokenProvider tokens;

    @Test
    void theServiceStartsAndOutgoingCallsDegrade() {
        assertThatExceptionOfType(ServiceTokenUnavailableException.class).isThrownBy(() -> tokens.token(
                "course-service", List.of("course.enrollment.read"), null, UUID.randomUUID()));
    }
}
