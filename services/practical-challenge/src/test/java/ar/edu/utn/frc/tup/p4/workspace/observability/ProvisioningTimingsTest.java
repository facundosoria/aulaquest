package ar.edu.utn.frc.tup.p4.workspace.observability;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProvisioningTimingsTest {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private ProvisioningTimings withRegistry() {
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        beans.registerSingleton("meters", meters);
        return new ProvisioningTimings(beans.getBeanProvider(MeterRegistry.class));
    }

    @Test
    void timesAPhaseAndReturnsItsResult() {
        String result = withRegistry().phase("challenge_create", "generate", "Acme/repo", () -> "done");

        assertThat(result).isEqualTo("done");
        assertThat(meters.find(ProvisioningTimings.PHASE_TIMER)
                .tags("flow", "challenge_create", "phase", "generate", "outcome", "ok").timer().count()).isEqualTo(1);
    }

    @Test
    void timesAFailingPhaseWithAnErrorOutcomeAndRethrows() {
        ProvisioningTimings timings = withRegistry();

        assertThatThrownBy(() -> timings.phase("attempt_start", "provision", "repo", () -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class).hasMessage("boom");

        assertThat(meters.find(ProvisioningTimings.PHASE_TIMER)
                .tags("phase", "provision", "outcome", "error").timer().count()).isEqualTo(1);
    }

    @Test
    void timesARunnablePhase() {
        int[] runs = new int[1];

        withRegistry().phase("challenge_create", "save", "id", () -> runs[0]++);

        assertThat(runs[0]).isEqualTo(1);
        assertThat(meters.find(ProvisioningTimings.PHASE_TIMER).tag("phase", "save").timer()).isNotNull();
    }

    @Test
    void recordsProviderCallsByPathTemplateAndStatus() {
        ProvisioningTimings timings = withRegistry();

        timings.githubCall("GET", "/repos/{owner}/{repo}", "404", 5_000_000L);
        timings.githubCall("GET", "/repos/{owner}/{repo}/git/blobs/{sha}", "ok", 1_000_000L);

        assertThat(meters.find(ProvisioningTimings.GITHUB_TIMER)
                .tags("method", "GET", "path", "/repos/{owner}/{repo}", "status", "404").timer().count()).isEqualTo(1);
        assertThat(meters.find(ProvisioningTimings.GITHUB_TIMER).tag("status", "ok").timer().count()).isEqualTo(1);
    }

    @Test
    void recordsTheNumberOfHeadPolls() {
        withRegistry().headWait("challenge_create", "Acme/repo", 4, 900L, true);

        assertThat(meters.find(ProvisioningTimings.HEAD_POLLS).tag("flow", "challenge_create")
                .summary().totalAmount()).isEqualTo(4.0);
    }

    @Test
    void workWithoutAMeterRegistry() {
        ProvisioningTimings timings = ProvisioningTimings.logOnly();

        assertThat(timings.phase("f", "p", "s", () -> 7)).isEqualTo(7);
        timings.githubCall("POST", "/repos/{owner}/{repo}/generate", "ok", 1L);
        timings.headWait("f", "s", 1, 0L, false);
        assertThat(meters.getMeters()).isEmpty();
    }
}
