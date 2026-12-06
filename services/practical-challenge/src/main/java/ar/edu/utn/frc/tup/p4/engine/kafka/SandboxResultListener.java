package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.RegradeResultHandler;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineRecoveryRequested;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineRunner;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRunner;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewService;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineRecoveryRequested;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineRunner;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineService;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRecoveryRequested;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRunner;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewService;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;


import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Consumer of the way back: it listens to the sandbox topic of the bus and,
 * for the {@code EXECUTION_COMPLETED} notices, completes the partial
 * correction of the run. The notice is a claim check: it only says which run
 * finished and how, so for a {@code COMPLETED} run the full result is fetched
 * from the sandbox first. A run cut short ({@code TIMEOUT}, {@code MEMORY_LIMIT})
 * is graded as such, with nothing to fetch. A run the sandbox announced but does not know
 * ({@code 404}) is left partial for the sweeper, not retried or parked. A sandbox failure
 * ({@code INTERNAL_ERROR}) is not graded at all, because it says nothing about the student's code: the
 * correction is closed at once as an environment failure, the same closure the sweeper gives it when it
 * reads the failed run, so the student does not wait for the next sweep. Only
 * registered in {@code kafka} mode, so the synchronous mode needs no broker.
 * A record that cannot be processed is retried and then parked in the dead
 * letter topic by the error handler of {@code SandboxKafkaConfiguration},
 * never left blocking the partition.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.CognitiveComplexity"})
public class SandboxResultListener {

    /**
     * Where the topic and the event type are configured.
     */
    private final EngineKafkaProperties kafkaProperties;

    /**
     * Sandbox client properties, including the schema mode.
     */
    private final SandboxClientProperties clientProperties;

    /**
     * Validates the notice and turns the bodies into the engine's terms.
     */
    private final SandboxResultAdapter adapter;

    /**
     * Reads the full result of a finished run.
     */
    private final SandboxResultClient resultClient;

    /**
     * Completes the partial correction.
     */
    private final SandboxResultProcessor processor;

    /**
     * Closes the teacher re-corrections. It is asked first: a notice of a re-correction is handled there
     * and never reaches {@link SandboxResultProcessor}; any other notice follows the ordinary path.
     */
    private final RegradeResultHandler regradeResults;

    /** Log message when sandbox answers 404 for an announced execution. */
    private static final String UNKNOWN_RUN_LOG =
            "The sandbox announced run {} but does not know it: its correction stays partial for the sweeper";

    /** Runs against the original code of bug-fixing challenges. */
    private BugFixBaselineService bugFixBaselines;

    /** Lifecycle of editor preview executions. */
    private BugFixPreviewService bugFixPreviews;

    /** Runs against the starter of refactoring challenges. */
    private RefactoringBaselineService refactoringBaselines;

    /** Lifecycle of refactoring editor previews. */
    private RefactoringPreviewService refactoringPreviews;

    /** Persisted owner of an announced run, used to reject an event stamped with another organization. */
    private SandboxOrganizationResolver organizations;

    /**
     * Wires the persisted-owner check without requiring it in isolated listener tests.
     * @param resolver the persisted owner lookup of a sandbox run
     */
    @Autowired(required = false)
    public void setOrganizations(SandboxOrganizationResolver resolver) {
        this.organizations = resolver;
    }

    /**
     * Wires original-code runs without requiring them in isolated listener tests.
     * @param baselines the runs against the original code
     */
    @Autowired(required = false)
    public void setBugFixBaselines(BugFixBaselineService baselines) {
        this.bugFixBaselines = baselines;
    }

    /**
     * Wires the preview lifecycle for completion events.
     * @param previews persistent editor preview runs
     */
    @Autowired(required = false)
    public void setBugFixPreviews(BugFixPreviewService previews) {
        this.bugFixPreviews = previews;
    }

    /**
     * Wires refactoring starter runs without requiring them in isolated tests.
     * @param baselines the runs against the starter
     */
    @Autowired(required = false)
    public void setRefactoringBaselines(RefactoringBaselineService baselines) {
        this.refactoringBaselines = baselines;
    }

    /**
     * Wires the refactoring preview lifecycle for completion events.
     * @param previews persistent editor preview runs
     */
    @Autowired(required = false)
    public void setRefactoringPreviews(RefactoringPreviewService previews) {
        this.refactoringPreviews = previews;
    }

    /**
     * Handles one event of the sandbox topic.
     * @param event the event, in the envelope of the bus
     */
    @KafkaListener(
            topics = "${app.engine.kafka.result-topic:sandbox.events}",
            groupId = "${app.engine.kafka.group-id:practical-challenge-service}",
            containerFactory = SandboxKafkaConfiguration.CONTAINER_FACTORY)
    public void onEvent(EventEnvelope<SandboxExecutionCompletedPayload> event) {
        if (event == null || !kafkaProperties.getResultEventType().equals(event.eventType())) {
            log.debug("Event ignored: it is not a {}", kafkaProperties.getResultEventType());
            return;
        }
        SandboxExecutionNotice notice = adapter.toNotice(event.payload());
        requireSameOrganization(event.organizationId(), notice.getExecutionId());
        if (regradeResults.handleIfRegrade(notice)) {
            return;
        }
        String attemptId = notice.getAttemptId();
        String executionId = notice.getExecutionId();
        boolean baselineByCorrelation = bugFixBaselines != null && attemptId != null
                && attemptId.startsWith(BugFixBaselineRunner.CORRELATION_PREFIX);
        boolean previewByCorrelation = bugFixPreviews != null && attemptId != null
                && attemptId.startsWith(BugFixPreviewRunner.CORRELATION_PREFIX);
        if (bugFixPreviews != null && (previewByCorrelation || bugFixPreviews.isAwaiting(executionId))) {
            completePreview(notice, correlationOf(attemptId, BugFixPreviewRunner.CORRELATION_PREFIX));
            return;
        }
        if (bugFixBaselines != null && (baselineByCorrelation || bugFixBaselines.isAwaiting(executionId))) {
            completeBaseline(notice, correlationOf(attemptId, BugFixBaselineRunner.CORRELATION_PREFIX));
            return;
        }
        boolean refactoringBaselineByCorrelation = refactoringBaselines != null && attemptId != null
                && attemptId.startsWith(RefactoringBaselineRunner.CORRELATION_PREFIX);
        boolean refactoringPreviewByCorrelation = refactoringPreviews != null && attemptId != null
                && attemptId.startsWith(RefactoringPreviewRunner.CORRELATION_PREFIX);
        if (refactoringPreviews != null
                && (refactoringPreviewByCorrelation || refactoringPreviews.isAwaiting(executionId))) {
            completeRefactoringPreview(notice,
                    correlationOf(attemptId, RefactoringPreviewRunner.CORRELATION_PREFIX));
            return;
        }
        if (refactoringBaselines != null
                && (refactoringBaselineByCorrelation || refactoringBaselines.isAwaiting(executionId))) {
            completeRefactoringBaseline(notice,
                    correlationOf(attemptId, RefactoringBaselineRunner.CORRELATION_PREFIX));
            return;
        }
        switch (notice.getStatus()) {
            case COMPLETED -> completeFromResult(notice.getExecutionId());
            case TIMEOUT, MEMORY_LIMIT -> processor.process(adapter.cutShort(notice.getExecutionId()));
            // INTERNAL_ERROR, the only other terminal status: never graded, closed as an environment failure
            default -> {
                log.warn("Run {} failed inside the sandbox: not graded, closed as an environment failure",
                        notice.getExecutionId());
                processor.process(adapter.environmentFailure(notice.getExecutionId()));
            }
        }
    }

    /**
     * Rejects an event stamped with an organization other than the persisted owner of its run, so
     * the container retries it and finally dead-letters it. Events without an organization (legacy
     * producers) and runs not stored yet are not blocked here.
     * @param eventOrganization organization stamped on the envelope, or null
     * @param executionId execution announced by the event
     */
    private void requireSameOrganization(UUID eventOrganization, String executionId) {
        if (eventOrganization == null || organizations == null) {
            return;
        }
        organizations.findExecutionOrganization(executionId).ifPresent(owner -> {
            if (!owner.equals(eventOrganization)) {
                throw new IllegalStateException("The event organization does not match the run owner");
            }
        });
    }

    /**
     * Reads the durable correlation of the run, when the notice carries one.
     * @param attemptId correlation carried by the notice
     * @param prefix correlation prefix of the expected run kind
     * @return the correlation to validate, or {@code null} to resolve by execution id
     */
    private static String correlationOf(String attemptId, String prefix) {
        return attemptId != null && attemptId.startsWith(prefix) ? attemptId : null;
    }

    private void completePreview(SandboxExecutionNotice notice, String correlationId) {
        switch (notice.getStatus()) {
            case COMPLETED -> fetchResult(notice.getExecutionId(), correlationId).ifPresent(result -> {
                if (!bugFixPreviews.recordSandboxAnswerByCorrelation(notice.getAttemptId(), result)) {
                    bugFixPreviews.recordAnswer(notice.getExecutionId(), result.isGraded()
                            ? BaselineOutcome.of(result.getRunnerResult())
                            : BaselineOutcome.failed(result.getUngradedFeedback()));
                }
            });
            case TIMEOUT, MEMORY_LIMIT -> completePreviewByCorrelation(notice,
                    BaselineOutcome.failed(BugFixBaselineService.CUT_SHORT));
            default -> completePreviewByCorrelation(notice,
                    BaselineOutcome.failed(BugFixBaselineService.SANDBOX_FAILED));
        }
    }

    private void completePreviewByCorrelation(SandboxExecutionNotice notice,
            BaselineOutcome outcome) {
        if (!bugFixPreviews.recordOutcomeByCorrelation(notice.getAttemptId(), outcome)) {
            bugFixPreviews.recordAnswer(notice.getExecutionId(), outcome);
        }
    }

    /**
     * Re-reads a terminal sandbox answer when its original completion notice was lost.
     * @param recovery the recovery request event
     */
    @EventListener
    public void onRecoveryRequested(BugFixBaselineRecoveryRequested recovery) {
        fetchResult(recovery.executionId()).ifPresent(result -> {
            if (!isTerminalBaselineResult(result)) {
                log.debug("Sandbox result for baseline {} is not complete yet", recovery.baselineId());
                return;
            }
            SandboxResult correlated = adapter.withAttemptId(result,
                    BugFixBaselineRunner.CORRELATION_PREFIX + recovery.baselineId());
            bugFixBaselines.recordSandboxAnswerByCorrelation(correlated.getAttemptId(), correlated);
        });
    }

    /**
     * Re-reads a terminal sandbox answer for a refactoring baseline when its
     * original completion notice was lost.
     * @param recovery the recovery request event
     */
    @EventListener
    public void onRefactoringRecoveryRequested(RefactoringBaselineRecoveryRequested recovery) {
        fetchResult(recovery.executionId()).ifPresent(result -> {
            if (!isTerminalBaselineResult(result) || result.getRunnerResult() == null) {
                log.debug("Sandbox result for refactoring baseline {} is not complete yet", recovery.baselineId());
                return;
            }
            SandboxResult correlated = adapter.withAttemptId(result,
                    RefactoringBaselineRunner.CORRELATION_PREFIX + recovery.baselineId());
            refactoringBaselines.recordSandboxAnswerByCorrelation(correlated.getAttemptId(),
                    recovery.executionId(), correlated.getRunnerResult());
        });
    }

    /**
     * Re-reads a terminal sandbox answer for a refactoring preview when its
     * original completion notice was lost.
     * @param recovery the recovery request event
     */
    @EventListener
    public void onRefactoringPreviewRecoveryRequested(RefactoringPreviewRecoveryRequested recovery) {
        if (refactoringPreviews == null) {
            return;
        }
        fetchResult(recovery.executionId()).ifPresent(result -> {
            if (!isTerminalPreviewResult(result)) {
                log.debug("Sandbox result for refactoring preview {} is not complete yet", recovery.previewId());
                return;
            }
            refactoringPreviews.recordAnswer(recovery.executionId(), result.getRunnerResult());
        });
    }

    /** Recovers a dispatched bug-fix preview without submitting another execution.
     * @param recovery persisted preview and execution identifiers
     */
    @EventListener
    public void onBugFixPreviewRecoveryRequested(
            ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRecoveryRequested recovery) {
        if (bugFixPreviews == null) {
            return;
        }
        fetchResult(recovery.executionId()).ifPresent(result -> {
            if (isTerminalPreviewResult(result)) {
                bugFixPreviews.recordSandboxAnswerByCorrelation(
                        BugFixPreviewRunner.CORRELATION_PREFIX + recovery.previewId(), result);
            }
        });
    }

    /**
     * A preview ends either with a complete suite or with a compilation error that no test can follow.
     * @param result the sandbox answer fetched for the execution
     * @return whether the answer is final and can be recorded
     */
    private static boolean isTerminalPreviewResult(SandboxResult result) {
        return result.isGraded() && result.getRunnerResult() != null
                && (result.getRunnerResult().getCompilationError() != null || isTerminalBaselineResult(result));
    }

    private static boolean isTerminalBaselineResult(SandboxResult result) {
        if (!result.isGraded() || result.getRunnerResult() == null || result.getRunnerResult().getCases() == null
                || result.getRunnerResult().getCases().isEmpty()) {
            return false;
        }
        return result.getRunnerResult().getSuites().stream().allMatch(suite -> suite.completed());
    }

    private void completeBaseline(SandboxExecutionNotice notice, String correlationId) {
        String executionId = notice.getExecutionId();
        switch (notice.getStatus()) {
            case COMPLETED -> fetchResult(executionId, correlationId)
                    .map(result -> adapter.withAttemptId(result, notice.getAttemptId()))
                    .ifPresent(result -> {
                        if (!bugFixBaselines.recordSandboxAnswerByCorrelation(notice.getAttemptId(), result)) {
                            bugFixBaselines.recordSandboxAnswer(executionId, result);
                        }
                    });
            case TIMEOUT, MEMORY_LIMIT -> completeBaselineByCorrelation(notice,
                    BaselineOutcome.failed(BugFixBaselineService.CUT_SHORT));
            default -> completeBaselineByCorrelation(notice,
                    BaselineOutcome.failed(BugFixBaselineService.SANDBOX_FAILED));
        }
    }

    private void completeBaselineByCorrelation(SandboxExecutionNotice notice,
            BaselineOutcome outcome) {
        if (!bugFixBaselines.recordOutcomeByCorrelation(notice.getAttemptId(), outcome)) {
            if (notice.getStatus() == SandboxExecutionStatus.TIMEOUT
                    || notice.getStatus() == SandboxExecutionStatus.MEMORY_LIMIT) {
                bugFixBaselines.recordCutShort(notice.getExecutionId());
            } else {
                bugFixBaselines.recordSandboxFailure(notice.getExecutionId());
            }
        }
    }

    private void completeRefactoringPreview(SandboxExecutionNotice notice, String correlationId) {
        switch (notice.getStatus()) {
            case COMPLETED -> fetchResult(notice.getExecutionId(), correlationId).ifPresent(result -> {
                if (result.isGraded() && result.getRunnerResult() != null) {
                    if (!refactoringPreviews.recordSandboxAnswerByCorrelation(notice.getAttemptId(),
                            notice.getExecutionId(), result.getRunnerResult())) {
                        refactoringPreviews.recordAnswer(notice.getExecutionId(), result.getRunnerResult());
                    }
                } else {
                    var outcome = ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome.failed(
                            "The sandbox could not grade the preview: " + result.getUngradedFeedback());
                    if (!refactoringPreviews.recordOutcomeByCorrelation(notice.getAttemptId(),
                            notice.getExecutionId(), outcome)) {
                        refactoringPreviews.recordAnswer(notice.getExecutionId(), outcome);
                    }
                }
            });
            case TIMEOUT, MEMORY_LIMIT -> completeRefactoringPreviewByCorrelation(notice,
                    ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome.failed(
                            ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome.CUT_SHORT));
            default -> completeRefactoringPreviewByCorrelation(notice,
                    ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome.failed(
                            RefactoringBaselineService.SANDBOX_FAILED));
        }
    }

    private void completeRefactoringPreviewByCorrelation(SandboxExecutionNotice notice,
            ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome outcome) {
        if (!refactoringPreviews.recordOutcomeByCorrelation(notice.getAttemptId(),
                notice.getExecutionId(), outcome)) {
            refactoringPreviews.recordAnswer(notice.getExecutionId(), outcome);
        }
    }

    private void completeRefactoringBaseline(SandboxExecutionNotice notice, String correlationId) {
        switch (notice.getStatus()) {
            case COMPLETED -> fetchResult(notice.getExecutionId(), correlationId).ifPresent(result -> {
                if (result.isGraded() && result.getRunnerResult() != null) {
                    if (!refactoringBaselines.recordSandboxAnswerByCorrelation(notice.getAttemptId(),
                            notice.getExecutionId(), result.getRunnerResult())) {
                        refactoringBaselines.recordSandboxAnswer(notice.getExecutionId(), result.getRunnerResult());
                    }
                } else {
                    failRefactoringBaseline(notice, "The sandbox could not grade the starter"
                            + (result.getUngradedFeedback() == null ? "" : ": " + result.getUngradedFeedback()));
                }
            });
            case TIMEOUT, MEMORY_LIMIT -> failRefactoringBaseline(notice,
                    ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome.CUT_SHORT);
            default -> failRefactoringBaseline(notice,
                    RefactoringBaselineService.SANDBOX_FAILED);
        }
    }

    private void failRefactoringBaseline(SandboxExecutionNotice notice, String reason) {
        String baselineId = baselineIdOf(notice);
        if (baselineId != null
                && refactoringBaselines.recordFailure(baselineId, notice.getExecutionId(), reason)) {
            return;
        }
        refactoringBaselines.recordFailureByExecutionId(notice.getExecutionId(), reason);
    }

    private static String baselineIdOf(SandboxExecutionNotice notice) {
        String attemptId = notice.getAttemptId();
        return attemptId != null && attemptId.startsWith(RefactoringBaselineRunner.CORRELATION_PREFIX)
                ? attemptId.substring(RefactoringBaselineRunner.CORRELATION_PREFIX.length()) : null;
    }

    private void completeFromResult(String executionId) {
        if (!processor.hasPending(executionId)) {
            log.info("Notice ignored: run {} has no partial correction", executionId);
            return;
        }
        ResultSchema schema = ResultSchema.of(clientProperties.getResultSchema());
        if (schema == ResultSchema.V1) {
            completeFromResultV1(executionId);
        } else if (schema == ResultSchema.V2) {
            completeFromResultV2(executionId);
        } else {
            completeFromGradingJob(executionId);
        }
    }

    private Optional<SandboxResult> fetchResult(String executionId) {
        return fetchResult(executionId, null);
    }

    private Optional<SandboxResult> fetchResult(String executionId, String correlationId) {
        ResultSchema schema = ResultSchema.of(clientProperties.getResultSchema());
        boolean correlated = correlationId != null;
        try {
            if (schema == ResultSchema.V1) {
                return Optional.of(adapter.toResult(executionId, correlated
                        ? resultClient.fetchResult(executionId, correlationId)
                        : resultClient.fetchResult(executionId)));
            }
            if (schema == ResultSchema.V2) {
                return Optional.of(adapter.toResultV2(executionId, correlated
                        ? resultClient.fetchNormalizedResult(executionId, correlationId)
                        : resultClient.fetchNormalizedResult(executionId)));
            }
            return Optional.of(adapter.toResultGradingJob(executionId, correlated
                    ? resultClient.fetchGradingJobResult(executionId, correlationId)
                    : resultClient.fetchGradingJobResult(executionId)));
        } catch (SandboxResultNotFoundException notKnown) {
            log.warn(UNKNOWN_RUN_LOG, executionId);
            return Optional.empty();
        }
    }

    private void completeFromGradingJob(String executionId) {
        SandboxGradingJobPayload body;
        try {
            body = resultClient.fetchGradingJobResult(executionId);
        } catch (SandboxResultNotFoundException notKnown) {
            // Not an error to retry or park: the correction stays partial and the sweeper recovers it
            log.warn(UNKNOWN_RUN_LOG, executionId);
            return;
        }
        processor.process(adapter.toResultGradingJob(executionId, body));
    }

    private void completeFromResultV1(String executionId) {
        SandboxExecutionResultPayload body;
        try {
            body = resultClient.fetchResult(executionId);
        } catch (SandboxResultNotFoundException notKnown) {
            // Not an error to retry or park: the correction stays partial and the sweeper recovers it
            log.warn(UNKNOWN_RUN_LOG, executionId);
            return;
        }
        processor.process(adapter.toResult(executionId, body));
    }

    private void completeFromResultV2(String executionId) {
        SandboxNormalizedResultPayload body;
        try {
            body = resultClient.fetchNormalizedResult(executionId);
        } catch (SandboxResultNotFoundException notKnown) {
            // Not an error to retry or park: the correction stays partial and the sweeper recovers it
            log.warn(UNKNOWN_RUN_LOG, executionId);
            return;
        }
        processor.process(adapter.toResultV2(executionId, body));
    }
}
