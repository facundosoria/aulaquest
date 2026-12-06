package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.EnvironmentEligibilityPort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockEligibilityAdapter;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Binding-backed eligibility rule and the guarantee of one eligibility bean per mode. */
class ConfiguredEligibilityAdapterTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    @Configuration
    @EnableConfigurationProperties(AssessmentProperties.class)
    @Import({MockEligibilityAdapter.class, ConfiguredEligibilityAdapter.class})
    static class Adapters {
        @Bean
        AttemptTemplateBindingJpaRepository attemptTemplateBindingJpaRepository() {
            AttemptTemplateBindingJpaRepository repository = Mockito.mock(AttemptTemplateBindingJpaRepository.class);
            Mockito.when(repository.findById("eligible")).thenReturn(Optional.of(binding("eligible")));
            Mockito.when(repository.findById(Mockito.argThat(id -> !"eligible".equals(id)))).thenReturn(Optional.empty());
            return repository;
        }
    }

    private static AttemptTemplateBindingEntity binding(String id) {
        return AttemptTemplateBindingEntity.builder().attemptId(id).templateRepository("https://github.com/org/template")
                .templateCommitSha(SHA).sanitizedTemplateCommitSha(SHA).workspaceCommitSha(SHA).treeSha(SHA)
                .statementHash("a".repeat(64)).verifiedAt(Instant.parse("2026-10-01T00:00:00Z")).build();
    }

    private static AttemptEntity attempt(String id, String repository) {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge")
                .repositoryUrl("https://github.com/org/template").versionCommitSha(SHA)
                .sanitizedTemplateCommitSha(SHA).build();
        return AttemptEntity.builder().id(id).repositoryUrl(repository).studentId("student")
                .studentLegajo("12345678").authorLogin("student-login").authorEmail("student@example.edu")
                .courseCohortId("cohort").practicalChallenge(challenge).build();
    }

    private static AttemptEntity provisioningAttempt(String id) {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge")
                .repositoryUrl("https://github.com/org/template").versionCommitSha(SHA)
                .sanitizedTemplateCommitSha(SHA).build();
        return AttemptEntity.builder().id(id).studentId("student")
                .studentLegajo("12345678").authorLogin("student-login").authorEmail("student@example.edu")
                .courseCohortId("cohort").practicalChallenge(challenge)
                .provisioningStatus(ProvisioningStatus.PROVISIONING).build();
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Adapters.class);

    @Test
    void validBoundAttemptIsEligibleWithoutAnEligibilityModeAndUnboundAttemptsFailClosed() {
        runner.run(context -> {
            EnvironmentEligibilityPort port = context.getBean(EnvironmentEligibilityPort.class);
            assertThat(port.isEligible(attempt("eligible", "https://github.com/org/workspace"))).isTrue();
            assertThat(port.isEligible(attempt("missing", "https://github.com/org/workspace"))).isFalse();
            assertThat(port.isEligible(attempt("legacy", "legacy://workspace"))).isFalse();
            assertThat(port.isEligible(attempt("malformed", "https://github.com/org/workspace?proof=1"))).isFalse();
        });
    }

    @Test
    void aWorkspaceBeingPreparedIsEligibleForPairingButAFailedOneIsNot() {
        runner.run(context -> {
            EnvironmentEligibilityPort port = context.getBean(EnvironmentEligibilityPort.class);
            assertThat(port.isEligible(provisioningAttempt("provisioning"))).isTrue();
            AttemptEntity failed = AttemptEntity.builder().id("failed").studentId("student")
                    .studentLegajo("12345678").authorLogin("student-login").authorEmail("student@example.edu")
                    .courseCohortId("cohort")
                    .practicalChallenge(PracticalChallengeEntity.builder().id("challenge").build())
                    .provisioningStatus(ProvisioningStatus.FAILED).build();
            assertThat(port.isEligible(failed)).isFalse();
            AttemptEntity withoutIdentity = AttemptEntity.builder().id("provisioning")
                    .studentId("student").courseCohortId("cohort")
                    .practicalChallenge(PracticalChallengeEntity.builder().id("challenge").build())
                    .provisioningStatus(ProvisioningStatus.PROVISIONING).build();
            assertThat(port.isEligible(withoutIdentity)).isFalse();
        });
    }

    @Test
    void exactlyOneEligibilityBeanExistsInEachMode() {
        runner.run(context -> {
            assertThat(context.getBeansOfType(EnvironmentEligibilityPort.class)).hasSize(1);
            assertThat(context.getBean(EnvironmentEligibilityPort.class))
                    .isInstanceOf(ConfiguredEligibilityAdapter.class);
        });
        runner.withPropertyValues("app.assessment.mock.enabled=true").run(context -> {
            assertThat(context.getBeansOfType(EnvironmentEligibilityPort.class)).hasSize(1);
            assertThat(context.getBean(EnvironmentEligibilityPort.class)).isInstanceOf(MockEligibilityAdapter.class);
        });
    }
}
