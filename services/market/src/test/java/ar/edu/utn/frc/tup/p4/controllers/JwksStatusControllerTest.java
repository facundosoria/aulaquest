package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.job.JwksRefreshJob;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins the exact key set of the JWKS status body, which is a hand-built {@code Map}
 * and therefore outside the DTO contract guard.
 */
class JwksStatusControllerTest {

    @Test
    @DisplayName("The JWKS status body uses exactly the snake_case keys")
    void statusBodyUsesExactlyTheSnakeCaseKeys() {
        JwksRefreshJob job = mock(JwksRefreshJob.class);
        when(job.status()).thenReturn(
                new JwksRefreshJob.Status("ok", 2, List.of("k1", "k2"), "2026-10-05T13:00:00"));

        Map<String, Object> body = new JwksStatusController(job).status();

        assertThat(body.keySet()).containsExactlyInAnyOrder(
                "service", "result", "keys", "kids", "updated_at");
        assertThat(body.keySet()).doesNotContain("updatedAt");
    }
}
