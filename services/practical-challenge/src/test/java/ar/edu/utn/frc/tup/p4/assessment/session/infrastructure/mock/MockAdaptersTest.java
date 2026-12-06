package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import ar.edu.utn.frc.tup.p4.support.SessionPropertiesFixture;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class MockAdaptersTest {

    private static final Instant CREATED = Instant.parse("2026-10-03T10:00:00Z");

    private final AssessmentProperties properties = new AssessmentProperties(Duration.ofMinutes(5), "tpi-assessment",
            "env:X", 10, Duration.ofHours(1),
            new AssessmentProperties.Mock(true, Set.of("ineligible-attempt"), Duration.ofHours(2)),
            SessionPropertiesFixture.defaults());

    private static AttemptEntity attempt(String id) {
        return AttemptEntity.builder().id(id).creationDatetime(CREATED).studentId("student").build();
    }

    @Test
    void everyAttemptIsEligibleExceptTheConfiguredOnes() {
        MockEligibilityAdapter adapter = new MockEligibilityAdapter(properties);

        assertThat(adapter.isEligible(attempt("any-attempt"))).isTrue();
        assertThat(adapter.isEligible(attempt("ineligible-attempt"))).isFalse();
    }

    @Test
    void theDeadlineIsTheCreationPlusTheConfiguredDuration() {
        MockAttemptDeadlineAdapter adapter = new MockAttemptDeadlineAdapter(properties);

        assertThat(adapter.deadlineOf(attempt("a-1"))).contains(CREATED.plus(Duration.ofHours(2)));
    }

    @Test
    void anOverriddenDeadlineWinsOnlyForItsAttempt() {
        MockAttemptDeadlineAdapter adapter = new MockAttemptDeadlineAdapter(properties);
        Instant moved = CREATED.minusSeconds(1);

        adapter.override("a-1", moved);

        assertThat(adapter.deadlineOf(attempt("a-1"))).contains(moved);
        assertThat(adapter.deadlineOf(attempt("a-2"))).contains(CREATED.plus(Duration.ofHours(2)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void theStackDeliversJavaAndNodeImagesPinnedByDigest() {
        Map<String, Object> stack = new MockChallengeEnvironmentAdapter().stackOf(attempt("a-1"));

        List<Map<String, Object>> toolchains = (List<Map<String, Object>>) stack.get("toolchains");
        assertThat(toolchains).extracting(toolchain -> toolchain.get("alias")).containsExactly("maven", "node");
        assertThat(toolchains).extracting(toolchain -> toolchain.get("image"))
                .containsExactly(MockChallengeEnvironmentAdapter.MAVEN_IMAGE, MockChallengeEnvironmentAdapter.NODE_IMAGE)
                .allMatch(image -> image.toString().matches("^(maven|node)@sha256:[0-9a-f]{64}$"));
        assertThat(toolchains).allSatisfy(toolchain -> assertThat(toolchain)
                .containsEntry("workdir", "/workspace")
                .containsEntry("kinds", List.of("BUILD", "RUN", "TEST"))
                .containsEntry("limits", Map.of("cpus", 2, "memory_mb", 2048, "timeout_sec", 600, "pids", 512)));
        assertThat(stack).containsEntry("schema_version", 1)
                .containsEntry("network", Map.of("egress", "ALLOWLIST",
                        "hosts", List.of("repo.maven.apache.org", "registry.npmjs.org")));
        assertThat(stack.get("services")).isEqualTo(List.of());
        assertThat(stack.get("ports")).isEqualTo(List.of(Map.of("name", "frontend", "container_port", 4200,
                "host_port", 4200, "protocol", "tcp", "toolchain", "node")));
    }

    @Test
    void startupWarnsAboutTheActiveMocks(CapturedOutput output) {
        new MockStartupWarning(properties).warn();

        assertThat(output.getAll()).contains("Assessment mocks ACTIVE").contains("M1").contains("M2")
                .contains("M3 SessionEventSink in memory").contains("M4").contains("M5").contains("M8")
                .doesNotContain("M7");
    }

    @Test
    void startupDoesNotListTheEventsAsInMemoryWhenTheMocksUsePostgres(CapturedOutput output) {
        AssessmentProperties onPostgres = new AssessmentProperties(Duration.ofMinutes(5), "tpi-assessment",
                "env:X", 10, Duration.ofHours(1),
                new AssessmentProperties.Mock(true, Set.of(), Duration.ofHours(2), false),
                SessionPropertiesFixture.defaults());

        new MockStartupWarning(onPostgres).warn();

        assertThat(output.getAll()).contains("Assessment mocks ACTIVE").contains("M2").doesNotContain("M3");
    }
}
