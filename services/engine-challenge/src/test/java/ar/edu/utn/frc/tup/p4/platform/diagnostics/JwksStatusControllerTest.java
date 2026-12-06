package ar.edu.utn.frc.tup.p4.platform.diagnostics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.platform.job.dto.JwksStatus;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Verifies the stable diagnostic contract for JWKS refresh state. */
class JwksStatusControllerTest {

    @Test
    void exposesTheLatestJobSnapshotWithStableWireKeys() {
        JwksRefreshJob job = mock(JwksRefreshJob.class);
        when(job.status()).thenReturn(new JwksStatus(
                "ok", 2, List.of("kid-b", "kid-a"), "2026-10-14T05:00:00Z"));
        JwksStatusController controller = new JwksStatusController(job);

        Map<String, Object> response = controller.status();

        verify(job).status();
        assertThat(response).containsExactly(
                Map.entry("service", "engine-challenge-service"),
                Map.entry("result", "ok"),
                Map.entry("keys", 2),
                Map.entry("kids", List.of("kid-b", "kid-a")),
                Map.entry("updated_at", "2026-10-14T05:00:00Z"));
    }

    @Test
    void preservesTheNeverRefreshedStateWithoutInventingATimestamp() {
        JwksRefreshJob job = mock(JwksRefreshJob.class);
        when(job.status()).thenReturn(new JwksStatus("never", 0, List.of(), null));

        Map<String, Object> response = new JwksStatusController(job).status();

        assertThat(response).containsEntry("result", "never")
                .containsEntry("keys", 0)
                .containsEntry("kids", List.of());
        assertThat(response).containsKey("updated_at");
        assertThat(response.get("updated_at")).isNull();
    }
}
