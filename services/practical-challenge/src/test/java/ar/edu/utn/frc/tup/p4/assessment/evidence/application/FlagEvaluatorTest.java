package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceSessionReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.AssessmentGap;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapRepositoryPort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapStatus;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.TrackedGap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The flag evaluations over the stored evidence (TML-010 to TML-018). */
class FlagEvaluatorTest {

    private static final String ATTEMPT_ID = "11111111-1111-1111-1111-111111111111";
    private static final UUID SESSION_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID EVENT_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final Instant DETECTED_AT = Instant.parse("2026-10-05T11:00:00Z");
    private static final String ALLOWED_DIGEST =
            "sha256:7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";
    private static final String OTHER_ALLOWED_DIGEST =
            "sha256:fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210";
    private static final String OFFENDING_DIGEST =
            "sha256:abababababababababababababababababababababababababababababababab";

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final EvidenceSessionReadRepository sessions = mock(EvidenceSessionReadRepository.class);
    private final GapRepositoryPort gaps = mock(GapRepositoryPort.class);
    private final GitEvidenceCorrelationService gitCorrelation = mock(GitEvidenceCorrelationService.class);
    private final BehaviorSignalService behaviorSignals = mock(BehaviorSignalService.class);
    private final RunObservationCorrelationService runCorrelation =
            mock(RunObservationCorrelationService.class);
    private final FlagEvaluator evaluator = new FlagEvaluator(events, sessions, gaps,
            new EvidenceProperties(new EvidenceProperties.SignalThresholds(5000, 2000, 3,
                    Duration.ofMinutes(5), Duration.ofMinutes(5), Duration.ofMinutes(5), 0.6, 25),
                    100, 500, true), gitCorrelation, runCorrelation, behaviorSignals);

    @BeforeEach
    void noGitEvidenceByDefault() {
        when(gitCorrelation.analyze(anyString())).thenReturn(
                new GitEvidenceCorrelationService.GitEvidenceAnalysis(java.util.Map.of(), List.of()));
        when(runCorrelation.corroborationsFor(anyString())).thenReturn(java.util.Map.of());
        when(behaviorSignals.analyze(anyString())).thenReturn(List.of());
    }

    @Test
    void mergesTheObservedRunCorroborationsIntoTheEvaluation() {
        UUID clientRun = UUID.randomUUID();
        UUID serverRun = UUID.randomUUID();
        when(runCorrelation.corroborationsFor(ATTEMPT_ID)).thenReturn(java.util.Map.of(clientRun,
                new CorroborationPort.Corroboration("RUN_OBSERVED_MATCH", List.of(serverRun))));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of());

        FlagEvaluator.FlagEvaluation evaluation = evaluator.evaluateWithCorroboration(ATTEMPT_ID);

        assertThat(evaluation.corroborations()).containsKey(clientRun);
        assertThat(evaluation.corroborations().get(clientRun).rule()).isEqualTo("RUN_OBSERVED_MATCH");
    }

    @Test
    void raisesOneFlagPerUnexplainedGapAndIgnoresTheReconciledOnes() {
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of(
                new EvidenceSessionReadRepository.StoredSession(SESSION_ID, "ACTIVE", DETECTED_AT, null, null, null, null)));
        when(gaps.findBySession(SESSION_ID)).thenReturn(List.of(
                new TrackedGap(AssessmentGap.sequence(SESSION_ID, new SeqRange(3, 5), DETECTED_AT),
                        GapStatus.UNEXPLAINED),
                new TrackedGap(AssessmentGap.sequence(SESSION_ID, new SeqRange(9, 10), DETECTED_AT),
                        GapStatus.RECONCILED)));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());

        List<TimelineFlag> flags = evaluator.evaluate(ATTEMPT_ID);

        assertThat(flags).extracting(TimelineFlag::code).containsExactly("UNEXPLAINED_GAP");
        assertThat(flags.get(0).severity()).isEqualTo("REVIEW");
        assertThat(flags.get(0).detail().get("kind").asString()).isEqualTo("SEQ_GAP");
        assertThat(flags.get(0).detail().get("from").asLong()).isEqualTo(3L);
        assertThat(flags.get(0).detail().get("to").asLong()).isEqualTo(5L);
    }

    @Test
    void raisesTheGraveFlagOnlyForADisabledExtensionAndAReviewSignalForFilesChangingWhileSilent() {
        UUID other = UUID.randomUUID();
        when(events.findCaptureDisabledEvents(ATTEMPT_ID)).thenReturn(List.of(
                new AssessmentEventReadRepository.CaptureDisabledEvent(EVENT_ID, "extension-disabled", DETECTED_AT),
                new AssessmentEventReadRepository.CaptureDisabledEvent(other, "heartbeat-lost-while-editing",
                        DETECTED_AT.plusSeconds(60))));
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of());

        List<TimelineFlag> flags = evaluator.evaluate(ATTEMPT_ID);

        assertThat(flags).extracting(TimelineFlag::code)
                .containsExactly("CAPTURE_DISABLED", "CAPTURE_LOST_WHILE_FILES_CHANGED");
        assertThat(flags.get(0).category()).isEqualTo("EVIDENCE_INTEGRITY");
        assertThat(flags.get(0).evidenceEventIds()).containsExactly(EVENT_ID);
        assertThat(flags.get(0).detail().get("reason").asString()).isEqualTo("extension-disabled");
        assertThat(flags.get(0).detail().get("at").asString()).isEqualTo(DETECTED_AT.toString());
        assertThat(flags.get(1).evidenceEventIds()).containsExactly(other);
    }

    @Test
    void raisesNoCaptureDisabledFlagWhenThereIsNoFirmInterruption() {
        when(events.findCaptureDisabledEvents(ATTEMPT_ID)).thenReturn(List.of());
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of());

        assertThat(evaluator.evaluate(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void raisesAChainBreakFlagPerBrokenLinkWithTheEventAsEvidence() {
        when(events.findBrokenChainLinks(ATTEMPT_ID)).thenReturn(List.of(
                new AssessmentEventReadRepository.BrokenChainLink(SESSION_ID, EVENT_ID, 2)));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of());

        List<TimelineFlag> flags = evaluator.evaluate(ATTEMPT_ID);

        assertThat(flags).extracting(TimelineFlag::code).containsExactly("CHAIN_BREAK");
        assertThat(flags.get(0).severity()).isEqualTo("REVIEW");
        assertThat(flags.get(0).evidenceEventIds()).containsExactly(EVENT_ID);
        assertThat(flags.get(0).detail().get("sessionId").asString()).isEqualTo(SESSION_ID.toString());
        assertThat(flags.get(0).detail().get("seq").asLong()).isEqualTo(2L);
    }

    @Test
    void neverRaisesAClockSkewNote() {
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of());

        List<TimelineFlag> flags = evaluator.evaluate(ATTEMPT_ID);

        assertThat(flags).extracting(TimelineFlag::code).doesNotContain("CLOCK_SKEW");
        verify(events, never()).findBatchSkews(anyString());
    }

    @Test
    void raisesADeviceChangedFlagOnlyWhenTheInstallIdChangesAcrossASupersession() {
        UUID previousInstall = UUID.randomUUID();
        UUID newInstall = UUID.randomUUID();
        UUID previousSession = UUID.randomUUID();
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of(
                new EvidenceSessionReadRepository.StoredSession(previousSession, "ENDED", DETECTED_AT,
                        DETECTED_AT, previousInstall, null, null),
                new EvidenceSessionReadRepository.StoredSession(SESSION_ID, "ACTIVE", DETECTED_AT, null,
                        newInstall, previousSession, null)));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());

        List<TimelineFlag> flags = evaluator.evaluate(ATTEMPT_ID);

        assertThat(flags).extracting(TimelineFlag::code).containsExactly("DEVICE_CHANGED");
        assertThat(flags.get(0).category()).isEqualTo("REVIEW_SIGNAL");
        assertThat(flags.get(0).detail().get("previousInstallId").asString())
                .isEqualTo(previousInstall.toString());
        assertThat(flags.get(0).detail().get("newInstallId").asString()).isEqualTo(newInstall.toString());
    }

    @Test
    void doesNotRaiseDeviceChangedWhenTheSupersessionKeepsTheSameInstallId() {
        UUID install = UUID.randomUUID();
        UUID previousSession = UUID.randomUUID();
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of(
                new EvidenceSessionReadRepository.StoredSession(previousSession, "ENDED", DETECTED_AT,
                        DETECTED_AT, install, null, null),
                new EvidenceSessionReadRepository.StoredSession(SESSION_ID, "ACTIVE", DETECTED_AT, null,
                        install, previousSession, null)));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());

        assertThat(evaluator.evaluate(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void doesNotRaiseDeviceChangedOutsideASupersession() {
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of(
                new EvidenceSessionReadRepository.StoredSession(UUID.randomUUID(), "ACTIVE", DETECTED_AT,
                        null, UUID.randomUUID(), null, null),
                new EvidenceSessionReadRepository.StoredSession(SESSION_ID, "ACTIVE", DETECTED_AT,
                        null, UUID.randomUUID(), null, null)));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());

        assertThat(evaluator.evaluate(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void raisesNoImageFlagWhenEveryReportedToolchainDigestIsInTheSnapshot() {
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of(
                new EvidenceSessionReadRepository.StoredSession(SESSION_ID, "ACTIVE", DETECTED_AT, null, null, null,
                        snapshotWith(ALLOWED_DIGEST))));
        when(events.findEnvReportedDigests(ATTEMPT_ID)).thenReturn(List.of(
                new AssessmentEventReadRepository.EnvReportedDigest(EVENT_ID, SESSION_ID, ALLOWED_DIGEST),
                new AssessmentEventReadRepository.EnvReportedDigest(EVENT_ID, SESSION_ID,
                        ALLOWED_DIGEST.toUpperCase(Locale.ROOT))));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());

        assertThat(evaluator.evaluate(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void raisesAnImageDigestMismatchOnlyForTheToolchainOutsideTheSnapshot() {
        UUID offendingEvent = UUID.randomUUID();
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of(
                new EvidenceSessionReadRepository.StoredSession(SESSION_ID, "ACTIVE", DETECTED_AT, null, null, null,
                        snapshotWith(ALLOWED_DIGEST, OTHER_ALLOWED_DIGEST))));
        when(events.findEnvReportedDigests(ATTEMPT_ID)).thenReturn(List.of(
                new AssessmentEventReadRepository.EnvReportedDigest(EVENT_ID, SESSION_ID, ALLOWED_DIGEST),
                new AssessmentEventReadRepository.EnvReportedDigest(offendingEvent, SESSION_ID, OFFENDING_DIGEST)));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());

        List<TimelineFlag> flags = evaluator.evaluate(ATTEMPT_ID);

        assertThat(flags).extracting(TimelineFlag::code).containsExactly("IMAGE_DIGEST_MISMATCH");
        assertThat(flags.get(0).severity()).isEqualTo("REVIEW");
        assertThat(flags.get(0).evidenceEventIds()).containsExactly(offendingEvent);
        assertThat(flags.get(0).detail().get("sessionId").asString()).isEqualTo(SESSION_ID.toString());
        assertThat(flags.get(0).detail().get("reported")).hasSize(1);
        assertThat(flags.get(0).detail().get("reported").get(0).asString()).isEqualTo(OFFENDING_DIGEST);
        assertThat(flags.get(0).detail().get("expected")).hasSize(2);
        assertThat(flags.get(0).detail().get("expected").get(0).asString()).isEqualTo(ALLOWED_DIGEST);
        assertThat(flags.get(0).detail().get("expected").get(1).asString()).isEqualTo(OTHER_ALLOWED_DIGEST);
    }

    @Test
    void raisesOneImageFlagPerRunEvenWhenItDeclaresTheDigestTwice() {
        UUID started = UUID.randomUUID();
        UUID finished = UUID.randomUUID();
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of(
                new EvidenceSessionReadRepository.StoredSession(SESSION_ID, "ACTIVE", DETECTED_AT, null, null, null,
                        snapshotWith(ALLOWED_DIGEST))));
        when(events.findEnvReportedDigests(ATTEMPT_ID)).thenReturn(List.of());
        when(events.findRunReportedDigests(ATTEMPT_ID)).thenReturn(List.of(
                new AssessmentEventReadRepository.RunReportedDigest(started, SESSION_ID, "RUN_STARTED", "run-1",
                        OFFENDING_DIGEST),
                new AssessmentEventReadRepository.RunReportedDigest(finished, SESSION_ID, "RUN_FINISHED", "run-1",
                        OFFENDING_DIGEST)));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());

        List<TimelineFlag> flags = evaluator.evaluate(ATTEMPT_ID);

        assertThat(flags).extracting(TimelineFlag::code).containsExactly("IMAGE_DIGEST_MISMATCH");
        assertThat(flags.get(0).evidenceEventIds()).containsExactly(finished);
        assertThat(flags.get(0).detail().get("reported").get(0).asString()).isEqualTo(OFFENDING_DIGEST);
    }

    @Test
    void raisesTheImageFlagFromARunThatNeverFinished() {
        UUID started = UUID.randomUUID();
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of(
                new EvidenceSessionReadRepository.StoredSession(SESSION_ID, "ACTIVE", DETECTED_AT, null, null, null,
                        snapshotWith(ALLOWED_DIGEST))));
        when(events.findEnvReportedDigests(ATTEMPT_ID)).thenReturn(List.of());
        when(events.findRunReportedDigests(ATTEMPT_ID)).thenReturn(List.of(
                new AssessmentEventReadRepository.RunReportedDigest(started, SESSION_ID, "RUN_STARTED", "run-1",
                        OFFENDING_DIGEST)));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());

        List<TimelineFlag> flags = evaluator.evaluate(ATTEMPT_ID);

        assertThat(flags).extracting(TimelineFlag::code).containsExactly("IMAGE_DIGEST_MISMATCH");
        assertThat(flags.get(0).evidenceEventIds()).containsExactly(started);
    }

    @Test
    void raisesNoImageFlagWhenTheRunDigestIsInTheSnapshot() {
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of(
                new EvidenceSessionReadRepository.StoredSession(SESSION_ID, "ACTIVE", DETECTED_AT, null, null, null,
                        snapshotWith(ALLOWED_DIGEST))));
        when(events.findEnvReportedDigests(ATTEMPT_ID)).thenReturn(List.of());
        when(events.findRunReportedDigests(ATTEMPT_ID)).thenReturn(List.of(
                new AssessmentEventReadRepository.RunReportedDigest(EVENT_ID, SESSION_ID, "RUN_FINISHED", "run-1",
                        ALLOWED_DIGEST.toUpperCase(Locale.ROOT))));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());

        assertThat(evaluator.evaluate(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void raisesNoImageFlagWhenTheSessionHasNoSnapshot() {
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of(
                new EvidenceSessionReadRepository.StoredSession(SESSION_ID, "ACTIVE", DETECTED_AT, null, null, null,
                        null)));
        when(events.findEnvReportedDigests(ATTEMPT_ID)).thenReturn(List.of(
                new AssessmentEventReadRepository.EnvReportedDigest(EVENT_ID, SESSION_ID, OFFENDING_DIGEST)));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());

        assertThat(evaluator.evaluate(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void doesNotCompareTheDigestsOfASessionWithoutSnapshot() {
        UUID oldSession = UUID.randomUUID();
        UUID oldEvent = UUID.randomUUID();
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of(
                new EvidenceSessionReadRepository.StoredSession(oldSession, "ENDED", DETECTED_AT, DETECTED_AT,
                        null, null, null),
                new EvidenceSessionReadRepository.StoredSession(SESSION_ID, "ACTIVE", DETECTED_AT, null, null, null,
                        snapshotWith(ALLOWED_DIGEST))));
        when(events.findEnvReportedDigests(ATTEMPT_ID)).thenReturn(List.of(
                new AssessmentEventReadRepository.EnvReportedDigest(oldEvent, oldSession, OFFENDING_DIGEST)));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());

        assertThat(evaluator.evaluate(ATTEMPT_ID)).isEmpty();
    }

    private static String snapshotWith(String... digests) {
        StringBuilder toolchains = new StringBuilder();
        for (int index = 0; index < digests.length; index++) {
            if (index > 0) {
                toolchains.append(',');
            }
            toolchains.append("{\"alias\":\"toolchain-").append(index).append("\",\"image\":\"image-")
                    .append(index).append('@').append(digests[index]).append("\"}");
        }
        return "{\"schema_version\":1,\"toolchains\":[" + toolchains + "],\"services\":[]}";
    }

    @Test
    void raisesNoFlagAtAllWhenThereIsNoEvidence() {
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());
        when(events.findBrokenChainLinks(anyString())).thenReturn(List.of());
        when(sessions.findByAttempt(anyString())).thenReturn(List.of());
        when(gaps.findBySession(any())).thenReturn(List.of());

        assertThat(evaluator.evaluate(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void raisesNoGapFlagWhenEverythingWasReconciled() {
        when(sessions.findByAttempt(ATTEMPT_ID)).thenReturn(List.of(
                new EvidenceSessionReadRepository.StoredSession(SESSION_ID, "ACTIVE", DETECTED_AT, null, null, null, null)));
        when(gaps.findBySession(SESSION_ID)).thenReturn(List.of(
                new TrackedGap(AssessmentGap.sequence(SESSION_ID, new SeqRange(3, 5), DETECTED_AT),
                        GapStatus.RECONCILED)));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());

        assertThat(evaluator.evaluate(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void raisesPushWithoutTelemetryForEachSilentAcceptedPush() {
        when(gitCorrelation.analyze(ATTEMPT_ID)).thenReturn(new GitEvidenceCorrelationService.GitEvidenceAnalysis(
                java.util.Map.of(), List.of(new GitEvidenceCorrelationService.PushAnalysis(EVENT_ID,
                        true, 3, 1, 0, 0, List.of(), List.of(), List.of()))));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());
        when(sessions.findByAttempt(anyString())).thenReturn(List.of());

        List<TimelineFlag> flags = evaluator.evaluate(ATTEMPT_ID);

        assertThat(flags).extracting(TimelineFlag::code).containsExactly("PUSH_WITHOUT_TELEMETRY",
                "UNEXPLAINED_DIFF_LINES");
        assertThat(flags.get(0).evidenceEventIds()).containsExactly(EVENT_ID);
        assertThat(flags.get(0).detail().get("windowSeconds").asLong()).isEqualTo(300L);
    }

    @Test
    void raisesUnexplainedDiffWithTheObservedShortfall() {
        UUID fileEvent = UUID.randomUUID();
        UUID ptyEvent = UUID.randomUUID();
        when(gitCorrelation.analyze(ATTEMPT_ID)).thenReturn(new GitEvidenceCorrelationService.GitEvidenceAnalysis(
                java.util.Map.of(), List.of(new GitEvidenceCorrelationService.PushAnalysis(EVENT_ID,
                        true, 8, 3, 5, 1, List.of(ptyEvent, fileEvent), List.of(), List.of(fileEvent)))));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());
        when(sessions.findByAttempt(anyString())).thenReturn(List.of());

        List<TimelineFlag> flags = evaluator.evaluate(ATTEMPT_ID);

        assertThat(flags).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("UNEXPLAINED_DIFF_LINES");
            assertThat(flag.evidenceEventIds()).containsExactly(EVENT_ID, fileEvent);
            assertThat(flag.detail().get("unexplainedAddedLines").asInt()).isEqualTo(3);
            assertThat(flag.detail().get("unexplainedRemovedLines").asInt()).isEqualTo(2);
        });
    }

    @Test
    void raisesUnexplainedDiffForATreeHashChangeWithoutAFileEvent() {
        UUID batchId = UUID.randomUUID();
        when(events.findTreeHashChangesWithoutFileEvents(ATTEMPT_ID)).thenReturn(List.of(
                new AssessmentEventReadRepository.TreeHashChange(batchId, EVENT_ID)));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());
        when(sessions.findByAttempt(anyString())).thenReturn(List.of());

        List<TimelineFlag> flags = evaluator.evaluate(ATTEMPT_ID);

        assertThat(flags).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("UNEXPLAINED_DIFF_LINES");
            assertThat(flag.evidenceEventIds()).containsExactly(EVENT_ID);
            assertThat(flag.detail().get("reason").asString())
                    .isEqualTo("TREE_HASH_CHANGED_WITHOUT_FILE_EVENT");
            assertThat(flag.detail().get("batchId").asString()).isEqualTo(batchId.toString());
        });
    }

    @Test
    void drawsNoLineConclusionFromAnIncompleteProviderDiff() {
        when(gitCorrelation.analyze(ATTEMPT_ID)).thenReturn(new GitEvidenceCorrelationService.GitEvidenceAnalysis(
                java.util.Map.of(), List.of(new GitEvidenceCorrelationService.PushAnalysis(EVENT_ID,
                        false, 8, 3, 0, 0, List.of(EVENT_ID), List.of(), List.of()))));
        when(events.findEgressBlockedEvents(anyString())).thenReturn(List.of());
        when(sessions.findByAttempt(anyString())).thenReturn(List.of());

        assertThat(evaluator.evaluate(ATTEMPT_ID)).isEmpty();
    }
}
