package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.authz.OrganizationJobContext;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.AttemptRegradeService;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatch;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItem;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestReasonCode;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestRubricMode;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.engine.dispatch.WebStackNotDispatchableException;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Hands the queued attempts of the retest batches to the re-correction runners, a few at a time, so asking
 * for a batch of a whole course never holds the request nor floods the sandbox.
 *
 * <p>An item is taken with one conditional update, so two instances never run the same attempt. An item
 * that was taken and never finished, because the instance stopped, goes back to the queue after the claim
 * timeout. The organization of every batch is stored on its row and the runners read only persisted rows,
 * so the worker needs no request context. The result of a run does not pass through here: it is the one of
 * the re-correction row, closed by the same code that closes any re-correction.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.regrade", name = "enabled", havingValue = "true")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class RetestDispatcher {

    /** Persistence of the batches. */
    private final RetestRepository retests;

    /** Runs one attempt again through the re-correction runners. */
    private final AttemptRegradeService regrades;

    /** Time source for the claims. */
    private final Clock clock;

    /** Most attempts handed to the runners in one run. */
    private final int batchSize;

    /** How long a taken item may stay unfinished before it goes back to the queue. */
    private final Duration claimTimeout;

    /** How long a run may wait for its result before it is declared lost. */
    private final Duration pendingWait;

    /** Gives a first grade to an attempt that has none; null where the remote sandbox does not run. */
    private FirstGradeStarter firstGradeStarter;

    /** Starts the AI reinference a batch asked for; null in a context without the retest service. */
    private ChallengeRetestService retestService;

    /** Tells the professor that a batch finished; null in a context without the event bus. */
    private RetestFinishedAnnouncer finishedAnnouncer;

    /**
     * Creates the dispatcher.
     * @param retestRepository persistence of the batches
     * @param regradeService runs one attempt again
     * @param timeSource time source
     * @param size most attempts per run
     * @param claimTimeoutMinutes minutes a taken item may stay unfinished
     * @param pendingWaitMinutes minutes a run may wait for its result, the one of the re-corrections
     */
    public RetestDispatcher(RetestRepository retestRepository, AttemptRegradeService regradeService,
            Clock timeSource, @Value("${app.retest.batch-size:5}") int size,
            @Value("${app.retest.claim-timeout-minutes:10}") long claimTimeoutMinutes,
            @Value("${app.regrade.pending-wait-minutes:30}") long pendingWaitMinutes) {
        this.retests = retestRepository;
        this.regrades = regradeService;
        this.clock = timeSource;
        this.batchSize = size;
        this.claimTimeout = Duration.ofMinutes(claimTimeoutMinutes);
        this.pendingWait = Duration.ofMinutes(pendingWaitMinutes);
    }

    /**
     * Wires the starter of first grades, present only where the remote sandbox runs.
     * @param starter the starter
     */
    @Autowired(required = false)
    public void setFirstGradeStarter(FirstGradeStarter starter) {
        this.firstGradeStarter = starter;
    }

    /**
     * Wires the announcer of finished batches.
     * @param announcer the announcer
     */
    @Autowired(required = false)
    public void setFinishedAnnouncer(RetestFinishedAnnouncer announcer) {
        this.finishedAnnouncer = announcer;
    }

    /**
     * Wires the retest service, which starts the AI reinference of the attempts a batch waits for.
     * @param service the retest service
     */
    @Autowired(required = false)
    public void setRetestService(ChallengeRetestService service) {
        this.retestService = service;
    }

    /** Runs one pass over the queue. */
    @Scheduled(initialDelayString = "${app.retest.initial-delay:PT15S}",
            fixedDelayString = "${app.retest.interval:PT10S}")
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public void dispatchQueued() {
        try {
            runOnce();
        } catch (RuntimeException failure) {
            log.error("Retest dispatch failed: {}", failure.toString(), failure);
        }
    }

    /**
     * Declares the lost runs, releases the stale claims, takes the next items and runs each one.
     * @return how many attempts were handed to the runners
     */
    int runOnce() {
        Instant now = clock.instant();
        int lost = retests.markLostRuns(now.minus(pendingWait), now);
        if (lost > 0) {
            log.warn("Retest dispatch declared {} run(s) lost: their result did not arrive in time", lost);
        }
        int released = retests.releaseStaleClaims(now.minus(claimTimeout));
        if (released > 0) {
            log.warn("Retest dispatch gave back {} item(s) that a worker took and never finished", released);
        }
        List<RetestItem> taken = retests.claimQueued(batchSize, now);
        int dispatched = 0;
        for (RetestItem item : taken) {
            log.info("Retest item {} of batch {} for attempt {} (organization {}) claimed",
                    item.itemId(), item.batchId(), item.attemptId(), item.organizationId());
            dispatched += dispatchOne(item) ? 1 : 0;
        }
        authorizeAiOfLaunchedBatches();
        announceFinishedBatches();
        return dispatched;
    }

    /**
     * Starts the AI reinference of the attempts whose sandbox run said it is needed, on behalf of the professor who
     * asked for each batch: asking for a retest authorizes its AI spend. Each batch runs under its own organization
     * and a failure stays with that batch.
     */
    @SuppressWarnings({"PMD.AvoidCatchingGenericException", "PMD.AvoidInstantiatingObjectsInLoops"})
    private void authorizeAiOfLaunchedBatches() {
        if (retestService == null) {
            return;
        }
        for (RetestBatch batch : retests.findBatchesAwaitingAi(clock.instant())) {
            OrganizationJobContext context = new OrganizationJobContext(batch.organizationId(), null,
                    Set.of(batch.batchId()), "retest-ai:" + batch.batchId());
            try {
                int started = retestService.authorizeOnBehalfOfRequester(batch);
                if (started > 0) {
                    log.info("Retest batch {} (organization {}) started the AI reinference of {} attempt(s)",
                            batch.batchId(), context.organizationId(), started);
                }
            } catch (RuntimeException failure) {
                log.warn("Retest batch {} (organization {}) could not start its AI reinference: {}",
                        batch.batchId(), context.organizationId(), failure.toString());
            }
        }
    }

    /**
     * Queues the event that tells the professor a batch finished, once per batch: the batches that are open and not
     * announced yet are read with their summary and the finished ones are handed to the announcer, which marks and
     * queues in one transaction. A failure stays with its batch.
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void announceFinishedBatches() {
        if (retestService == null || finishedAnnouncer == null) {
            return;
        }
        for (RetestBatch batch : retests.findBatchesToAnnounce()) {
            try {
                RetestSummary summary = retestService.viewOf(batch).summary();
                if (summary.finished() && finishedAnnouncer.announce(batch, summary)) {
                    log.info("Retest batch {} (organization {}) finished: its professor was announced",
                            batch.batchId(), batch.organizationId());
                }
            } catch (RuntimeException failure) {
                log.warn("Retest batch {} (organization {}) could not be announced as finished: {}",
                        batch.batchId(), batch.organizationId(), failure.toString());
            }
        }
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private boolean dispatchOne(RetestItem item) {
        Optional<RetestBatch> batch = retests.findBatchById(item.batchId());
        if (batch.isEmpty()) {
            fail(item, RetestReasonCode.DISPATCH_FAILED, "the batch of the item does not exist");
            return false;
        }
        try {
            boolean firstGrade = item.gradingKind() == RetestGradingKind.FIRST
                    || (item.gradingKind() == RetestGradingKind.PLAN && item.previousQuality() == null);
            boolean linked = firstGrade ? startFirstGrade(item, batch.get()) : startRetest(item, batch.get());
            if (!linked) {
                log.warn("Retest item {} was no longer claimed when its run started", item.itemId());
            }
            return true;
        } catch (WebStackNotDispatchableException notDispatchable) {
            log.warn("Retest item {} of batch {} (organization {}) cannot be dispatched without running its web "
                    + "stack as a console: {}", item.itemId(), item.batchId(), item.organizationId(),
                    notDispatchable.getMessage());
            fail(item, RetestReasonCode.WEB_STACK_NOT_DISPATCHABLE, notDispatchable.getMessage());
            return false;
        } catch (RuntimeException failure) {
            log.warn("Retest item {} of batch {} (organization {}) for attempt {} could not be dispatched: {}",
                    item.itemId(), item.batchId(), item.organizationId(), item.attemptId(), failure.toString(),
                    failure);
            fail(item, RetestReasonCode.DISPATCH_FAILED, failure.toString());
            return false;
        }
    }

    private boolean startRetest(RetestItem item, RetestBatch batch) {
        boolean currentRubric = batch.rubricMode() == RetestRubricMode.CURRENT
                && item.gradingKind() == RetestGradingKind.ENGINE;
        AttemptRegrade regrade = regrades.requestRetest(item.attemptId(), batch.requestedBy(), currentRubric,
                batch.testsSha());
        boolean linked = retests.markDispatched(item.itemId(), regrade.regradeId());
        log.info("Retest item {} of batch {} for attempt {} (organization {}) dispatched to regrade {}",
                item.itemId(), item.batchId(), item.attemptId(), item.organizationId(), regrade.regradeId());
        if (regrade.status() != RegradeStatus.PENDING) {
            log.info("Retest regrade {} finished with status {} for item {} of batch {} for attempt {}"
                    + " (organization {})", regrade.regradeId(), regrade.status(), item.itemId(), item.batchId(),
                    item.attemptId(), item.organizationId());
        }
        return linked;
    }

    private boolean startFirstGrade(RetestItem item, RetestBatch batch) {
        if (firstGradeStarter == null) {
            throw new IllegalStateException("First grades need the remote sandbox");
        }
        UUID correction = firstGradeStarter.start(item.attemptId(), item.itemId(), batch.testsSha());
        boolean linked = retests.markDispatchedFirst(item.itemId(), correction);
        log.info("Retest item {} of batch {} for attempt {} (organization {}) dispatched to correction {}",
                item.itemId(), item.batchId(), item.attemptId(), item.organizationId(), correction);
        return linked;
    }

    private void fail(RetestItem item, RetestReasonCode reason, String detail) {
        retests.moveWithDetail(item.itemId(), RetestItemStatus.CLAIMED, RetestItemStatus.FAILED, reason, null, detail);
    }
}
