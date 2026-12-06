package ar.edu.utn.frc.tup.p4.authoring.infrastructure;

import ar.edu.utn.frc.tup.p4.authoring.domain.RepositoryPathPolicy;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Binds authoring properties from the real application configuration.
 */
class AuthoringConfigurationBindingTest {

    @Configuration
    @EnableConfigurationProperties(AuthoringProperties.class)
    static class Binding {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(Binding.class);

    @Test
    void theApplicationConfigurationBindsTheSameValuesAsTheJavaDefaults() {
        runner.run(context -> {
            AuthoringProperties bound = context.getBean(AuthoringProperties.class);
            AuthoringProperties defaults = new AuthoringProperties();

            assertThat(bound.getMaxActiveOperationsPerTeacherChallenge())
                    .isEqualTo(defaults.getMaxActiveOperationsPerTeacherChallenge());
            assertThat(bound.getMaxPendingProposalsPerTeacherChallenge())
                    .isEqualTo(defaults.getMaxPendingProposalsPerTeacherChallenge());
            assertThat(bound.getMaxFileBytes()).isEqualTo(defaults.getMaxFileBytes());
            assertThat(bound.getMaxDraftFileBytes()).isEqualTo(defaults.getMaxDraftFileBytes());
            assertThat(bound.getOperationTtl()).isEqualTo(defaults.getOperationTtl());
            assertThat(bound.getProposalTtl()).isEqualTo(defaults.getProposalTtl());
            assertThat(bound.isRequireBaseRevision()).isEqualTo(defaults.isRequireBaseRevision());
            assertThat(bound.getRepositoryPathPolicy()).isEqualTo(RepositoryPathPolicy.ALL_REPOSITORY_EXCEPT_GIT);
        });
    }

    @Test
    void bindsOverridesFromTheEnvironment() {
        runner.withPropertyValues(
                "app.authoring.max-active-operations-per-teacher-challenge=2",
                "app.authoring.max-pending-proposals-per-teacher-challenge=3",
                "app.authoring.max-file-bytes=1024",
                "app.authoring.max-draft-file-bytes=2048",
                "app.authoring.operation-ttl=PT1M",
                "app.authoring.proposal-ttl=P1D",
                "app.authoring.require-base-revision=false")
                .run(context -> {
                    AuthoringProperties bound = context.getBean(AuthoringProperties.class);

                    assertThat(bound.getMaxActiveOperationsPerTeacherChallenge()).isEqualTo(2);
                    assertThat(bound.getMaxPendingProposalsPerTeacherChallenge()).isEqualTo(3);
                    assertThat(bound.getMaxFileBytes()).isEqualTo(1024);
                    assertThat(bound.getMaxDraftFileBytes()).isEqualTo(2048);
                    assertThat(bound.getOperationTtl()).isEqualTo(java.time.Duration.ofMinutes(1));
                    assertThat(bound.getProposalTtl()).isEqualTo(java.time.Duration.ofDays(1));
                    assertThat(bound.isRequireBaseRevision()).isFalse();
                });
    }
}
