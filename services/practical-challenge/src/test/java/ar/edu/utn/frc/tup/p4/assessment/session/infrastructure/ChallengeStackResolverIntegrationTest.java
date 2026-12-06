package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Verifies that each challenge receives its own stack while the legacy fallback remains usable. */
class ChallengeStackResolverIntegrationTest {

    private static final String DIGEST_A = "a".repeat(64);
    private static final String DIGEST_B = "b".repeat(64);
    private static final String IMAGE_A = "maven@sha256:" + DIGEST_A;
    private static final String IMAGE_B = "node@sha256:" + DIGEST_B;

    @Configuration
    @EnableConfigurationProperties(ConfiguredChallengeStackResolver.class)
    @Import(ConfiguredChallengeEnvironmentAdapter.class)
    static class Adapters {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Adapters.class)
            .withPropertyValues(
                    "app.assessment.stack.toolchain-alias=legacy",
                    "app.assessment.stack.image=" + IMAGE_A,
                    "app.assessment.challenge-stacks.challenge-a.toolchain-alias=java",
                    "app.assessment.challenge-stacks.challenge-a.image=" + IMAGE_A,
                    "app.assessment.challenge-stacks.challenge-b.toolchain-alias=node",
                    "app.assessment.challenge-stacks.challenge-b.image=" + IMAGE_B);

    @Test
    @SuppressWarnings("unchecked")
    void deliversDistinctStacksForTwoChallengesAndKeepsPortsPrivate() {
        runner.run(context -> {
            assertThat(context.getBean(ConfiguredChallengeStackResolver.class).resolve("challenge-a")).isPresent();
            ChallengeEnvironmentPort port = context.getBean(ChallengeEnvironmentPort.class);
            Map<String, Object> first = port.stackOf(attempt("challenge-a"));
            Map<String, Object> second = port.stackOf(attempt("challenge-b"));

            assertThat(toolchain(first)).containsEntry("alias", "java").containsEntry("image", IMAGE_A);
            assertThat(toolchain(second)).containsEntry("alias", "node").containsEntry("image", IMAGE_B);
            assertThat(first.get("ports")).isEqualTo(List.of());
            assertThat(second.get("ports")).isEqualTo(List.of());
            assertThat(first.get("network")).isEqualTo(Map.of("egress", "ALLOWLIST", "hosts", List.of()));
            assertThat(second.get("network")).isEqualTo(Map.of("egress", "ALLOWLIST", "hosts", List.of()));
        });
    }

    @Test
    @SuppressWarnings("unchecked")
    void fallsBackToTheConfiguredStackWhenChallengeHasNoOverride() {
        runner.run(context -> assertThat(toolchain(context.getBean(ChallengeEnvironmentPort.class)
                .stackOf(attempt("challenge-without-override"))))
                .containsEntry("alias", "legacy").containsEntry("image", IMAGE_A));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> toolchain(Map<String, Object> stack) {
        return ((List<Map<String, Object>>) stack.get("toolchains")).get(0);
    }

    private static AttemptEntity attempt(String challengeId) {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id(challengeId).build();
        return AttemptEntity.builder().id("attempt-" + challengeId).practicalChallenge(challenge).build();
    }
}
