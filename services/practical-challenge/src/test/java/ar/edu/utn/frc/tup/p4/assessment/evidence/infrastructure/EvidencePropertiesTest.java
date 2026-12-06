package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/** Defaults of the evidence read model, matching application.yml. */
class EvidencePropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesOnly.class);

    @Configuration
    @EnableConfigurationProperties(EvidenceProperties.class)
    static class PropertiesOnly {
    }

    @Test
    void bindsTheDefaultsWhenNothingIsConfigured() {
        runner.run(context -> {
            EvidenceProperties properties = context.getBean(EvidenceProperties.class);

            assertThat(properties.defaultLimit()).isEqualTo(100);
            assertThat(properties.maxLimit()).isEqualTo(500);
            assertThat(properties.auditEnabled()).isTrue();
            assertThat(properties.thresholds().clockSkewMs()).isEqualTo(5000L);
            assertThat(properties.thresholds().pasteSizeChars()).isEqualTo(2000);
            assertThat(properties.thresholds().offlineHeartbeatIntervals()).isEqualTo(3);
            assertThat(properties.thresholds().gitCorrelationWindow()).isEqualTo(Duration.ofMinutes(5));
            assertThat(properties.thresholds().silentPushWindow()).isEqualTo(Duration.ofMinutes(5));
            assertThat(properties.thresholds().pasteAiWindow()).isEqualTo(Duration.ofMinutes(5));
            assertThat(properties.thresholds().pasteAiSimilarity()).isEqualTo(0.6);
            assertThat(properties.thresholds().pasteMinTokens()).isEqualTo(25);
        });
    }

    @Test
    void bindsTheAuditSwitchWhenItIsTurnedOff() {
        runner.withPropertyValues("app.assessment.evidence.audit-enabled=false").run(context ->
                assertThat(context.getBean(EvidenceProperties.class).auditEnabled()).isFalse());
    }

    @Test
    void rejectsNonPositiveGitWindows() {
        runner.withPropertyValues("app.assessment.evidence.thresholds.git-correlation-window=PT0S")
                .run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("app.assessment.evidence.thresholds.silent-push-window=-PT1S")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void rejectsInvalidPasteAiThresholds() {
        runner.withPropertyValues("app.assessment.evidence.thresholds.paste-ai-window=PT0S")
                .run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("app.assessment.evidence.thresholds.paste-ai-similarity=0")
                .run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("app.assessment.evidence.thresholds.paste-ai-similarity=1.5")
                .run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("app.assessment.evidence.thresholds.paste-min-tokens=0")
                .run(context -> assertThat(context).hasFailed());
    }
}
