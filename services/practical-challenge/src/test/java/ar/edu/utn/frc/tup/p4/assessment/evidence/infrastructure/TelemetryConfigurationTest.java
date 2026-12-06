package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

import static org.assertj.core.api.Assertions.assertThat;

class TelemetryConfigurationTest {
    @Test
    void registersTelemetryBudgetsWithoutChangingDefaultCorroboration() {
        var configuration = new EvidenceConfiguration();
        var registration = EvidenceConfiguration.class.getAnnotation(EnableConfigurationProperties.class);
        assertThat(registration.value()).containsExactly(EvidenceProperties.class, TelemetryProperties.class,
                ClipboardSignalProperties.class, EditPaceProperties.class, EgressWatchProperties.class,
                SharedSignalProperties.class, ProcessSignalProperties.class, AiEvidenceProperties.class,
                AiUsageProfileProperties.class);
        assertThat(configuration.noOpCorroborationPort().corroborate(null)).isEmpty();
    }
}
