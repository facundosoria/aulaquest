package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.CapturerHealth;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.EvidenceSummary;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.GapSummary;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.SessionSummary;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceSessionReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.AssessmentGap;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapRepositoryPort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapStatus;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SilenceInterval;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.TrackedGap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** TML-024 and 6570: real chain verdicts, persisted gaps and capturer health in the summary. */
class AssessmentEvidenceSummaryServiceTest {

    private static final UUID ATTEMPT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID SESSION_OK = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID SESSION_BROKEN = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID EVENT_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final Instant CREATED_AT = Instant.parse("2026-10-05T10:00:00Z");
    private static final Instant DETECTED_AT = Instant.parse("2026-10-05T11:00:00Z");

    private final EvidenceSessionReadRepository sessions = mock(EvidenceSessionReadRepository.class);
    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final GapRepositoryPort gaps = mock(GapRepositoryPort.class);
    private final FlagEvaluator flags = mock(FlagEvaluator.class);
    private final CorroborationPort corroboration = mock(CorroborationPort.class);
    private final AssessmentEvidenceSummaryService service = new AssessmentEvidenceSummaryService(
            sessions, events, gaps, flags, new ConfidenceProjectionService(corroboration));

    @BeforeEach
    void defaults() {
        when(events.findBrokenChainLinks(anyString())).thenReturn(List.of());
        when(events.findCaptureHealthEvents(anyString())).thenReturn(List.of());
        when(events.findProjectionFacts(anyString())).thenReturn(List.of());
        when(corroboration.corroborate(any())).thenReturn(Optional.empty());
        when(gaps.findBySession(any())).thenReturn(List.of());
        when(flags.evaluateWithCorroboration(anyString()))
                .thenReturn(new FlagEvaluator.FlagEvaluation(List.of(), Map.of()));
    }

    @Test
    void marksOnlyTheSessionWithABrokenChainAndRaisesTheAttemptVerdict() {
        when(sessions.findByAttempt(ATTEMPT_ID.toString())).thenReturn(List.of(
                stored(SESSION_OK), stored(SESSION_BROKEN)));
        when(events.findBrokenChainLinks(ATTEMPT_ID.toString())).thenReturn(List.of(new AssessmentEventReadRepository.BrokenChainLink(SESSION_BROKEN, EVENT_ID, 2)));

        EvidenceSummary summary = service.summarize(ATTEMPT_ID);

        assertThat(summary.chainVerdict()).isEqualTo("BREAK");
        assertThat(summary.sessions()).extracting(SessionSummary::chainVerdict)
                .containsExactly("OK", "BREAK");
    }

    @Test
    void keepsTheAttemptVerdictOkWhenNoChainIsBroken() {
        when(sessions.findByAttempt(ATTEMPT_ID.toString())).thenReturn(List.of(stored(SESSION_OK)));

        EvidenceSummary summary = service.summarize(ATTEMPT_ID);

        assertThat(summary.chainVerdict()).isEqualTo("OK");
        assertThat(summary.sessions()).extracting(SessionSummary::chainVerdict).containsExactly("OK");
    }

    @Test
    void mapsThePersistedGapsWithTheirDerivedStatusAndTimes() {
        when(sessions.findByAttempt(ATTEMPT_ID.toString())).thenReturn(List.of(stored(SESSION_OK)));
        Instant silenceFrom = Instant.parse("2026-10-05T11:30:00Z");
        Instant silenceTo = Instant.parse("2026-10-05T11:31:00Z");
        when(gaps.findBySession(SESSION_OK)).thenReturn(List.of(
                new TrackedGap(AssessmentGap.sequence(SESSION_OK, new SeqRange(3, 5), DETECTED_AT),
                        GapStatus.UNEXPLAINED),
                new TrackedGap(AssessmentGap.heartbeat(SESSION_OK, new SilenceInterval(silenceFrom, silenceTo),
                        DETECTED_AT), GapStatus.RECONCILED)));

        EvidenceSummary summary = service.summarize(ATTEMPT_ID);

        assertThat(summary.gaps()).containsExactly(
                new GapSummary("SEQ_GAP", 3, 5, null, null, "UNEXPLAINED"),
                new GapSummary("HEARTBEAT_GAP", 0, 0, silenceFrom, silenceTo, "RECONCILED"));
    }

    @Test
    void keepsTheLatestCapturerStatePerComponent() {
        when(sessions.findByAttempt(ATTEMPT_ID.toString())).thenReturn(List.of(stored(SESSION_OK)));
        Instant first = Instant.parse("2026-10-05T12:00:00Z");
        Instant second = Instant.parse("2026-10-05T12:05:00Z");
        Instant third = Instant.parse("2026-10-05T12:10:00Z");
        when(events.findCaptureHealthEvents(ATTEMPT_ID.toString())).thenReturn(List.of(
                new AssessmentEventReadRepository.CaptureHealthEvent("CAPTURE_INTERRUPTED", "pty",
                        "SOCKET_CLOSED", first),
                new AssessmentEventReadRepository.CaptureHealthEvent("CAPTURE_RESUMED", "pty", null, second),
                new AssessmentEventReadRepository.CaptureHealthEvent("CAPTURE_INTERRUPTED", "workspace",
                        "WATCH_FAILED", third)));

        EvidenceSummary summary = service.summarize(ATTEMPT_ID);

        assertThat(summary.capturers()).containsExactly(
                new CapturerHealth("pty", "ACTIVE", null, second),
                new CapturerHealth("workspace", "INTERRUPTED", "WATCH_FAILED", third));
    }

    @Test
    void returnsAnEmptyHonestSummaryWhenNothingWasRecorded() {
        when(sessions.findByAttempt(ATTEMPT_ID.toString())).thenReturn(List.of());

        EvidenceSummary summary = service.summarize(ATTEMPT_ID);

        assertThat(summary.sessions()).isEmpty();
        assertThat(summary.gaps()).isEmpty();
        assertThat(summary.capturers()).isEmpty();
        assertThat(summary.flags()).isEmpty();
        assertThat(summary.chainVerdict()).isEqualTo("OK");
        assertThat(summary.confidenceCounts()).isNotEmpty();
    }

    @Test
    void countsTheProjectedLabelsOfTheStoredFacts() {
        when(sessions.findByAttempt(ATTEMPT_ID.toString())).thenReturn(List.of(stored(SESSION_OK)));
        UUID serverEvent = UUID.fromString("55555555-5555-5555-5555-555555555555");
        when(events.findProjectionFacts(ATTEMPT_ID.toString())).thenReturn(List.of(
                fact(EVENT_ID, "HEARTBEAT", "CLIENT_REPORTED"),
                fact(serverEvent, "GIT_PUSH_ACCEPTED", "ATTESTED")));
        when(flags.evaluateWithCorroboration(ATTEMPT_ID.toString())).thenReturn(
                new FlagEvaluator.FlagEvaluation(List.of(), Map.of(EVENT_ID,
                        new CorroborationPort.Corroboration("GIT_PUSH_MATCH", List.of(serverEvent)))));

        EvidenceSummary summary = service.summarize(ATTEMPT_ID);

        assertThat(summary.confidenceCounts())
                .containsEntry("CORROBORATED", 1)
                .containsEntry("ATTESTED", 1)
                .containsEntry("CLIENT_REPORTED", 0);
    }

    @Test
    void doesNotCountTheRunRegistrationOnItsOwn() {
        when(sessions.findByAttempt(ATTEMPT_ID.toString())).thenReturn(List.of(stored(SESSION_OK)));
        UUID clientRun = UUID.fromString("66666666-6666-6666-6666-666666666666");
        UUID registration = UUID.fromString("77777777-7777-7777-7777-777777777777");
        when(events.findProjectionFacts(ATTEMPT_ID.toString())).thenReturn(List.of(
                fact(clientRun, "RUN_FINISHED", "CLIENT_REPORTED", "CLIENT", "RUNNER"),
                fact(registration, "RUN_FINISHED", "ATTESTED", "SERVER", "RUN_OBSERVER")));
        when(flags.evaluateWithCorroboration(ATTEMPT_ID.toString())).thenReturn(
                new FlagEvaluator.FlagEvaluation(List.of(), Map.of(clientRun,
                        new CorroborationPort.Corroboration("RUN_OBSERVED_MATCH", List.of(registration)))));

        EvidenceSummary summary = service.summarize(ATTEMPT_ID);

        assertThat(summary.confidenceCounts())
                .containsEntry("CORROBORATED", 0)
                .containsEntry("ATTESTED", 0)
                .containsEntry("CLIENT_REPORTED", 1);
    }

    private CorroborationPort.EvidenceFact fact(UUID eventId, String type, String confidence) {
        return fact(eventId, type, confidence, "SERVER", "AGENT");
    }

    private CorroborationPort.EvidenceFact fact(UUID eventId, String type, String confidence, String stream,
            String source) {
        return new CorroborationPort.EvidenceFact(eventId, ATTEMPT_ID.toString(), SESSION_OK,
                CREATED_AT, stream, type, source, confidence);
    }

    private EvidenceSessionReadRepository.StoredSession stored(UUID sessionId) {
        return new EvidenceSessionReadRepository.StoredSession(sessionId, "ACTIVE", CREATED_AT, null, null, null,
                null);
    }
}
