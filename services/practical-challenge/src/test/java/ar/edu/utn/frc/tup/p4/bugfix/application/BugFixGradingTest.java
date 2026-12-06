package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineEntity;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineRepository;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class BugFixGradingTest {

    private static final String CHALLENGE_ID = "challenge-1";

    private static final String TESTS_SHA = "b".repeat(40);

    private static final BigDecimal QUALITY = new BigDecimal("88.50");

    @Mock
    private BugFixBaselineRepository baselines;

    private BugFixGrading grading;

    @BeforeEach
    void setUp() {
        grading = new BugFixGrading(baselines);
    }

    @Test
    void leavesAChallengeOfAnotherTypeUntouched() {
        EngineResult result = completed(passing("T#divides"));

        EngineResult applied = grading.apply(challenge("java-algorithms-auto-tests-v1"), result);

        assertThat(applied).isSameAs(result);
        verifyNoInteractions(baselines);
    }

    @Test
    void onlyABugFixingChallengePinsTheNoRegressionRuleForANewAttempt() {
        assertThat(BugFixGrading.ruleVersionForNewAttempt(challenge("java-bug-fixing-v1")))
                .isEqualTo(BugFixGrading.NO_REGRESSION_RULE_VERSION);
        assertThat(BugFixGrading.ruleVersionForNewAttempt(challenge("java-refactoring-v1"))).isNull();
        assertThat(BugFixGrading.ruleVersionForNewAttempt(challenge("java-algorithms-auto-tests-v1"))).isNull();
        assertThat(BugFixGrading.ruleVersionForNewAttempt(
                PracticalChallengeEntity.builder().id(CHALLENGE_ID).build())).isNull();
        assertThat(BugFixGrading.ruleVersionForNewAttempt(null)).isNull();
    }

    @Test
    void leavesAnEvaluationThatIsNotCompletedUntouched() {
        EngineResult pending = EngineResult.builder().status(EngineResultStatus.PARTIAL_PENDING).build();

        assertThat(grading.apply(challenge("java-bug-fixing-v1"), pending)).isSameAs(pending);
        assertThat(grading.apply(challenge("java-bug-fixing-v1"), null)).isNull();
        verifyNoInteractions(baselines);
    }

    @Test
    void keepsTheQualityWhenEveryTestThatFailedBeforePasses() {
        readyBaseline(List.of("T#divides"), List.of("T#adds"));

        EngineResult applied = grading.apply(challenge("java-bug-fixing-v1", "a".repeat(40)),
                completed(passing("T#divides"), passing("T#adds")));

        assertThat(applied.getQuality()).isEqualByComparingTo(QUALITY);
        assertThat(applied.getVerdict()).isEqualTo(Verdict.PASSED);
        FeedbackItem item = applied.getFeedbackItems().get(applied.getFeedbackItems().size() - 1);
        assertThat(item.messageKey()).isEqualTo(BugFixGrading.FIXED_KEY);
        assertThat(item.severity()).isEqualTo(FeedbackSeverity.INFO);
        assertThat(applied.getFeedback()).contains(item.message());
    }

    @Test
    void zeroesTheQualityWhileATestThatFailedBeforeStillFails() {
        readyBaseline(List.of("T#divides", "T#averages"), List.of("T#adds"));

        EngineResult applied = grading.apply(challenge("java-bug-fixing-v1", "a".repeat(40)),
                completed(passing("T#divides"), failing("T#averages"), failing("T#adds")));

        assertThat(applied.getQuality()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(applied.getVerdict()).isEqualTo(Verdict.NOT_PASSED);
        assertThat(applied.getFeedbackItems()).extracting(FeedbackItem::messageKey)
                .contains(BugFixGrading.NOT_FIXED_KEY);
        assertThat(applied.getFeedbackItems()).filteredOn(i -> BugFixGrading.NOT_FIXED_KEY.equals(i.messageKey()))
                .singleElement().satisfies(i -> assertThat(i.messageArgs()).containsExactly(3, 1));
    }

    private static final Integer STRICT = BugFixGrading.NO_REGRESSION_RULE_VERSION;

    @Test
    void theNoRegressionRulePassesAFixThatKeepsEveryOriginallyPassingTest() {
        readyBaseline(List.of("T#divides"), List.of("T#adds"));

        EngineResult applied = grading.apply(challenge("java-bug-fixing-v1", "a".repeat(40)),
                completedPinned(passing("T#divides"), passing("T#adds")), STRICT);

        assertThat(applied.getQuality()).isEqualByComparingTo(QUALITY);
        assertThat(applied.getVerdict()).isEqualTo(Verdict.PASSED);
    }

    @Test
    void theNoRegressionRuleFailsAFixThatBreaksAnOriginallyPassingTestEvenWithAPerfectScore() {
        readyBaseline(List.of("T#divides"), List.of("T#adds"));

        EngineResult applied = grading.apply(challenge("java-bug-fixing-v1", "a".repeat(40)),
                completedPinned(passing("T#divides"), failing("T#adds")), STRICT);

        assertThat(applied.getQuality()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(applied.getVerdict()).isEqualTo(Verdict.NOT_PASSED);
        assertThat(applied.getFeedbackItems()).filteredOn(i -> BugFixGrading.REGRESSIONS_KEY.equals(i.messageKey()))
                .singleElement().satisfies(i -> assertThat(i.severity()).isEqualTo(FeedbackSeverity.ERROR));
        assertThat(applied.getFeedbackItems()).extracting(FeedbackItem::messageKey)
                .doesNotContain(BugFixGrading.FIXED_KEY, BugFixGrading.NOT_FIXED_KEY);
    }

    @Test
    void theNoRegressionRuleNamesASingleTestInTheSingular() {
        readyBaseline(List.of("T#divides"), List.of("T#adds"));

        EngineResult fixed = grading.apply(challenge("java-bug-fixing-v1", "a".repeat(40)),
                completedPinned(passing("T#divides"), passing("T#adds")), STRICT);
        EngineResult broken = grading.apply(challenge("java-bug-fixing-v1", "a".repeat(40)),
                completedPinned(passing("T#divides"), failing("T#adds")), STRICT);
        EngineResult unfixed = grading.apply(challenge("java-bug-fixing-v1", "a".repeat(40)),
                completedPinned(failing("T#divides"), passing("T#adds")), STRICT);

        assertThat(String.join("\n", fixed.getFeedback())).contains(
                "Arreglaste el bug: ahora pasa el test que fallaba con el código original.");
        assertThat(String.join("\n", broken.getFeedback()))
                .contains("Un test que pasaba con el código original ahora falla").doesNotContain("Arreglaste el bug");
        assertThat(String.join("\n", unfixed.getFeedback())).contains(
                "Todavía no arreglaste el bug: el test que fallaba con el código original sigue fallando.");
    }

    @Test
    void theNoRegressionRuleTreatsADisappearedOriginallyPassingTestAsBroken() {
        readyBaseline(List.of("T#divides"), List.of("T#adds"));

        EngineResult applied = grading.apply(challenge("java-bug-fixing-v1", "a".repeat(40)),
                completedPinned(passing("T#divides")), STRICT);

        assertThat(applied.getVerdict()).isEqualTo(Verdict.NOT_PASSED);
        assertThat(applied.getQuality()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void theNoRegressionRuleNeverCountsASkippedOrNotExecutedTestAsPassed() {
        readyBaseline(List.of("T#divides"), List.of("T#adds", "T#subtracts"));
        CaseResult skipped = CaseResult.builder().caseId("T#adds").passed(true).ignored(true).build();
        CaseResult notRun = CaseResult.builder().caseId("T#subtracts").passed(true).notExecuted(true).build();

        EngineResult applied = grading.apply(challenge("java-bug-fixing-v1", "a".repeat(40)),
                completedPinned(passing("T#divides"), skipped, notRun), STRICT);

        assertThat(applied.getVerdict()).isEqualTo(Verdict.NOT_PASSED);
        assertThat(applied.getFeedbackItems()).filteredOn(i -> BugFixGrading.REGRESSIONS_KEY.equals(i.messageKey()))
                .singleElement().satisfies(i -> assertThat(i.messageArgs()).containsExactly(2));
    }

    @Test
    void theNoRegressionRuleStillReportsAnUnfixedBugWithoutBlamingARegression() {
        readyBaseline(List.of("T#divides", "T#averages"), List.of("T#adds"));

        EngineResult applied = grading.apply(challenge("java-bug-fixing-v1", "a".repeat(40)),
                completedPinned(passing("T#divides"), failing("T#averages"), passing("T#adds")), STRICT);

        assertThat(applied.getVerdict()).isEqualTo(Verdict.NOT_PASSED);
        assertThat(applied.getFeedbackItems()).extracting(FeedbackItem::messageKey)
                .contains(BugFixGrading.NOT_FIXED_KEY).doesNotContain(BugFixGrading.REGRESSIONS_KEY);
    }

    @Test
    void theNoRegressionRuleRejectsABaselineWithNoOriginalFailureInsteadOfAVacuousSuccess() {
        readyBaseline(List.of(), List.of("T#adds"));

        EngineResult applied = grading.apply(challenge("java-bug-fixing-v1", "a".repeat(40)),
                completedPinned(passing("T#adds")), STRICT);

        assertThat(applied.getVerdict()).isEqualTo(Verdict.NOT_PASSED);
    }

    @Test
    void theNoRegressionRuleTreatsACompilationFailureAsNotPassed() {
        readyBaseline(List.of("T#divides"), List.of("T#adds"));
        EngineResult doesNotCompile = completedPinned(passing("T#divides")).toBuilder()
                .runnerResult(RunnerResult.of("error: cannot find symbol", List.of())).build();

        EngineResult applied = grading.apply(challenge("java-bug-fixing-v1", "a".repeat(40)), doesNotCompile, STRICT);

        assertThat(applied.getVerdict()).isEqualTo(Verdict.NOT_PASSED);
    }

    @Test
    void withoutAPinnedVersionARegressionStillOnlyWarnsLikeBefore() {
        readyBaseline(List.of("T#divides"), List.of("T#adds"));
        EngineResult broken = completedPinned(passing("T#divides"), failing("T#adds"));

        EngineResult historical = grading.apply(challenge("java-bug-fixing-v1", "a".repeat(40)), broken, null);
        EngineResult twoArguments = grading.apply(challenge("java-bug-fixing-v1", "a".repeat(40)), broken);

        for (EngineResult applied : List.of(historical, twoArguments)) {
            assertThat(applied.getVerdict()).isEqualTo(Verdict.PASSED);
            assertThat(applied.getQuality()).isEqualByComparingTo(QUALITY);
            assertThat(applied.getFeedbackItems()).filteredOn(i -> BugFixGrading.REGRESSIONS_KEY.equals(i.messageKey()))
                    .singleElement().satisfies(i -> assertThat(i.severity()).isEqualTo(FeedbackSeverity.WARNING));
            assertThat(applied.getFeedbackItems()).extracting(FeedbackItem::messageKey)
                    .contains(BugFixGrading.FIXED_KEY);
        }
    }

    @Test
    void onlyTheVersionedRuleRecordsItsGateOnTheResult() {
        readyBaseline(List.of("T#divides"), List.of("T#adds"));
        EngineResult kept = completedPinned(passing("T#divides"), passing("T#adds"));
        EngineResult broken = completedPinned(passing("T#divides"), failing("T#adds"));
        PracticalChallengeEntity challenge = challenge("java-bug-fixing-v1", "a".repeat(40));

        assertThat(grading.apply(challenge, kept, STRICT).getTypeGateMet()).isTrue();
        assertThat(grading.apply(challenge, broken, STRICT).getTypeGateMet()).isFalse();
        assertThat(grading.apply(challenge, broken, null).getTypeGateMet()).isNull();
        assertThat(grading.apply(challenge, broken).getTypeGateMet()).isNull();
    }

    @Test
    void aPinnedVersionDoesNotTouchAnOrdinaryChallenge() {
        EngineResult ordinary = completedPinned(passing("T#a"), failing("T#b"));

        assertThat(grading.apply(challenge("java-algorithms-auto-tests-v1"), ordinary, STRICT)).isSameAs(ordinary);
        assertThat(grading.apply(challenge("java-refactoring-v1"), ordinary, STRICT)).isSameAs(ordinary);
        verifyNoInteractions(baselines);
    }

    @Test
    void requiresEveryTestWithoutAReadyRunForTheTests() {
        EngineResult oneFails = grading.apply(challenge("java-bug-fixing-v1", null),
                completed(passing("T#divides"), failing("T#adds")));
        EngineResult allPass = grading.apply(challenge("java-bug-fixing-v1", null),
                completed(passing("T#divides"), passing("T#adds")));

        assertThat(oneFails.getQuality()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(allPass.getQuality()).isEqualByComparingTo(QUALITY);
    }

    @Test
    void onlyUsesBaselineForTheExactBuggyTemplateAndTestsCommits() {
        PracticalChallengeEntity edited = PracticalChallengeEntity.builder().id(CHALLENGE_ID)
                .versionCommitSha("c".repeat(40)).testsVersionCommitSha(TESTS_SHA)
                .challengeType(ChallengeTypeEntity.builder().id("java-bug-fixing-v1").build()).build();

        EngineResult snapshot = completed(failing("T#divides")).toBuilder()
                .evaluatedTemplateCommitSha("a".repeat(40)).evaluatedTestsCommitSha(TESTS_SHA).build();
        EngineResult result = grading.apply(edited, snapshot);

        assertThat(result.getQuality()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void requiresEveryTestWhenTheChallengeHasNoTestsCommit() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id(CHALLENGE_ID)
                .challengeType(ChallengeTypeEntity.builder().id("java-bug-fixing-v1").build()).build();

        EngineResult applied = grading.apply(challenge, completed(failing("T#adds")));

        assertThat(applied.getQuality()).isEqualByComparingTo(BigDecimal.ZERO);
        verifyNoInteractions(baselines);
    }

    @Test
    void recognizesOnlyBugFixingChallenges() {
        assertThat(BugFixGrading.isBugFixing(challenge("java-bug-fixing-v1"))).isTrue();
        assertThat(BugFixGrading.isBugFixing(challenge("java-bug-hunting-v1"))).isFalse();
        assertThat(BugFixGrading.isBugFixing(PracticalChallengeEntity.builder().build())).isFalse();
        assertThat(BugFixGrading.isBugFixing(null)).isFalse();
    }

    private void readyBaseline(List<String> failing, List<String> passing) {
        BugFixBaselineEntity baseline = BugFixBaselineEntity.pending(CHALLENGE_ID, "a".repeat(40), TESTS_SHA,
                Instant.now());
        baseline.complete(new BaselineOutcome(BaselineStatus.READY, failing, passing, null), Instant.now());
        lenient().when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                CHALLENGE_ID, "a".repeat(40), TESTS_SHA, BaselineStatus.READY)).thenReturn(Optional.of(baseline));
    }

    private static PracticalChallengeEntity challenge(String typeId) {
        return challenge(typeId, "a".repeat(40));
    }

    private static PracticalChallengeEntity challenge(String typeId, String templateSha) {
        return PracticalChallengeEntity.builder().id(CHALLENGE_ID).versionCommitSha(templateSha)
                .testsVersionCommitSha(TESTS_SHA)
                .challengeType(ChallengeTypeEntity.builder().id(typeId).build()).build();
    }

    private static EngineResult completedPinned(CaseResult... cases) {
        return completed(cases).toBuilder().evaluatedTemplateCommitSha("a".repeat(40))
                .evaluatedTestsCommitSha(TESTS_SHA).build();
    }

    private static EngineResult completed(CaseResult... cases) {
        return EngineResult.builder().status(EngineResultStatus.COMPLETED).quality(QUALITY).verdict(Verdict.PASSED)
                .runnerResult(RunnerResult.of(null, List.of(cases))).feedback(List.of("engine feedback"))
                .feedbackItems(List.of()).build();
    }

    private static CaseResult passing(String id) {
        return CaseResult.builder().caseId(id).passed(true).build();
    }

    private static CaseResult failing(String id) {
        return CaseResult.builder().caseId(id).passed(false).build();
    }

    @Test
    void completionUsesThePinnedBaselineEvenAfterAnotherReferenceRun() {
        BugFixBaselineEntity baseline = BugFixBaselineEntity.pending(CHALLENGE_ID, "a".repeat(40), TESTS_SHA,
                Instant.now());
        baseline.complete(new BaselineOutcome(BaselineStatus.READY, List.of("T#divides"), List.of(), null), Instant.now());
        org.mockito.Mockito.when(baselines.findById(baseline.getId())).thenReturn(Optional.of(baseline));
        EngineResult input = completed(passing("T#divides"), failing("T#newTest")).toBuilder()
                .evaluatedTemplateCommitSha("a".repeat(40)).evaluatedTestsCommitSha(TESTS_SHA)
                .evaluatedBaselineId(baseline.getId().toString()).build();

        assertThat(grading.apply(challenge("java-bug-fixing-v1", "changed-template"), input).getVerdict())
                .isEqualTo(Verdict.PASSED);
        org.mockito.Mockito.verify(baselines).findById(baseline.getId());
        org.mockito.Mockito.verifyNoMoreInteractions(baselines);
    }

    @Test
    void rejectsAnUnavailablePinnedBaselineInsteadOfAwardingAZeroTestGrade() {
        BugFixBaselineEntity baseline = BugFixBaselineEntity.pending(CHALLENGE_ID, "a".repeat(40), TESTS_SHA,
                Instant.now());
        baseline.complete(new BaselineOutcome(BaselineStatus.FAILED, List.of(), List.of(), "failed"), Instant.now());
        org.mockito.Mockito.when(baselines.findById(baseline.getId())).thenReturn(Optional.of(baseline));
        EngineResult input = completed(passing("T#divides")).toBuilder()
                .evaluatedTemplateCommitSha("a".repeat(40)).evaluatedTestsCommitSha(TESTS_SHA)
                .evaluatedBaselineId(baseline.getId().toString()).build();

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                grading.apply(challenge("java-bug-fixing-v1"), input))
                .isInstanceOf(BugFixBaselineException.class);
    }

    @Test
    void cannotPinAReferenceForADifferentTemplateOrTests() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> grading.pinBaseline(
                challenge("java-bug-fixing-v1"), "a".repeat(40), TESTS_SHA))
                .isInstanceOf(BugFixBaselineException.class);
    }

}
