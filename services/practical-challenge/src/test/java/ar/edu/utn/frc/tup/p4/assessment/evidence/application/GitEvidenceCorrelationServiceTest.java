package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceProperties;

import tools.jackson.databind.json.JsonMapper;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Git-backed implementation of TML-003 and its shared signal inputs. */
class GitEvidenceCorrelationServiceTest {

    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";
    private static final UUID SESSION = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID FILE_EVENT = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID PUSH_EVENT = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final Instant PUSHED_AT = Instant.parse("2026-10-08T12:05:00Z");

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final GitEvidenceCorrelationService service = new GitEvidenceCorrelationService(events,
            new EvidenceProperties(new EvidenceProperties.SignalThresholds(5000, 2000, 3,
                    Duration.ofMinutes(5), Duration.ofMinutes(2), Duration.ofMinutes(5), 0.6, 25),
                    100, 500, true),
            JsonMapper.builder().build(), new AgentEditCorrelationService(events, new ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties(new ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties.AgentEdit(Duration.ofMinutes(5), Duration.ofSeconds(5), Duration.ofSeconds(10)), null, null, null),
                    JsonMapper.builder().build()));

    @Test
    void corroboratesChangedPathsWhoseAggregateTotalsExactlyMatchACompletePush() {
        when(events.findGitEvidenceEvents(ATTEMPT)).thenReturn(List.of(
                event(FILE_EVENT, SESSION, PUSHED_AT.minusSeconds(60), "FILE_CHANGED",
                        "{\"path\":\"src/A.java\",\"linesAdded\":3,\"linesRemoved\":1}"),
                event(PUSH_EVENT, SESSION, PUSHED_AT, "GIT_PUSH_ACCEPTED", push(true, 3, 1,
                        "[\"src/A.java\"]"))));

        GitEvidenceCorrelationService.GitEvidenceAnalysis result = service.analyze(ATTEMPT);

        assertThat(result.corroborations()).containsKey(FILE_EVENT);
        assertThat(result.corroborations().get(FILE_EVENT).rule())
                .isEqualTo(GitEvidenceCorrelationService.RULE);
        assertThat(result.corroborations().get(FILE_EVENT).referenceEventIds()).containsExactly(PUSH_EVENT);
        assertThat(result.pushes()).singleElement().satisfies(push -> {
            assertThat(push.explainedAddedLines()).isEqualTo(3);
            assertThat(push.explainedRemovedLines()).isEqualTo(1);
            assertThat(push.precedingTelemetryEventIds()).containsExactly(FILE_EVENT);
        });
    }

    @Test
    void doesNotCorroborateAcrossSessionsOrOutsideTheConfiguredWindow() {
        UUID otherSession = UUID.randomUUID();
        UUID oldEvent = UUID.randomUUID();
        when(events.findGitEvidenceEvents(ATTEMPT)).thenReturn(List.of(
                event(oldEvent, SESSION, PUSHED_AT.minus(Duration.ofMinutes(5)).minusMillis(1), "FILE_CHANGED",
                        "{\"path\":\"src/A.java\",\"linesAdded\":3,\"linesRemoved\":1}"),
                event(FILE_EVENT, otherSession, PUSHED_AT.minusSeconds(10), "FILE_CHANGED",
                        "{\"path\":\"src/A.java\",\"linesAdded\":3,\"linesRemoved\":1}"),
                event(PUSH_EVENT, SESSION, PUSHED_AT, "GIT_PUSH_ACCEPTED", push(true, 3, 1,
                        "[\"src/A.java\"]"))));

        GitEvidenceCorrelationService.GitEvidenceAnalysis result = service.analyze(ATTEMPT);

        assertThat(result.corroborations()).isEmpty();
        assertThat(result.pushes()).singleElement()
                .satisfies(push -> assertThat(push.explainedAddedLines()).isZero());
    }

    @Test
    void reportsPartialCoverageWithoutCorroboratingTheClientEvent() {
        when(events.findGitEvidenceEvents(ATTEMPT)).thenReturn(List.of(
                event(FILE_EVENT, SESSION, PUSHED_AT.minusSeconds(30), "FILE_CHANGED",
                        "{\"path\":\"src/A.java\",\"linesAdded\":2,\"linesRemoved\":0}"),
                event(PUSH_EVENT, SESSION, PUSHED_AT, "GIT_PUSH_ACCEPTED", push(true, 5, 1,
                        "[\"src/A.java\"]"))));

        GitEvidenceCorrelationService.GitEvidenceAnalysis result = service.analyze(ATTEMPT);

        assertThat(result.corroborations()).isEmpty();
        assertThat(result.pushes()).singleElement().satisfies(push -> {
            assertThat(push.explainedAddedLines()).isEqualTo(2);
            assertThat(push.explainedRemovedLines()).isZero();
        });
    }

    @Test
    void treatsPtyAsActivityButNeverAsLineCorroboration() {
        UUID command = UUID.randomUUID();
        when(events.findGitEvidenceEvents(ATTEMPT)).thenReturn(List.of(
                event(command, SESSION, PUSHED_AT.minusSeconds(30), "PTY_COMMAND",
                        "{\"command\":\"mvn test -B\",\"cwd\":\".\","
                                + "\"startedAt\":\"2026-10-16T02:00:01.000Z\"}"),
                event(PUSH_EVENT, SESSION, PUSHED_AT, "GIT_PUSH_ACCEPTED", push(true, 1, 0,
                        "[\"src/A.java\"]"))));

        GitEvidenceCorrelationService.GitEvidenceAnalysis result = service.analyze(ATTEMPT);

        assertThat(result.corroborations()).isEmpty();
        assertThat(result.pushes()).singleElement()
                .satisfies(push -> assertThat(push.precedingTelemetryEventIds()).containsExactly(command));
    }

    @Test
    void neverDrawsLineConclusionsFromAnIncompleteDiff() {
        when(events.findGitEvidenceEvents(ATTEMPT)).thenReturn(List.of(
                event(FILE_EVENT, SESSION, PUSHED_AT.minusSeconds(30), "FILE_CHANGED",
                        "{\"path\":\"src/A.java\",\"linesAdded\":3,\"linesRemoved\":1}"),
                event(PUSH_EVENT, SESSION, PUSHED_AT, "GIT_PUSH_ACCEPTED", push(false, 3, 1,
                        "[\"src/A.java\"]"))));

        GitEvidenceCorrelationService.GitEvidenceAnalysis result = service.analyze(ATTEMPT);

        assertThat(result.corroborations()).isEmpty();
        assertThat(result.pushes()).singleElement().satisfies(push -> {
            assertThat(push.diffComplete()).isFalse();
            assertThat(push.explainedAddedLines()).isZero();
            assertThat(push.explainedRemovedLines()).isZero();
        });
    }

    @Test
    void doesNotReuseOneFileEventToExplainTwoPushes() {
        UUID secondPush = UUID.randomUUID();
        when(events.findGitEvidenceEvents(ATTEMPT)).thenReturn(List.of(
                event(FILE_EVENT, SESSION, PUSHED_AT.minusSeconds(30), "FILE_CHANGED",
                        "{\"path\":\"src/A.java\",\"linesAdded\":3,\"linesRemoved\":1}"),
                event(PUSH_EVENT, SESSION, PUSHED_AT, "GIT_PUSH_ACCEPTED", push(true, 3, 1,
                        "[\"src/A.java\"]")),
                event(secondPush, SESSION, PUSHED_AT.plusSeconds(30), "GIT_PUSH_ACCEPTED", push(true, 3, 1,
                        "[\"src/A.java\"]"))));

        GitEvidenceCorrelationService.GitEvidenceAnalysis result = service.analyze(ATTEMPT);

        assertThat(result.pushes()).hasSize(2);
        assertThat(result.pushes().get(0).explainedAddedLines()).isEqualTo(3);
        assertThat(result.pushes().get(1).explainedAddedLines()).isZero();
        assertThat(result.corroborations().get(FILE_EVENT).referenceEventIds()).containsExactly(PUSH_EVENT);
    }

    @Test
    void neverCorroboratesWhenLineTotalsAreSwappedBetweenPaths() {
        UUID secondFileEvent = UUID.randomUUID();
        String push = "{\"diffComplete\":true,\"addedLines\":10,\"removedLines\":0,"
                + "\"changedFiles\":[\"src/A.java\",\"src/B.java\"],\"fileDeltas\":["
                + "{\"path\":\"src/A.java\",\"addedLines\":10,\"removedLines\":0},"
                + "{\"path\":\"src/B.java\",\"addedLines\":0,\"removedLines\":0}]}";
        when(events.findGitEvidenceEvents(ATTEMPT)).thenReturn(List.of(
                event(FILE_EVENT, SESSION, PUSHED_AT.minusSeconds(60), "FILE_CHANGED",
                        "{\"path\":\"src/A.java\",\"linesAdded\":0,\"linesRemoved\":0}"),
                event(secondFileEvent, SESSION, PUSHED_AT.minusSeconds(30), "FILE_CHANGED",
                        "{\"path\":\"src/B.java\",\"linesAdded\":10,\"linesRemoved\":0}"),
                event(PUSH_EVENT, SESSION, PUSHED_AT, "GIT_PUSH_ACCEPTED", push)));

        GitEvidenceCorrelationService.GitEvidenceAnalysis result = service.analyze(ATTEMPT);

        assertThat(result.corroborations()).doesNotContainKeys(FILE_EVENT, secondFileEvent);
        assertThat(result.pushes()).singleElement()
                .satisfies(analysis -> assertThat(analysis.explainedAddedLines()).isZero());
    }

    @Test
    void corroborateReturnsTheMatchOfOneEventOnly() {
        when(events.findGitEvidenceEvents(ATTEMPT)).thenReturn(List.of(
                event(FILE_EVENT, SESSION, PUSHED_AT.minusSeconds(60), "FILE_CHANGED",
                        "{\"path\":\"src/A.java\",\"linesAdded\":3,\"linesRemoved\":1}"),
                event(PUSH_EVENT, SESSION, PUSHED_AT, "GIT_PUSH_ACCEPTED", push(true, 3, 1,
                        "[\"src/A.java\"]"))));

        var match = service.corroborate(fact(FILE_EVENT, ATTEMPT));

        assertThat(match).isPresent();
        assertThat(match.get().rule()).isEqualTo(GitEvidenceCorrelationService.RULE);
        assertThat(match.get().referenceEventIds()).containsExactly(PUSH_EVENT);
        assertThat(service.corroborate(fact(PUSH_EVENT, ATTEMPT))).isEmpty();
    }

    @Test
    void corroborateAllKeysMatchesByEventIdAcrossTwoAttempts() {
        String otherAttempt = "55555555-5555-5555-5555-555555555555";
        UUID otherFile = UUID.fromString("66666666-6666-6666-6666-666666666666");
        UUID otherPush = UUID.fromString("77777777-7777-7777-7777-777777777777");
        when(events.findGitEvidenceEvents(ATTEMPT)).thenReturn(List.of(
                event(FILE_EVENT, SESSION, PUSHED_AT.minusSeconds(60), "FILE_CHANGED",
                        "{\"path\":\"src/A.java\",\"linesAdded\":3,\"linesRemoved\":1}"),
                event(PUSH_EVENT, SESSION, PUSHED_AT, "GIT_PUSH_ACCEPTED", push(true, 3, 1,
                        "[\"src/A.java\"]"))));
        when(events.findGitEvidenceEvents(otherAttempt)).thenReturn(List.of(
                event(otherFile, SESSION, PUSHED_AT.minusSeconds(60), "FILE_CHANGED",
                        "{\"path\":\"src/A.java\",\"linesAdded\":3,\"linesRemoved\":1}"),
                event(otherPush, SESSION, PUSHED_AT, "GIT_PUSH_ACCEPTED", push(true, 3, 1,
                        "[\"src/A.java\"]"))));

        Map<UUID, CorroborationPort.Corroboration> matches = service.corroborateAll(List.of(
                fact(FILE_EVENT, ATTEMPT), fact(otherFile, otherAttempt), fact(PUSH_EVENT, ATTEMPT)));

        assertThat(matches).containsOnlyKeys(FILE_EVENT, otherFile);
        assertThat(matches.get(FILE_EVENT).referenceEventIds()).containsExactly(PUSH_EVENT);
        assertThat(matches.get(otherFile).referenceEventIds()).containsExactly(otherPush);
    }

    @Test
    void dropsFileAndPushEventsWithUnreadableOrBlankPayloads() {
        when(events.findGitEvidenceEvents(ATTEMPT)).thenReturn(List.of(
                event(FILE_EVENT, SESSION, PUSHED_AT.minusSeconds(90), "FILE_CHANGED",
                        "{\"linesAdded\":3,\"linesRemoved\":1}"),
                event(UUID.randomUUID(), SESSION, PUSHED_AT.minusSeconds(80), "FILE_CHANGED", "not-json"),
                event(UUID.randomUUID(), SESSION, PUSHED_AT.minusSeconds(70), "FILE_CHANGED",
                        "{\"path\":\"   \",\"linesAdded\":1,\"linesRemoved\":0}"),
                event(PUSH_EVENT, SESSION, PUSHED_AT, "GIT_PUSH_ACCEPTED", "not-json")));

        GitEvidenceCorrelationService.GitEvidenceAnalysis result = service.analyze(ATTEMPT);

        assertThat(result.corroborations()).isEmpty();
        assertThat(result.pushes()).isEmpty();
    }

    @Test
    void readsChangedFilesDeclaredAsObjectsWithPath() {
        when(events.findGitEvidenceEvents(ATTEMPT)).thenReturn(List.of(
                event(PUSH_EVENT, SESSION, PUSHED_AT, "GIT_PUSH_ACCEPTED",
                        "{\"diffComplete\":true,\"addedLines\":3,\"removedLines\":1,"
                        + "\"changedFiles\":[{\"path\":\"src/A.java\"}],\"fileDeltas\":[]}")));

        GitEvidenceCorrelationService.GitEvidenceAnalysis result = service.analyze(ATTEMPT);

        assertThat(result.pushes()).singleElement().satisfies(push -> {
            assertThat(push.diffComplete()).isFalse();
            assertThat(push.addedLines()).isEqualTo(3);
        });
    }

    private AssessmentEventReadRepository.GitEvidenceEvent event(UUID eventId, UUID sessionId,
            Instant serverTs, String type, String payload) {
        return new AssessmentEventReadRepository.GitEvidenceEvent(eventId, sessionId, serverTs, type, payload);
    }

    private CorroborationPort.EvidenceFact fact(UUID eventId, String attemptId) {
        return new CorroborationPort.EvidenceFact(eventId, attemptId, SESSION, PUSHED_AT,
                "CLIENT", "FILE_CHANGED", "AGENT", "CLIENT_REPORTED");
    }

    private String push(boolean complete, int added, int removed, String changedFiles) {
        return "{\"diffComplete\":" + complete + ",\"addedLines\":" + added
                + ",\"removedLines\":" + removed + ",\"changedFiles\":" + changedFiles
                + ",\"fileDeltas\":[{\"path\":\"src/A.java\",\"addedLines\":" + added
                + ",\"removedLines\":" + removed + "}]}";
    }
}
