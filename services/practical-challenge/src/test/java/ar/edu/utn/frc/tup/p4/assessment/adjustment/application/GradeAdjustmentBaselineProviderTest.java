package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.GradeAdjustmentBaselineProvider.Baseline;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.FrozenDimensionBaselineReader;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.FrozenLlmBaselineReader;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.FrozenPlanBaselineReader;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanAttemptPinEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanPublicationEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackDraftEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;
import ar.edu.utn.frc.tup.p4.enums.CorrectionSource;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.services.EvaluationProfileMapper;
import ar.edu.utn.frc.tup.p4.services.LlmGradingFeedbackService.CriterionPoints;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import({
        GradeAdjustmentBaselineProvider.class,
        FrozenPlanBaselineReader.class,
        FrozenLlmBaselineReader.class,
        FrozenDimensionBaselineReader.class,
        EvaluationProfileMapper.class
})
class GradeAdjustmentBaselineProviderTest {

    private static final Instant NOW = Instant.parse("2026-11-18T12:00:00Z");
    private static final String SHA = "a".repeat(40);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private ApplicationContext context;

    @Autowired
    private EntityManager em;

    @Autowired
    private GradeAdjustmentBaselineProvider provider;

    @Test
    void readsPlanBaselineWithNotApplicableAndTwelveDecimalTieShift() throws Exception {
        String attemptId = "attempt-plan-tie";
        GradingPlan plan = new GradingPlan(new BigDecimal("60"), List.of(
                new GradingPlan.Item("crit_a", GradingPlan.Source.DETERMINISTIC,
                        new BigDecimal("5"), 1, new BigDecimal("50")),
                new GradingPlan.Item("crit_b", GradingPlan.Source.NON_DETERMINISTIC,
                        new BigDecimal("1"), 1, null),
                new GradingPlan.Item("crit_c", GradingPlan.Source.DETERMINISTIC,
                        new BigDecimal("94"), 1, new BigDecimal("80"))));
        var calculated = new GradingPlanCalculator().calculate(plan, List.of(
                new GradingPlanItemResult("crit_a", GradingPlanItemResult.State.EVALUATED, new BigDecimal("99.99")),
                new GradingPlanItemResult("crit_b", GradingPlanItemResult.State.EVALUATED, BigDecimal.ZERO),
                new GradingPlanItemResult("crit_c", GradingPlanItemResult.State.NOT_APPLICABLE, null))).orElseThrow();

        UUID planVersionId = UUID.randomUUID();
        GradingPlanRunEntity run = new GradingPlanRunEntity(
                new GradingPlanAttemptPinEntity(attemptId, "chal-plan-1", planVersionId),
                UUID.randomUUID(), SHA, NOW);
        GradingPlanViews.Result resultView = GradingPlanViews.Result.from(planVersionId, calculated, Boolean.TRUE);
        em.persist(new GradingPlanPublicationEntity(
                run, calculated.automaticGrade(), JSON.writeValueAsString(resultView), NOW));
        em.flush();
        em.clear();

        Baseline baseline = provider.original(attemptId, run.getId()).orElseThrow();

        assertThat(baseline.kind()).isEqualTo(GradeAdjustmentKind.CRITERION);
        assertThat(baseline.profile()).isNull();
        assertThat(baseline.criteria()).hasSize(3);
        // AnnouncedPlanWeights shifts 1e-12 to crit_a so Motor reproduces 83.33
        assertThat(baseline.criteria().get(0).effectiveWeight()).isEqualByComparingTo("83.333333333334");
        assertThat(baseline.criteria().get(0).minimum()).isEqualByComparingTo("50");
        assertThat(baseline.criteria().get(0).minimumMet()).isTrue();
        assertThat(baseline.criteria().get(1).effectiveWeight()).isEqualByComparingTo("16.666666666666");
        assertThat(baseline.criteria().get(1).minimumMet()).isNull();
        assertThat(baseline.criteria().get(2).notApplicable()).isTrue();
        assertThat(baseline.criteria().get(2).effectiveWeight()).isEqualByComparingTo("0");
        assertThat(baseline.criteria().get(2).contribution()).isEqualByComparingTo("0");
        assertThat(baseline.criteria().get(2).minimumMet()).isNull();
        assertThat(CriterionGradeMath.calculate(baseline.criteria()).quality()).isEqualByComparingTo("83.33");
        assertThatThrownBy(() -> baseline.criteria().add(baseline.criteria().get(0)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void appliesTypeGateFalseToPlanBaselineEvenThoughResultContentStoresExplanatory() throws Exception {
        String attemptId = "attempt-plan-gate-false";
        GradingPlan plan = new GradingPlan(new BigDecimal("60"), List.of(
                new GradingPlan.Item("crit_a", GradingPlan.Source.NON_DETERMINISTIC,
                        new BigDecimal("60"), 1, new BigDecimal("50")),
                new GradingPlan.Item("crit_b", GradingPlan.Source.DETERMINISTIC,
                        new BigDecimal("40"), 1, null)));
        var explanatory = new GradingPlanCalculator().calculate(plan, List.of(
                new GradingPlanItemResult("crit_a", GradingPlanItemResult.State.EVALUATED, new BigDecimal("90")),
                new GradingPlanItemResult("crit_b", GradingPlanItemResult.State.EVALUATED,
                        new BigDecimal("80")))).orElseThrow();

        UUID planVersionId = UUID.randomUUID();
        GradingPlanRunEntity run = new GradingPlanRunEntity(
                new GradingPlanAttemptPinEntity(attemptId, "chal-plan-2", planVersionId),
                UUID.randomUUID(), SHA, NOW);
        GradingPlanViews.Result storedExplanatory = GradingPlanViews.Result.from(
                planVersionId, explanatory, Boolean.FALSE);
        em.persist(new GradingPlanPublicationEntity(
                run, BigDecimal.ZERO.setScale(2), JSON.writeValueAsString(storedExplanatory), NOW));
        em.flush();
        em.clear();

        Baseline baseline = provider.original(attemptId, run.getId()).orElseThrow();

        assertThat(baseline.criteria()).hasSize(2);
        assertThat(baseline.criteria().get(0).score()).isEqualByComparingTo("0");
        assertThat(baseline.criteria().get(0).minimumMet()).isFalse();
        assertThat(baseline.criteria().get(1).score()).isEqualByComparingTo("0");
        CriterionGradeMath.Result math = CriterionGradeMath.calculate(baseline.criteria());
        assertThat(math.quality()).isEqualByComparingTo("0.00");
        assertThat(math.requiredMinimumsMet()).isFalse();
    }

    @Test
    void readsStandaloneLlmBaselineFromImmutableGradeDetailsAndPinnedRubricIgnoringDraftsAndActiveSelection()
            throws Exception {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("student-llm-1");
        String challengeId = attempt.getPracticalChallenge().getId();
        LlmGradingVersionEntity pinnedV1 = persistLlmRubric(challengeId, 1, "Pinned V1 Label");
        LlmGradingVersionEntity newerV2 = persistLlmRubric(challengeId, 2, "New Active V2 Label");
        em.createNativeQuery("update attempts set llm_grading_version_id = :versionId where attempt_id = :attemptId")
                .setParameter("versionId", pinnedV1.getId())
                .setParameter("attemptId", attempt.getId())
                .executeUpdate();
        attempt.getPracticalChallenge().selectLlmGradingVersion(newerV2);

        UUID inferenceId = UUID.randomUUID();
        String gradeDetails = JSON.writeValueAsString(List.of(
                new CriterionPoints("crit_1", new BigDecimal("80"), new BigDecimal("70"),
                        new BigDecimal("56.00"), new BigDecimal("70")),
                new CriterionPoints("crit_2", new BigDecimal("50"), new BigDecimal("30"),
                        new BigDecimal("15.00"), new BigDecimal("30"))));
        LlmGradingFeedbackEntity feedback = new LlmGradingFeedbackEntity(
                inferenceId, attempt.getId(), new BigDecimal("71.00"), gradeDetails,
                "{\"summary\":\"Teacher edited published text\"}", NOW);
        em.persist(feedback);
        em.persist(new LlmGradingFeedbackDraftEntity(
                inferenceId, "prof-1", 1, "{\"summary\":\"Unpublished draft\"}", NOW));
        em.flush();
        em.clear();

        Baseline baseline = provider.original(attempt.getId(), null).orElseThrow();

        assertThat(baseline.kind()).isEqualTo(GradeAdjustmentKind.CRITERION);
        assertThat(baseline.profile()).isNull();
        assertThat(baseline.criteria()).hasSize(2);
        GradeAdjustmentCriterion first = baseline.criteria().get(0);
        assertThat(first.criterionId()).isEqualTo("crit_1");
        assertThat(first.label()).isEqualTo("Pinned V1 Label");
        assertThat(first.score()).isEqualByComparingTo("80");
        assertThat(first.weight()).isEqualByComparingTo("70");
        assertThat(first.effectiveWeight()).isEqualByComparingTo("70");
        assertThat(first.contribution()).isEqualByComparingTo("56.00");
        assertThat(first.source()).isEqualTo("NON_DETERMINISTIC");
        assertThat(CriterionGradeMath.calculate(baseline.criteria()).quality()).isEqualByComparingTo("71.00");
    }

    @Test
    void readsDimensionBaselineFromExactOriginalCorrectionAndFrozenProfileIgnoringNewerCorrectionsAndActiveProfile() {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("student-dim-1");

        EvaluationProfileEntity frozenV1 = persistProfile("prof-dim", 1, false, 50.0, 80, 20, 0);
        EvaluationProfileEntity activeV2 = persistProfile("prof-dim", 2, true, 70.0, 50, 50, 0);

        EngineCorrectionEntity originalCorrection = EngineCorrectionEntity.builder()
                .attempt(attempt)
                .evaluationProfile(frozenV1)
                .profileVersion(1)
                .status(EngineCorrectionStatus.COMPLETED)
                .quality(new BigDecimal("68.00"))
                .creationDatetime(NOW)
                .evidenceOnly(false)
                .build();
        em.persist(originalCorrection);
        em.persist(CorrectionDimensionEntity.builder()
                .engineCorrection(originalCorrection)
                .dimension("CORRECTNESS")
                .subScore(60.0)
                .weight(80.0)
                .contribution(48.0)
                .source(CorrectionSource.SANDBOX)
                .state(DimensionState.COMPLETED.name())
                .build());
        em.persist(CorrectionDimensionEntity.builder()
                .engineCorrection(originalCorrection)
                .dimension("STYLE")
                .subScore(100.0)
                .weight(20.0)
                .contribution(20.0)
                .source(CorrectionSource.STATIC)
                .state(DimensionState.COMPLETED.name())
                .build());
        em.persist(CorrectionDimensionEntity.builder()
                .engineCorrection(originalCorrection)
                .dimension("COMPLEXITY")
                .subScore(null)
                .weight(0.0)
                .contribution(null)
                .source(CorrectionSource.STATIC)
                .state(DimensionState.NOT_APPLICABLE.name())
                .build());

        EngineCorrectionEntity newerCorrection = EngineCorrectionEntity.builder()
                .attempt(attempt)
                .evaluationProfile(activeV2)
                .profileVersion(2)
                .status(EngineCorrectionStatus.COMPLETED)
                .quality(new BigDecimal("95.00"))
                .creationDatetime(NOW.plusSeconds(60))
                .evidenceOnly(false)
                .build();
        em.persist(newerCorrection);
        em.persist(CorrectionDimensionEntity.builder()
                .engineCorrection(newerCorrection)
                .dimension("CORRECTNESS")
                .subScore(95.0)
                .weight(50.0)
                .contribution(47.5)
                .source(CorrectionSource.SANDBOX)
                .state(DimensionState.COMPLETED.name())
                .build());
        em.flush();
        em.clear();

        Baseline baseline = provider.original(attempt.getId(), originalCorrection.getId()).orElseThrow();

        assertThat(baseline.kind()).isEqualTo(GradeAdjustmentKind.DIMENSION);
        assertThat(baseline.profile()).isNotNull();
        assertThat(baseline.profile().getVersion()).isEqualTo(1);
        assertThat(baseline.profile().getCorrectnessThreshold()).isEqualByComparingTo("50");
        assertThat(baseline.criteria()).hasSize(3);
        assertThat(baseline.criteria().get(2).notApplicable()).isTrue();
        assertThat(baseline.criteria().get(2).contribution()).isEqualByComparingTo("0");
        assertThat(DimensionGradeMath.calculate(baseline.criteria(), baseline.profile()).quality())
                .isEqualByComparingTo("68.00");
    }

    @Test
    void returnsEmptyWhenDimensionsArePendingOrNotGradedOrNoSnapshotExists() {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("student-dim-pending");

        EvaluationProfileEntity profile = persistProfile("prof-pending", 1, true, 50.0, 80, 20, 0);
        EngineCorrectionEntity noCompile = EngineCorrectionEntity.builder()
                .attempt(attempt)
                .evaluationProfile(profile)
                .profileVersion(1)
                .status(EngineCorrectionStatus.NO_COMPILE)
                .creationDatetime(NOW)
                .evidenceOnly(false)
                .build();
        em.persist(noCompile);
        em.persist(CorrectionDimensionEntity.builder()
                .engineCorrection(noCompile)
                .dimension("CORRECTNESS")
                .subScore(null)
                .weight(80.0)
                .contribution(null)
                .source(CorrectionSource.SANDBOX)
                .state(DimensionState.NOT_GRADED.name())
                .build());
        em.flush();
        em.clear();

        assertThat(provider.original(attempt.getId(), noCompile.getId())).isEmpty();
        assertThat(provider.original(attempt.getId(), null)).isEmpty();
        assertThat(provider.original("unknown-attempt", UUID.randomUUID())).isEmpty();
    }

    @Test
    void handlesPlanEdgeCasesMismatchLegacyWeightsBlankAndInvalidJson() throws Exception {
        String attemptId = "attempt-plan-legacy";
        UUID planVersionId = UUID.randomUUID();
        GradingPlanRunEntity run = new GradingPlanRunEntity(
                new GradingPlanAttemptPinEntity(attemptId, "chal-plan-legacy", planVersionId),
                UUID.randomUUID(), SHA, NOW);
        // Legacy result where effective_weight is null and applicable weights do not sum to 100
        String legacyResultJson = JSON.writeValueAsString(new GradingPlanViews.Result(
                planVersionId,
                new BigDecimal("80.00"),
                Boolean.TRUE,
                List.of(),
                List.of(
                        new GradingPlanViews.ItemResult("c1", "c1", GradingPlan.Source.DETERMINISTIC,
                                new BigDecimal("30"), null, false, 1, null, new BigDecimal("80"),
                                null, null, "C1", null, null, null, null, false, null),
                        new GradingPlanViews.ItemResult("c2", "c2", GradingPlan.Source.NON_DETERMINISTIC,
                                new BigDecimal("30"), null, false, 2, null, new BigDecimal("80"),
                                null, null, "C2", null, null, null, null, false, null)),
                Boolean.TRUE));
        GradingPlanPublicationEntity pub = new GradingPlanPublicationEntity(
                run, new BigDecimal("80.00"), legacyResultJson, NOW);
        em.persist(pub);
        em.flush();
        em.clear();

        // Announced id mismatch returns empty
        assertThat(provider.original(attemptId, UUID.randomUUID())).isEmpty();

        Baseline redistributed = provider.original(attemptId, pub.getId()).orElseThrow();
        assertThat(redistributed.criteria()).hasSize(2);
        assertThat(redistributed.criteria().get(0).effectiveWeight()).isEqualByComparingTo("50");

        // Legacy result where effective_weight is null and applicable weights sum to 100
        String sumHundredAttempt = "attempt-plan-100";
        GradingPlanRunEntity run100 = new GradingPlanRunEntity(
                new GradingPlanAttemptPinEntity(sumHundredAttempt, "chal-plan-100", planVersionId),
                UUID.randomUUID(), SHA, NOW);
        String sumHundredJson = JSON.writeValueAsString(new GradingPlanViews.Result(
                planVersionId,
                new BigDecimal("70.00"),
                Boolean.TRUE,
                List.of(),
                List.of(new GradingPlanViews.ItemResult("c1", "c1", GradingPlan.Source.DETERMINISTIC,
                        new BigDecimal("100"), null, false, 1, null, new BigDecimal("70"),
                        null, null, "C1", null, null, null, null, false, null)),
                Boolean.TRUE));
        em.persist(new GradingPlanPublicationEntity(run100, new BigDecimal("70.00"), sumHundredJson, NOW));

        // All items not applicable -> empty
        String allNaAttempt = "attempt-plan-all-na";
        GradingPlanRunEntity runNa = new GradingPlanRunEntity(
                new GradingPlanAttemptPinEntity(allNaAttempt, "chal-plan-na", planVersionId),
                UUID.randomUUID(), SHA, NOW);
        String allNaJson = JSON.writeValueAsString(new GradingPlanViews.Result(
                planVersionId, BigDecimal.ZERO, Boolean.FALSE, List.of(),
                List.of(new GradingPlanViews.ItemResult("c1", "c1", GradingPlan.Source.DETERMINISTIC,
                        new BigDecimal("100"), BigDecimal.ZERO, true, 1, null, null,
                        null, null, "C1", null, null, null, null, false, null)),
                Boolean.TRUE));
        em.persist(new GradingPlanPublicationEntity(runNa, BigDecimal.ZERO, allNaJson, NOW));

        // Empty items -> empty
        String emptyItemsAttempt = "attempt-plan-empty";
        GradingPlanRunEntity runEmpty = new GradingPlanRunEntity(
                new GradingPlanAttemptPinEntity(emptyItemsAttempt, "chal-plan-empty", planVersionId),
                UUID.randomUUID(), SHA, NOW);
        String emptyItemsJson = JSON.writeValueAsString(new GradingPlanViews.Result(
                planVersionId, BigDecimal.ZERO, Boolean.FALSE, List.of(), List.of(), Boolean.TRUE));
        em.persist(new GradingPlanPublicationEntity(runEmpty, BigDecimal.ZERO, emptyItemsJson, NOW));

        // Blank resultContent -> empty
        String blankAttempt = "attempt-plan-blank";
        GradingPlanRunEntity runBlank = new GradingPlanRunEntity(
                new GradingPlanAttemptPinEntity(blankAttempt, "chal-plan-blank", planVersionId),
                UUID.randomUUID(), SHA, NOW);
        em.persist(new GradingPlanPublicationEntity(runBlank, BigDecimal.ZERO, "   ", NOW));

        // Invalid JSON -> IllegalStateException
        String badAttempt = "attempt-plan-bad";
        GradingPlanRunEntity runBad = new GradingPlanRunEntity(
                new GradingPlanAttemptPinEntity(badAttempt, "chal-plan-bad", planVersionId),
                UUID.randomUUID(), SHA, NOW);
        em.persist(new GradingPlanPublicationEntity(runBad, BigDecimal.ZERO, "{not-json", NOW));
        em.flush();
        em.clear();

        assertThat(provider.original(sumHundredAttempt, null)).isPresent();
        assertThat(provider.original(allNaAttempt, null)).isEmpty();
        assertThat(provider.original(emptyItemsAttempt, null)).isEmpty();
        assertThat(provider.original(blankAttempt, null)).isEmpty();
        assertThatThrownBy(() -> provider.original(badAttempt, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("result_content");
    }

    @Test
    void handlesLlmEdgeCasesPlanRunInferenceFallbackAndMalformedJson() throws Exception {
        // Feedback belonging to a global plan run is ignored by standalone LLM reader
        AttemptEntity planRunAttempt = new AttemptFixture(context).createAttempt("student-llm-plan");
        em.createNativeQuery("insert into llm_grading_feedback (feedback_id, attempt_id, grade, grade_details, "
                        + "published_content, revision, teacher_modified, published_at, plan_run_id) "
                        + "values (:fid, :aid, 80.00, '[]', '{}', 1, false, :now, :runId)")
                .setParameter("fid", UUID.randomUUID())
                .setParameter("aid", planRunAttempt.getId())
                .setParameter("now", NOW)
                .setParameter("runId", UUID.randomUUID())
                .executeUpdate();

        // Blank grade_details -> empty
        AttemptEntity blankDetailsAttempt = new AttemptFixture(context).createAttempt("student-llm-blank");
        em.persist(new LlmGradingFeedbackEntity(
                UUID.randomUUID(), blankDetailsAttempt.getId(), new BigDecimal("80.00"), "  ", "{}", NOW));

        // Invalid grade_details JSON -> IllegalStateException
        AttemptEntity badDetailsAttempt = new AttemptFixture(context).createAttempt("student-llm-bad");
        em.persist(new LlmGradingFeedbackEntity(
                UUID.randomUUID(), badDetailsAttempt.getId(), new BigDecimal("80.00"), "{bad", "{}", NOW));

        // Inference fallback when attempt has no pinned version, plus duplicate criterion IDs in rubric
        AttemptEntity inferenceAttempt = new AttemptFixture(context).createAttempt("student-llm-inf");
        LlmGradingVersionEntity infVersion = LlmGradingVersionEntity.builder()
                .id(UUID.randomUUID())
                .practicalChallengeId(inferenceAttempt.getPracticalChallenge().getId())
                .version(1)
                .promptTemplateVersion("v1")
                .rubricContent(JSON.writeValueAsString(new GradingRubric(
                        List.of(
                                new GradingRubric.Criterion("crit_1", "First C1", "desc", new BigDecimal("70")),
                                new GradingRubric.Criterion("crit_2", "Second C2", "desc", new BigDecimal("30"))),
                        List.of())))
                .createdAt(NOW)
                .build();
        em.persist(infVersion);
        UUID infId = UUID.randomUUID();
        em.createNativeQuery("insert into llm_grading_inferences (inference_id, attempt_id, practical_challenge_id, "
                        + "llm_grading_version_id, execution_id, generation, submitted_sha, sandbox_execution_id, "
                        + "payload_hash, prompt_template_version, state, dispatch_count, attempt_no, "
                        + "retention_hold, feedback_draft_open, created_at, updated_at) "
                        + "values (:iid, :aid, :cid, :vid, :eid, 1, :sha, 'sbx-1', :phash, 'v1', "
                        + "'COMPLETED', 1, 1, false, false, :now, :now)")
                .setParameter("iid", infId)
                .setParameter("aid", inferenceAttempt.getId())
                .setParameter("cid", inferenceAttempt.getPracticalChallenge().getId())
                .setParameter("vid", infVersion.getId())
                .setParameter("eid", UUID.randomUUID())
                .setParameter("sha", SHA)
                .setParameter("phash", "b".repeat(64))
                .setParameter("now", NOW)
                .executeUpdate();
        String details = JSON.writeValueAsString(List.of(
                new CriterionPoints("crit_1", new BigDecimal("90"), new BigDecimal("70"),
                        new BigDecimal("63.00"), new BigDecimal("70")),
                new CriterionPoints("crit_2", new BigDecimal("100"), new BigDecimal("30"),
                        new BigDecimal("30.00"), new BigDecimal("30"))));
        em.persist(new LlmGradingFeedbackEntity(infId, inferenceAttempt.getId(), new BigDecimal("90.00"),
                details, "{}", NOW));

        // No pinned version on attempt or inference -> empty labels map
        AttemptEntity noPinAttempt = new AttemptFixture(context).createAttempt("student-llm-nopin");
        em.persist(new LlmGradingFeedbackEntity(UUID.randomUUID(), noPinAttempt.getId(), new BigDecimal("90.00"),
                details, "{}", NOW));

        // Blank rubric_content -> empty labels map
        AttemptEntity blankRubricAttempt = new AttemptFixture(context).createAttempt("student-llm-blank-rubric");
        LlmGradingVersionEntity blankRubricVersion = LlmGradingVersionEntity.builder()
                .id(UUID.randomUUID())
                .practicalChallengeId(blankRubricAttempt.getPracticalChallenge().getId())
                .version(1).promptTemplateVersion("v1").rubricContent("   ").createdAt(NOW).build();
        em.persist(blankRubricVersion);
        em.createNativeQuery("update attempts set llm_grading_version_id = :v where attempt_id = :a")
                .setParameter("v", blankRubricVersion.getId())
                .setParameter("a", blankRubricAttempt.getId()).executeUpdate();
        em.persist(new LlmGradingFeedbackEntity(UUID.randomUUID(), blankRubricAttempt.getId(), new BigDecimal("90.00"),
                details, "{}", NOW));

        // Invalid rubric_content JSON -> IllegalStateException
        AttemptEntity badRubricAttempt = new AttemptFixture(context).createAttempt("student-llm-bad-rubric");
        LlmGradingVersionEntity badRubricVersion = LlmGradingVersionEntity.builder()
                .id(UUID.randomUUID())
                .practicalChallengeId(badRubricAttempt.getPracticalChallenge().getId())
                .version(1).promptTemplateVersion("v1").rubricContent("{bad").createdAt(NOW).build();
        em.persist(badRubricVersion);
        em.createNativeQuery("update attempts set llm_grading_version_id = :v where attempt_id = :a")
                .setParameter("v", badRubricVersion.getId())
                .setParameter("a", badRubricAttempt.getId()).executeUpdate();
        em.persist(new LlmGradingFeedbackEntity(UUID.randomUUID(), badRubricAttempt.getId(), new BigDecimal("90.00"),
                details, "{}", NOW));

        em.flush();
        em.clear();

        assertThat(provider.original(planRunAttempt.getId(), null)).isEmpty();
        assertThat(provider.original(blankDetailsAttempt.getId(), null)).isEmpty();
        assertThatThrownBy(() -> provider.original(badDetailsAttempt.getId(), null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("grade_details");

        Baseline infBaseline = provider.original(inferenceAttempt.getId(), null).orElseThrow();
        assertThat(infBaseline.criteria().get(0).label()).isEqualTo("First C1");

        assertThat(provider.original(noPinAttempt.getId(), null).orElseThrow().criteria().get(0).label()).isNull();
        assertThat(provider.original(blankRubricAttempt.getId(), null).orElseThrow().criteria().get(0).label()).isNull();
        assertThatThrownBy(() -> provider.original(badRubricAttempt.getId(), null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("rubric_content");
    }

    @Test
    void handlesDimensionEdgeCasesEvidenceOnlyMissingProfileWeightsAndUnknownTokens() {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("student-dim-edge");
        EvaluationProfileEntity emptyWeightsProfile = EvaluationProfileEntity.builder()
                .name("empty-weights-" + UUID.randomUUID()).version(1).active(true)
                .correctnessThreshold(50.0).language(ProgrammingLanguage.JAVA).sandboxImageId("java-21").build();
        em.persist(emptyWeightsProfile);
        EvaluationProfileEntity fullProfile = persistProfile("full-" + UUID.randomUUID(), 1, true, 50.0, 80, 20, 0);

        EngineCorrectionEntity evidenceOnly = EngineCorrectionEntity.builder()
                .attempt(attempt).evaluationProfile(fullProfile).profileVersion(1)
                .status(EngineCorrectionStatus.COMPLETED).quality(BigDecimal.TEN)
                .creationDatetime(NOW).evidenceOnly(true).build();
        EngineCorrectionEntity noDimensions = EngineCorrectionEntity.builder()
                .attempt(attempt).evaluationProfile(fullProfile).profileVersion(1)
                .status(EngineCorrectionStatus.COMPLETED).quality(BigDecimal.TEN)
                .creationDatetime(NOW).evidenceOnly(false).build();
        EngineCorrectionEntity noWeights = EngineCorrectionEntity.builder()
                .attempt(attempt).evaluationProfile(emptyWeightsProfile).profileVersion(1)
                .status(EngineCorrectionStatus.COMPLETED).quality(BigDecimal.TEN)
                .creationDatetime(NOW).evidenceOnly(false).build();
        EngineCorrectionEntity badDimension = EngineCorrectionEntity.builder()
                .attempt(attempt).evaluationProfile(fullProfile).profileVersion(1)
                .status(EngineCorrectionStatus.COMPLETED).quality(BigDecimal.TEN)
                .creationDatetime(NOW).evidenceOnly(false).build();
        EngineCorrectionEntity badState = EngineCorrectionEntity.builder()
                .attempt(attempt).evaluationProfile(fullProfile).profileVersion(1)
                .status(EngineCorrectionStatus.COMPLETED).quality(BigDecimal.TEN)
                .creationDatetime(NOW).evidenceOnly(false).build();
        EngineCorrectionEntity blankToken = EngineCorrectionEntity.builder()
                .attempt(attempt).evaluationProfile(fullProfile).profileVersion(1)
                .status(EngineCorrectionStatus.COMPLETED).quality(BigDecimal.TEN)
                .creationDatetime(NOW).evidenceOnly(false).build();

        em.persist(evidenceOnly);
        em.persist(noDimensions);
        em.persist(noWeights);
        em.persist(badDimension);
        em.persist(badState);
        em.persist(blankToken);

        em.persist(CorrectionDimensionEntity.builder().engineCorrection(noWeights)
                .dimension("CORRECTNESS").subScore(100.0).weight(80.0).contribution(80.0)
                .source(CorrectionSource.SANDBOX).state(DimensionState.COMPLETED.name()).build());
        em.persist(CorrectionDimensionEntity.builder().engineCorrection(badDimension)
                .dimension("UNKNOWN_DIM").subScore(100.0).weight(80.0).contribution(80.0)
                .source(CorrectionSource.SANDBOX).state(DimensionState.COMPLETED.name()).build());
        em.persist(CorrectionDimensionEntity.builder().engineCorrection(badState)
                .dimension("CORRECTNESS").subScore(100.0).weight(80.0).contribution(80.0)
                .source(CorrectionSource.SANDBOX).state("UNKNOWN_STATE").build());
        em.persist(CorrectionDimensionEntity.builder().engineCorrection(blankToken)
                .dimension("  ").subScore(100.0).weight(80.0).contribution(80.0)
                .source(CorrectionSource.SANDBOX).state("  ").build());
        em.flush();
        em.clear();

        assertThat(provider.original(attempt.getId(), evidenceOnly.getId())).isEmpty();
        assertThat(provider.original(attempt.getId(), noDimensions.getId())).isEmpty();
        assertThat(provider.original(attempt.getId(), noWeights.getId())).isEmpty();
        assertThat(provider.original(attempt.getId(), badDimension.getId())).isEmpty();
        assertThat(provider.original(attempt.getId(), badState.getId())).isEmpty();
        assertThat(provider.original(attempt.getId(), blankToken.getId())).isEmpty();
    }

    private LlmGradingVersionEntity persistLlmRubric(String challengeId, int version, String label) throws Exception {
        GradingRubric rubric = new GradingRubric(
                List.of(
                        new GradingRubric.Criterion("crit_1", label, "desc 1", new BigDecimal("70")),
                        new GradingRubric.Criterion("crit_2", "Second", "desc 2", new BigDecimal("30"))),
                List.of());
        LlmGradingVersionEntity entity = LlmGradingVersionEntity.builder()
                .id(UUID.randomUUID())
                .practicalChallengeId(challengeId)
                .version(version)
                .promptTemplateVersion("v1")
                .rubricContent(JSON.writeValueAsString(rubric))
                .createdAt(NOW)
                .build();
        em.persist(entity);
        return entity;
    }

    private EvaluationProfileEntity persistProfile(
            String name,
            int version,
            boolean active,
            double threshold,
            int correctness,
            int style,
            int complexity) {
        EvaluationProfileEntity profile = EvaluationProfileEntity.builder()
                .name(name)
                .version(version)
                .active(active)
                .correctnessThreshold(threshold)
                .language(ProgrammingLanguage.JAVA)
                .sandboxImageId("java-21")
                .build();
        em.persist(profile);
        em.persist(ProfileDimensionWeightEntity.builder()
                .evaluationProfile(profile).dimension("CORRECTNESS").weight(correctness).build());
        em.persist(ProfileDimensionWeightEntity.builder()
                .evaluationProfile(profile).dimension("STYLE").weight(style).build());
        em.persist(ProfileDimensionWeightEntity.builder()
                .evaluationProfile(profile).dimension("COMPLEXITY").weight(complexity).build());
        return profile;
    }
}
