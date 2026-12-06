package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorFailedRunsPort;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorHintProperties;

import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Progressive hint ladder of the Socratic tutor. A conversation (one per attempt) starts at step 1; the
 * clock of a step starts at the first question and the next step unlocks when the time on the step passes
 * {@code unlock-after} or when enough runs failed since. At most one step is unlocked per question, and the
 * step never goes down.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class TutorHintLadder {

    /** First step: the idea. */
    public static final int FIRST_STEP = 1;

    /** Attempts, the owner of the stored step. */
    private final AttemptJpaRepository attempts;

    /** Failed runs since a moment. */
    private final TutorFailedRunsPort failedRuns;

    /** Unlock thresholds. */
    private final TutorHintProperties properties;

    /**
     * Creates the ladder.
     * @param attemptRepository attempts
     * @param failedRunsPort failed run counter
     * @param hintProperties unlock thresholds
     */
    public TutorHintLadder(AttemptJpaRepository attemptRepository, TutorFailedRunsPort failedRunsPort,
            TutorHintProperties hintProperties) {
        this.attempts = attemptRepository;
        this.failedRuns = failedRunsPort;
        this.properties = hintProperties;
    }

    /**
     * What a question decided about the ladder; nothing is stored until {@link #commit} runs.
     *
     * @param step the step the tutor may reach for this question
     * @param raiseTo the step to store, or 0 when the stored step stays
     * @param startClock whether this question starts the clock of the step
     */
    public record Decision(int step, int raiseTo, boolean startClock) {
    }

    /**
     * Decides the hint step of the question being sent. It only reads: the update is written by {@link #commit}
     * once the attempt row is locked after the provider call, so a tutor call in flight never holds that row.
     * @param attempt the attempt, loaded by the caller
     * @param now the instant of the question
     * @return the step the tutor may reach (between 1 and the configured maximum) and the update to store
     */
    public Decision decide(AttemptEntity attempt, Instant now) {
        int stored = Math.max(FIRST_STEP, attempt.getTutorHintStep());
        Instant since = attempt.getTutorHintStepSince();
        if (since == null) {
            return new Decision(Math.min(stored, properties.maxStep()), 0, true);
        }
        if (stored >= properties.maxStep()) {
            return new Decision(properties.maxStep(), 0, false);
        }
        boolean byTime = !now.isBefore(since.plus(properties.unlockAfter()));
        if (byTime || failedRuns.failedRunsSince(attempt.getId(), since) >= properties.failedRunsPerStep()) {
            return new Decision(stored + 1, stored + 1, false);
        }
        return new Decision(stored, 0, false);
    }

    /**
     * Stores what {@link #decide} decided. Call it inside the transaction that already locks the attempt.
     * @param attemptId the attempt
     * @param decision the decision of the question
     * @param now the instant of the question
     */
    public void commit(String attemptId, Decision decision, Instant now) {
        if (decision.startClock()) {
            attempts.startTutorHintClock(attemptId, now);
        }
        if (decision.raiseTo() > 0) {
            attempts.raiseTutorHintStep(attemptId, decision.raiseTo(), now);
        }
    }
}
