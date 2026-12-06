package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatchPhase;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestChange;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemStage;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemView;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * What a professor needs to see before confirming a batch, instead of opening the attempts one by one:
 * how many are still running, how many grades would rise, fall or stay, and which failed or were skipped.
 *
 * <p>Before the confirmation the movement counts describe the proposal of the attempts that are ready. Once
 * the batch is confirmed they keep describing what happened to the grades that were applied or left unchanged,
 * so a confirmed batch does not read as an empty one. The outcome counters tell, apart from the movement,
 * what the confirmation did with each attempt.
 *
 * @param total attempts in the batch
 * @param waiting attempts not handed to the runner yet
 * @param running attempts handed to the runner that have no result yet
 * @param ready attempts with a proposed grade that can still be applied
 * @param rising attempts whose grade goes up, or would go up if confirmed
 * @param falling attempts whose grade goes down, or would go down if confirmed
 * @param unchanged attempts whose grade stays the same, or would stay the same if confirmed
 * @param noLongerCompiling attempts that compiled and, against the new tests, do not: they would drop to 0.00
 * @param failed attempts that could not be run or ended without a grade
 * @param skipped attempts that were not run, with the reason on each one
 * @param firstGraded attempts that had no grade and got their first one from the ordinary pipeline
 * @param awaitingAi attempts graded by a plan whose AI criteria must be scored again and wait for the professor
 *        to authorize the spend
 * @param aiCalls how many calls to the AI evaluator those attempts take in all
 * @param applied attempts whose confirmation appended a new grade revision
 * @param unchangedConfirmed attempts whose confirmed grade equals the one they already had
 * @param excluded attempts the professor left out of the confirmation
 * @param superseded attempts whose grade changed before the confirmation, so nothing was applied
 * @param conflict attempts whose grade adjustment refused the change
 * @param finished whether nothing is waiting or running, so the batch can be confirmed
 */
@SuppressWarnings("PMD.CommentSize")
public record RetestSummary(int total, int waiting, int running, int ready, int rising, int falling, int unchanged,
        int noLongerCompiling, int failed, int skipped, int firstGraded, int awaitingAi, int aiCalls,
        int applied, int unchangedConfirmed, int excluded, int superseded, int conflict,
        boolean finished) implements RetestBatchPhase.RetestCounts {


    /**
     * Counts the items of a batch.
     * @param items the items with the outcome of their runs
     * @return the summary
     */
    public static RetestSummary of(List<RetestItemView> items) {
        Map<RetestItemStage, Integer> buckets = new EnumMap<>(RetestItemStage.class);
        Map<RetestChange, Integer> moves = new EnumMap<>(RetestChange.class);
        Map<RetestItemStatus, Integer> outcomes = new EnumMap<>(RetestItemStatus.class);
        int noLongerCompiling = 0;
        int aiCalls = 0;
        for (RetestItemView view : items) {
            RetestItemStage bucket = stageOf(view);
            buckets.merge(bucket, 1, Integer::sum);
            aiCalls += bucket == RetestItemStage.AWAITING_AI ? view.ai().calls() : 0;
            outcomes.merge(view.item().status(), 1, Integer::sum);
            if (countsMovement(bucket, view.item().status())) {
                moves.merge(view.change(), 1, Integer::sum);
                noLongerCompiling += isNoLongerCompiling(view) ? 1 : 0;
            }
        }
        int waiting = buckets.getOrDefault(RetestItemStage.WAITING, 0);
        int running = buckets.getOrDefault(RetestItemStage.RUNNING, 0);
        return new RetestSummary(items.size(), waiting, running, buckets.getOrDefault(RetestItemStage.READY, 0),
                moves.getOrDefault(RetestChange.UP, 0), moves.getOrDefault(RetestChange.DOWN, 0),
                moves.getOrDefault(RetestChange.SAME, 0), noLongerCompiling,
                buckets.getOrDefault(RetestItemStage.FAILED, 0), buckets.getOrDefault(RetestItemStage.SKIPPED, 0),
                buckets.getOrDefault(RetestItemStage.FIRST_GRADED, 0), buckets.getOrDefault(RetestItemStage.AWAITING_AI, 0), aiCalls,
                outcomes.getOrDefault(RetestItemStatus.APPLIED, 0),
                outcomes.getOrDefault(RetestItemStatus.UNCHANGED, 0),
                outcomes.getOrDefault(RetestItemStatus.EXCLUDED, 0),
                outcomes.getOrDefault(RetestItemStatus.SUPERSEDED, 0),
                outcomes.getOrDefault(RetestItemStatus.CONFLICT, 0),
                waiting == 0 && running == 0 && !buckets.containsKey(RetestItemStage.AWAITING_AI));
    }

    /**
     * Tells whether the movement of an item is still the number the professor decides on: the proposal of a
     * ready attempt, or what the confirmation did with an applied or unchanged one. A grade that was left out
     * or that changed before the batch was confirmed is not counted as a rise or a fall.
     * @param bucket where the item counts
     * @param status the status of the item
     * @return true when its movement belongs in the summary
     */
    private static boolean countsMovement(RetestItemStage bucket, RetestItemStatus status) {
        return bucket == RetestItemStage.READY || status == RetestItemStatus.APPLIED || status == RetestItemStatus.UNCHANGED;
    }

    /**
     * Tells where an attempt of a batch stands, the classification the summary counts and the answer shows on
     * each attempt.
     * @param view the item with the outcome of its run
     * @return the stage of the item
     */
    public static RetestItemStage stageOf(RetestItemView view) {
        RetestItemStatus status = view.item().status();
        return switch (status) {
            case QUEUED, CLAIMED -> RetestItemStage.WAITING;
            case SKIPPED -> RetestItemStage.SKIPPED;
            case FAILED -> RetestItemStage.FAILED;
            case GRADED -> RetestItemStage.FIRST_GRADED;
            case DISPATCHED -> dispatchedBucket(view);
            default -> RetestItemStage.SETTLED;
        };
    }

    private static RetestItemStage dispatchedBucket(RetestItemView view) {
        RetestItemStage firstGrade = firstGradeBucket(view);
        if (firstGrade != null) {
            return firstGrade;
        }
        RetestItemStage reinference = reinferenceBucket(view);
        if (reinference != null) {
            return reinference;
        }
        boolean finishedWithoutGrade = view.regradeStatus() == RegradeStatus.COMPLETED && !view.hasProposal();
        if (view.regradeStatus() == RegradeStatus.ERROR || finishedWithoutGrade) {
            return RetestItemStage.FAILED;
        }
        return view.hasProposal() ? RetestItemStage.READY : RetestItemStage.RUNNING;
    }

    private static RetestItemStage firstGradeBucket(RetestItemView view) {
        boolean first = view.item().gradingKind() == RetestGradingKind.FIRST
                || (view.item().gradingKind() == RetestGradingKind.PLAN && view.item().previousQuality() == null);
        if (!first) {
            return null;
        }
        if (view.isFirstGradeFailed()) {
            return RetestItemStage.FAILED;
        }
        return view.isFirstGraded() ? RetestItemStage.FIRST_GRADED : RetestItemStage.RUNNING;
    }

    private static RetestItemStage reinferenceBucket(RetestItemView view) {
        if (view.ai() == null) {
            return null;
        }
        return switch (view.ai().state()) {
            case AWAITING_AUTHORIZATION -> RetestItemStage.AWAITING_AI;
            case RUNNING -> RetestItemStage.RUNNING;
            case UNAVAILABLE -> RetestItemStage.FAILED;
            case READY -> null;
        };
    }

    private static boolean isNoLongerCompiling(RetestItemView view) {
        return view.regradeStatus() == RegradeStatus.NO_COMPILE && view.change() == RetestChange.DOWN;
    }
}
