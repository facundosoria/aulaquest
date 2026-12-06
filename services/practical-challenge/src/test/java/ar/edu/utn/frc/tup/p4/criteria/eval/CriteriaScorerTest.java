package ar.edu.utn.frc.tup.p4.criteria.eval;

import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** How the block combines criteria in every state: pending never counts as zero. */
class CriteriaScorerTest {

    private final CriteriaScorer scorer = new CriteriaScorer();

    @Test
    void completedCriteriaAreAveragedByTheirWeightInTheBlock() {
        CriteriaReport report = scorer.score(PendingPolicy.HOLD, List.of(
                result("a", CriterionStatus.COMPLETED, "100", "75"),
                result("b", CriterionStatus.COMPLETED, "40", "25")));

        assertThat(report.state()).isEqualTo(CriteriaReport.State.COMPLETED);
        assertThat(report.score()).isEqualByComparingTo("85.00");
        assertThat(report.countedWeight()).isEqualByComparingTo("100.00");
    }

    @Test
    void aCriterionThatDoesNotApplyIsLeftOutAndTheRestRenormalized() {
        CriteriaReport report = scorer.score(PendingPolicy.HOLD, List.of(
                result("a", CriterionStatus.COMPLETED, "80", "50"),
                result("b", CriterionStatus.NOT_APPLICABLE, null, "0"),
                result("c", CriterionStatus.COMPLETED, "60", "50")));

        assertThat(report.score()).isEqualByComparingTo("70.00");
    }

    @Test
    void aPendingCriterionHoldsTheBlockInsteadOfCountingAsZero() {
        CriteriaReport report = scorer.score(PendingPolicy.HOLD, List.of(
                result("a", CriterionStatus.COMPLETED, "100", "50"),
                result("b", CriterionStatus.PENDING, null, "50")));

        assertThat(report.state()).isEqualTo(CriteriaReport.State.PENDING_REVIEW);
        assertThat(report.score()).isNull();
        assertThat(report.countedWeight()).isEqualByComparingTo("50.00");
    }

    @Test
    void withTheExcludePolicyAPendingCriterionIsLeftOutAndListed() {
        CriteriaReport report = scorer.score(PendingPolicy.EXCLUDE, List.of(
                result("a", CriterionStatus.COMPLETED, "100", "50"),
                result("b", CriterionStatus.PENDING, null, "50")));

        assertThat(report.state()).isEqualTo(CriteriaReport.State.COMPLETED);
        assertThat(report.score()).isEqualByComparingTo("100.00");
        assertThat(report.countedWeight()).isEqualByComparingTo("50.00");
        assertThat(report.results()).extracting(CriterionResult::status)
                .containsExactly(CriterionStatus.COMPLETED, CriterionStatus.PENDING);
    }

    @Test
    void anAdvisoryCriterionNeverCountsUntilATeacherConfirmsIt() {
        CriteriaReport held = scorer.score(PendingPolicy.HOLD, List.of(
                result("a", CriterionStatus.COMPLETED, "90", "50"),
                result("b", CriterionStatus.ADVISORY_PENDING, null, "50")));
        CriteriaReport excluded = scorer.score(PendingPolicy.EXCLUDE, List.of(
                result("a", CriterionStatus.COMPLETED, "90", "50"),
                result("b", CriterionStatus.ADVISORY_PENDING, null, "50")));

        assertThat(held.state()).isEqualTo(CriteriaReport.State.PENDING_REVIEW);
        assertThat(excluded.score()).isEqualByComparingTo("90.00");
    }

    @Test
    void ifNothingCountsTheBlockDoesNotApplyInsteadOfScoringZero() {
        CriteriaReport report = scorer.score(PendingPolicy.HOLD, List.of(
                result("a", CriterionStatus.NOT_APPLICABLE, null, "0")));
        CriteriaReport onlyExcluded = scorer.score(PendingPolicy.EXCLUDE, List.of(
                result("a", CriterionStatus.PENDING, null, "100")));

        assertThat(report.state()).isEqualTo(CriteriaReport.State.NOT_APPLICABLE);
        assertThat(onlyExcluded.state()).isEqualTo(CriteriaReport.State.NOT_APPLICABLE);
        assertThat(report.score()).isNull();
    }

    @Test
    void theScoreIsTheSameForTheSameResults() {
        List<CriterionResult> results = List.of(result("a", CriterionStatus.COMPLETED, "33.33", "33.34"),
                result("b", CriterionStatus.COMPLETED, "66.67", "33.33"),
                result("c", CriterionStatus.COMPLETED, "10", "33.33"));

        assertThat(scorer.score(PendingPolicy.HOLD, results)).isEqualTo(scorer.score(PendingPolicy.HOLD, results));
    }

    private CriterionResult result(String id, CriterionStatus status, String score, String weight) {
        return new CriterionResult(id, id, status, score == null ? null : new BigDecimal(score),
                new BigDecimal(weight), Applicability.APPLICABLE, List.of(), 0, List.of(), Map.of(), "tool", "1",
                null);
    }
}
