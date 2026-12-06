package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemote;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.support.MutableClock;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SessionMocksTest {

    private static final Instant NOW = Instant.parse("2026-10-03T12:00:00Z");

    private final MutableClock clock = new MutableClock(NOW);

    @Test
    void theEventSinkKeepsTheEventsOfASessionInOrder() {
        InMemorySessionEventSink sink = new InMemorySessionEventSink(clock);
        UUID session = UUID.randomUUID();

        sink.append(session, "SESSION_CONSENT_RECORDED", Map.of("consentVersion", "1"));
        clock.advance(Duration.ofSeconds(1));
        sink.append(session, "SESSION_STARTED", Map.of("attemptId", "a"));

        List<InMemorySessionEventSink.RecordedEvent> events = sink.eventsOf(session);
        assertThat(events).extracting(InMemorySessionEventSink.RecordedEvent::type)
                .containsExactly("SESSION_CONSENT_RECORDED", "SESSION_STARTED");
        assertThat(events.get(1).at()).isEqualTo(NOW.plusSeconds(1));
        assertThat(sink.eventsOf(UUID.randomUUID())).isEmpty();
    }

    @Test
    void theEventSinkDropsTheOldestEventsOfASessionPastItsBound() {
        InMemorySessionEventSink sink = new InMemorySessionEventSink(clock);
        UUID session = UUID.randomUUID();

        for (int i = 0; i < InMemorySessionEventSink.MAX_EVENTS_PER_SESSION + 5; i++) {
            sink.append(session, "E" + i, Map.of());
        }

        List<InMemorySessionEventSink.RecordedEvent> events = sink.eventsOf(session);
        assertThat(events).hasSize(InMemorySessionEventSink.MAX_EVENTS_PER_SESSION);
        assertThat(events.get(0).type()).isEqualTo("E5");
    }

    @Test
    void theEventSinkDropsTheLeastRecentSessionsPastItsBound() {
        InMemorySessionEventSink sink = new InMemorySessionEventSink(clock);
        UUID first = UUID.randomUUID();
        sink.append(first, "FIRST", Map.of());

        for (int i = 0; i < InMemorySessionEventSink.MAX_SESSIONS; i++) {
            sink.append(UUID.randomUUID(), "OTHER", Map.of());
        }

        assertThat(sink.eventsOf(first)).isEmpty();
    }

    @Test
    void theEnvironmentIsAFixedStackPinnedByDigest() {
        MockChallengeEnvironmentAdapter environment = new MockChallengeEnvironmentAdapter();
        AttemptEntity attempt = AttemptEntity.builder().id("a").studentId("s").build();

        Map<String, Object> stack = environment.stackOf(attempt);

        assertThat(stack).containsEntry("schema_version", 1);
        assertThat(stack.toString()).contains("maven@sha256:").doesNotContain(":latest");
        assertThat(((Map<?, ?>) stack.get("network")).get("egress")).isEqualTo("ALLOWLIST");
        assertThat(environment.aiPolicyOf(attempt)).isEqualTo("SOCRATIC_TUTOR");
        AttemptEntity denied = AttemptEntity.builder().id("a-denied").llmAllowed(false).build();
        assertThat(environment.aiPolicyOf(denied)).isEqualTo("NONE");
        assertThat(environment.aiPolicyOf(null)).isEqualTo("NONE");
    }

    @Test
    void theGitRemoteIsTheProxyOfThisServiceNeverGitHub() {
        MockGitRemoteAdapter adapter = new MockGitRemoteAdapter("http://api-gateway:8080",
                "/api/practical-challenge");
        UUID id = UUID.randomUUID();
        AssessmentSessionEntity session = AssessmentSessionEntity.builder().id(id).build();

        GitRemote remote = adapter.remoteFor(session);

        assertThat(remote.url()).isEqualTo("http://api-gateway:8080/api/practical-challenge/assessment/git/"
                + id + "/repo.git");
        assertThat(remote.url()).doesNotContain("github");
        assertThat(remote.branch()).isEqualTo("main");
    }
}
