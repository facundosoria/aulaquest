package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.AdjustCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.CriteriaCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.CriterionScoreEdit;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.DimensionScoreEdit;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.GradeAdjustmentBaselineProvider.Baseline;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentCriteriaDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentCriteriaUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentStaleException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentValidationException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository.PublishedGrade;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.events.kafka.GradeRectifiedPayload;
import ar.edu.utn.frc.tup.p4.events.kafka.RectifiedCriterion;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for criterion and dimension grade adjustments in {@link AttemptGradeAdjustmentService}.
 */
class AttemptGradeAdjustmentCriteriaServiceTest {

    private static final String ATTEMPT = "attempt-1";
    private static final String PROFESSOR = "professor-1";
    private static final UUID CORRECTION = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final Instant NOW = Instant.parse("2026-11-18T12:00:00Z");
    private static final String REASON = "Re-evaluated edge cases and tests.";
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private AttemptGradeAdjustmentRepository adjustments;
    private EngineCorrectionJpaRepository corrections;
    private EventPublisher events;
    private GradeAdjustmentBaselineProvider baselineProvider;
    private AttemptGradeAdjustmentService service;

    @BeforeEach
    void setUp() {
        adjustments = mock(AttemptGradeAdjustmentRepository.class);
        corrections = mock(EngineCorrectionJpaRepository.class);
        events = mock(EventPublisher.class);
        baselineProvider = mock(GradeAdjustmentBaselineProvider.class);
        service = new AttemptGradeAdjustmentService(adjustments, corrections, Clock.fixed(NOW, ZoneOffset.UTC),
                events, baselineProvider, true);

        when(corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(ATTEMPT,
                EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.of(
                EngineCorrectionEntity.builder().id(CORRECTION).quality(new BigDecimal("55.00"))
                        .status(EngineCorrectionStatus.COMPLETED).build()));
        when(adjustments.findPublishedGrade(ATTEMPT))
                .thenReturn(Optional.of(new PublishedGrade(new BigDecimal("55.00"), CORRECTION, "COMPLETED", false)));
        when(adjustments.findLatest(ATTEMPT)).thenReturn(Optional.empty());
        when(adjustments.findLatestCriteriaRevision(ATTEMPT)).thenReturn(Optional.empty());
        when(adjustments.nextRevision(ATTEMPT)).thenReturn(2);
    }

    @Test
    void criterionAdjustmentComputes65AndPublishesAllApplicableRowsExcludingNa() {
        List<GradeAdjustmentCriterion> baselineRows = List.of(
                criterion("c1", "Correctness", "60", "60", "50", "60", false, "NON_DETERMINISTIC"),
                criterion("c2", "Unit tests", "40", "40", "50", "50", false, "DETERMINISTIC"),
                criterion("c3", "Bonus zero", "0", "0", "100", null, false, "NON_DETERMINISTIC"),
                criterion("c4", "Frontend NA", "0", "0", "0", null, true, "DETERMINISTIC"));
        when(baselineProvider.original(ATTEMPT, CORRECTION))
                .thenReturn(Optional.of(new Baseline(GradeAdjustmentKind.CRITERION, baselineRows, null)));

        GradeAdjustment stored = service.adjustCriteria(ATTEMPT, PROFESSOR, new CriteriaCommand(
                null,
                List.of(new CriterionScoreEdit("c1", new BigDecimal("75")),
                        new CriterionScoreEdit("c2", new BigDecimal("50"))),
                null,
                "  " + REASON + "  ",
                null,
                false,
                1));

        assertThat(stored.quality()).isEqualByComparingTo("65.00");
        assertThat(stored.criteriaRevision()).isTrue();
        assertThat(stored.requiredMinimumsMet()).isTrue();
        assertThat(stored.reason()).isEqualTo(REASON);
        assertThat(stored.criteria()).hasSize(4);
        assertThat(stored.criteria().get(0).edited()).isTrue();
        assertThat(stored.criteria().get(1).edited()).isFalse();
        assertThat(stored.criteria().get(2).edited()).isFalse();
        assertThat(stored.criteria().get(3).notApplicable()).isTrue();

        ArgumentCaptor<GradeRectifiedPayload> captor = ArgumentCaptor.forClass(GradeRectifiedPayload.class);
        verify(events).publishGradeRectified(captor.capture());
        GradeRectifiedPayload payload = captor.getValue();
        assertThat(payload.quality()).isEqualByComparingTo("65.00");
        assertThat(payload.requiredMinimumsMet()).isTrue();
        assertThat(payload.criteria()).extracting(RectifiedCriterion::criterionId)
                .containsExactly("c1", "c2", "c3");
        assertThat(payload.criteria()).allSatisfy(c -> {
            assertThat(c.kind()).isEqualTo(GradeAdjustmentKind.CRITERION);
            assertThat(c.capped()).isNull();
        });
    }

    @Test
    void partialFollowedByGlobalFollowedByPartialUsesLatestCriteriaSnapshotAndResetsEdited() {
        List<GradeAdjustmentCriterion> originalRows = List.of(
                criterion("c1", "C1", "60", "60", "50", "60", false, "NON_DETERMINISTIC"),
                criterion("c2", "C2", "40", "40", "50", "50", false, "DETERMINISTIC"));
        when(baselineProvider.original(ATTEMPT, CORRECTION))
                .thenReturn(Optional.of(new Baseline(GradeAdjustmentKind.CRITERION, originalRows, null)));

        GradeAdjustment rev2 = service.adjustCriteria(ATTEMPT, PROFESSOR, new CriteriaCommand(
                null, List.of(new CriterionScoreEdit("c1", new BigDecimal("80"))), null, REASON, null, false, 1));
        assertThat(rev2.quality()).isEqualByComparingTo("68.00");
        assertThat(rev2.criteria().get(0).edited()).isTrue();
        assertThat(rev2.criteria().get(1).edited()).isFalse();

        GradeAdjustment rev3Global = new GradeAdjustment(UUID.randomUUID(), ATTEMPT, 3, new BigDecimal("68.00"),
                new BigDecimal("72.00"), "Global bump", PROFESSOR, NOW, CORRECTION, null,
                GradeAdjustmentOrigin.MANUAL, null, false);
        when(adjustments.findLatest(ATTEMPT)).thenReturn(Optional.of(rev3Global));
        when(adjustments.findLatestCriteriaRevision(ATTEMPT)).thenReturn(Optional.of(rev2));
        when(adjustments.nextRevision(ATTEMPT)).thenReturn(4);

        GradeAdjustment rev4 = service.adjustCriteria(ATTEMPT, PROFESSOR, new CriteriaCommand(
                null,
                List.of(new CriterionScoreEdit("c1", new BigDecimal("80")),
                        new CriterionScoreEdit("c2", new BigDecimal("75"))),
                null, "Updated c2", null, false, 3));

        assertThat(rev4.previousQuality()).isEqualByComparingTo("72.00");
        assertThat(rev4.quality()).isEqualByComparingTo("78.00");
        assertThat(rev4.criteria().get(0).score()).isEqualByComparingTo("80");
        assertThat(rev4.criteria().get(0).edited()).isFalse();
        assertThat(rev4.criteria().get(1).score()).isEqualByComparingTo("75");
        assertThat(rev4.criteria().get(1).edited()).isTrue();
    }

    @Test
    void dimensionsCapAndUncapCorrectnessThresholdAndPreserveStyleScore() {
        EvaluationProfile profile = EvaluationProfile.builder()
                .weight(DimensionType.CORRECTNESS, new BigDecimal("80"))
                .weight(DimensionType.STYLE, new BigDecimal("20"))
                .weight(DimensionType.COMPLEXITY, BigDecimal.ZERO)
                .weight(DimensionType.PERFORMANCE, BigDecimal.ZERO)
                .weight(DimensionType.CUSTOM_CRITERIA, BigDecimal.ZERO)
                .correctnessThreshold(new BigDecimal("50"))
                .build();
        List<GradeAdjustmentCriterion> originalDims = List.of(
                dimension(DimensionType.CORRECTNESS, "80", "80", "70", "56.00", false, "SANDBOX", false),
                dimension(DimensionType.STYLE, "20", "20", "100", "20.00", false, "STATIC", false));
        when(baselineProvider.original(ATTEMPT, CORRECTION))
                .thenReturn(Optional.of(new Baseline(GradeAdjustmentKind.DIMENSION, originalDims, profile)));

        GradeAdjustment cappedRev = service.adjustCriteria(ATTEMPT, PROFESSOR, new CriteriaCommand(
                null, null, List.of(new DimensionScoreEdit("CORRECTNESS", new BigDecimal("49"))),
                "Correctness below threshold", null, false, 1));

        assertThat(cappedRev.quality()).isEqualByComparingTo("39.20");
        assertThat(cappedRev.requiredMinimumsMet()).isNull();
        assertThat(cappedRev.criteria().get(1).score()).isEqualByComparingTo("100");
        assertThat(cappedRev.criteria().get(1).contribution()).isEqualByComparingTo("0.00");
        assertThat(cappedRev.criteria().get(1).capped()).isTrue();

        ArgumentCaptor<GradeRectifiedPayload> payloadCaptor = ArgumentCaptor.forClass(GradeRectifiedPayload.class);
        verify(events).publishGradeRectified(payloadCaptor.capture());
        assertThat(payloadCaptor.getValue().requiredMinimumsMet()).isNull();
        assertThat(payloadCaptor.getValue().criteria().get(1).capped()).isTrue();
        assertValidMotorContract(payloadCaptor.getValue(), GradeAdjustmentKind.DIMENSION);

        when(adjustments.findLatest(ATTEMPT)).thenReturn(Optional.of(cappedRev));
        when(adjustments.findLatestCriteriaRevision(ATTEMPT)).thenReturn(Optional.of(cappedRev));
        when(adjustments.nextRevision(ATTEMPT)).thenReturn(3);

        GradeAdjustment styleEditedWhileCapped = service.adjustCriteria(ATTEMPT, PROFESSOR, new CriteriaCommand(
                null, null, List.of(new DimensionScoreEdit("STYLE", new BigDecimal("90"))),
                "Style adjusted while capped", null, false, 2));
        assertThat(styleEditedWhileCapped.quality()).isEqualByComparingTo("39.20");
        assertThat(styleEditedWhileCapped.criteria().get(1).edited()).isTrue();
        assertThat(styleEditedWhileCapped.criteria().get(1).score()).isEqualByComparingTo("90");
        assertThat(styleEditedWhileCapped.criteria().get(1).capped()).isTrue();

        when(adjustments.findLatest(ATTEMPT)).thenReturn(Optional.of(styleEditedWhileCapped));
        when(adjustments.findLatestCriteriaRevision(ATTEMPT)).thenReturn(Optional.of(styleEditedWhileCapped));
        when(adjustments.nextRevision(ATTEMPT)).thenReturn(4);

        GradeAdjustment uncappedRev = service.adjustCriteria(ATTEMPT, PROFESSOR, new CriteriaCommand(
                null, null,
                List.of(new DimensionScoreEdit("CORRECTNESS", new BigDecimal("60")),
                        new DimensionScoreEdit("STYLE", new BigDecimal("100"))),
                "Correctness restored", null, false, 3));
        assertThat(uncappedRev.quality()).isEqualByComparingTo("68.00");
        assertThat(uncappedRev.criteria().get(1).capped()).isFalse();
    }

    @Test
    void viewInheritsRequiredMinimumsMetAcrossSubsequentGlobalRevisions() {
        GradeAdjustment rev2Criteria = new GradeAdjustment(UUID.randomUUID(), ATTEMPT, 2, new BigDecimal("55.00"),
                new BigDecimal("70.00"), REASON, PROFESSOR, NOW, CORRECTION, null, GradeAdjustmentOrigin.MANUAL,
                null, false, Boolean.TRUE, true, List.of());
        GradeAdjustment rev3Global = new GradeAdjustment(UUID.randomUUID(), ATTEMPT, 3, new BigDecimal("70.00"),
                new BigDecimal("75.00"), "Global tweak", PROFESSOR, NOW, CORRECTION, null,
                GradeAdjustmentOrigin.MANUAL, null, false);
        when(adjustments.findAll(ATTEMPT)).thenReturn(List.of(rev3Global, rev2Criteria));

        var view = service.view(ATTEMPT);
        assertThat(view.currentRevision()).isEqualTo(3);
        assertThat(view.requiredMinimumsMet()).isTrue();
    }

    @Test
    void staleRevisionThrowsAfterLockWithCurrentRevisionAndWritesNothing() {
        GradeAdjustment current = new GradeAdjustment(UUID.randomUUID(), ATTEMPT, 3, new BigDecimal("55.00"),
                new BigDecimal("70.00"), "Prev", PROFESSOR, NOW, CORRECTION, null, GradeAdjustmentOrigin.MANUAL,
                null, false);
        when(adjustments.findLatest(ATTEMPT)).thenReturn(Optional.of(current));

        assertThatThrownBy(() -> service.adjustIfCurrent(ATTEMPT, PROFESSOR, new CriteriaCommand(
                null, List.of(new CriterionScoreEdit("c1", new BigDecimal("80"))), null, REASON, null, false, 2), 2))
                .isInstanceOfSatisfying(GradeAdjustmentStaleException.class,
                        ex -> assertThat(ex.currentRevision()).isEqualTo(3));

        InOrder order = inOrder(adjustments);
        order.verify(adjustments).lockAttempt(ATTEMPT);
        order.verify(adjustments).findLatest(ATTEMPT);
        verify(adjustments, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
    }

    @Test
    void globalAdjustmentProducesIdenticalJsonBeforeAndAfterCriterionRevision() throws Exception {
        service.adjust(ATTEMPT, PROFESSOR, new AdjustCommand(new BigDecimal("80.00"), "Global", null, false));
        List<GradeAdjustmentCriterion> baselineRows = List.of(
                criterion("c1", "C1", "100", "100", "50", "50", false, "NON_DETERMINISTIC"));
        when(baselineProvider.original(ATTEMPT, CORRECTION))
                .thenReturn(Optional.of(new Baseline(GradeAdjustmentKind.CRITERION, baselineRows, null)));
        GradeAdjustment criteriaRev = service.adjustCriteria(ATTEMPT, PROFESSOR, new CriteriaCommand(
                null, List.of(new CriterionScoreEdit("c1", new BigDecimal("70"))), null, REASON, null, false, 1));
        when(adjustments.findLatest(ATTEMPT)).thenReturn(Optional.of(criteriaRev));
        when(adjustments.nextRevision(ATTEMPT)).thenReturn(3);
        service.adjust(ATTEMPT, PROFESSOR, new AdjustCommand(new BigDecimal("80.00"), "Global", null, false));

        ArgumentCaptor<GradeRectifiedPayload> captor = ArgumentCaptor.forClass(GradeRectifiedPayload.class);
        verify(events, times(3)).publishGradeRectified(captor.capture());
        String beforeJson = MAPPER.writeValueAsString(captor.getAllValues().get(0));
        String afterJson = MAPPER.writeValueAsString(captor.getAllValues().get(2));
        assertThat(MAPPER.readTree(beforeJson).propertyNames())
                .containsExactlyInAnyOrderElementsOf(MAPPER.readTree(afterJson).propertyNames());
        assertThat(MAPPER.readTree(afterJson).has("criteria")).isFalse();
        assertThat(MAPPER.readTree(afterJson).has("required_minimums_met")).isFalse();
    }

    @Test
    void disabledFlagBlocksCriteriaButAllowsGlobalAdjustments() {
        AttemptGradeAdjustmentService disabledService = new AttemptGradeAdjustmentService(
                adjustments, corrections, Clock.fixed(NOW, ZoneOffset.UTC), events, baselineProvider, false);

        assertThatThrownBy(() -> disabledService.adjustCriteria(ATTEMPT, PROFESSOR, new CriteriaCommand(
                null, List.of(new CriterionScoreEdit("c1", new BigDecimal("80"))), null, REASON, null, false, 1)))
                .isInstanceOf(GradeAdjustmentCriteriaDisabledException.class);
        verify(adjustments, never()).insert(any());

        GradeAdjustment global = disabledService.adjust(ATTEMPT, PROFESSOR,
                new AdjustCommand(new BigDecimal("80.00"), REASON, null, false));
        assertThat(global.quality()).isEqualByComparingTo("80.00");
    }

    @Test
    void structuralAndSemanticValidationErrorsCoverAllCodesWithoutNpe() {
        assertFieldIssue(new CriteriaCommand(new BigDecimal("80"), List.of(new CriterionScoreEdit("c1", BigDecimal.TEN)),
                null, REASON, null, false, 1), "quality", PracticalErrorCode.VALIDATION_INVALID_VALUE);
        assertFieldIssue(new CriteriaCommand(null, List.of(new CriterionScoreEdit("c1", BigDecimal.TEN)),
                List.of(new DimensionScoreEdit("STYLE", BigDecimal.TEN)), REASON, null, false, 1),
                "criteria", PracticalErrorCode.VALIDATION_INVALID_VALUE);
        assertFieldIssue(new CriteriaCommand(null, List.of(), null, REASON, null, false, 1),
                "criteria", PracticalErrorCode.VALIDATION_REQUIRED);
        assertFieldIssue(new CriteriaCommand(null, List.of(new CriterionScoreEdit("c1", BigDecimal.TEN)),
                null, "   ", null, false, null), "expected_revision", PracticalErrorCode.VALIDATION_REQUIRED);
        assertFieldIssue(new CriteriaCommand(null, List.of(new CriterionScoreEdit("c1", BigDecimal.TEN)),
                null, "   ", null, false, 1), "reason", PracticalErrorCode.VALIDATION_REQUIRED);
        assertFieldIssue(new CriteriaCommand(null, List.of(new CriterionScoreEdit("c1", BigDecimal.TEN)),
                null, "a".repeat(2001), null, false, 1), "reason", PracticalErrorCode.VALIDATION_TOO_LONG);
        assertFieldIssue(new CriteriaCommand(null, Arrays.asList((CriterionScoreEdit) null), null, REASON, null, false, 1),
                "criteria[0]", PracticalErrorCode.VALIDATION_REQUIRED);
        assertFieldIssue(new CriteriaCommand(null, List.of(new CriterionScoreEdit(null, null)), null, REASON, null, false, 1),
                "criteria[0].criterion_id", PracticalErrorCode.VALIDATION_REQUIRED);
        assertFieldIssue(new CriteriaCommand(null, List.of(
                new CriterionScoreEdit("c1", BigDecimal.TEN),
                new CriterionScoreEdit("c1", BigDecimal.ONE)), null, REASON, null, false, 1),
                "criteria[1].criterion_id", PracticalErrorCode.VALIDATION_DUPLICATE);
        assertFieldIssue(new CriteriaCommand(null, List.of(new CriterionScoreEdit("c1", new BigDecimal("100.01"))),
                null, REASON, null, false, 1), "criteria[0].score", PracticalErrorCode.GRADE_ADJUSTMENT_SCORE_OUT_OF_RANGE);
        assertFieldIssue(new CriteriaCommand(null, List.of(new CriterionScoreEdit("c1", new BigDecimal("55.555"))),
                null, REASON, null, false, 1), "criteria[0].score", PracticalErrorCode.GRADE_ADJUSTMENT_SCORE_PRECISION);

        List<GradeAdjustmentCriterion> baselineRows = List.of(
                criterion("c1", "C1", "100", "100", "50", null, false, "NON_DETERMINISTIC"),
                criterion("c_zero", "Zero", "0", "0", "50", null, false, "NON_DETERMINISTIC"),
                criterion("c_na", "NA", "0", "0", "0", null, true, "NON_DETERMINISTIC"));
        when(baselineProvider.original(ATTEMPT, CORRECTION))
                .thenReturn(Optional.of(new Baseline(GradeAdjustmentKind.CRITERION, baselineRows, null)));

        assertFieldIssue(new CriteriaCommand(null, List.of(new CriterionScoreEdit("unknown", BigDecimal.TEN)),
                null, REASON, null, false, 1),
                "criteria[0].criterion_id", PracticalErrorCode.GRADE_ADJUSTMENT_CRITERION_UNKNOWN);
        assertFieldIssue(new CriteriaCommand(null, List.of(new CriterionScoreEdit("c_zero", BigDecimal.TEN)),
                null, REASON, null, false, 1),
                "criteria[0].criterion_id", PracticalErrorCode.GRADE_ADJUSTMENT_CRITERION_NOT_EDITABLE);
        assertFieldIssue(new CriteriaCommand(null, List.of(new CriterionScoreEdit("c_na", BigDecimal.TEN)),
                null, REASON, null, false, 1),
                "criteria[0].criterion_id", PracticalErrorCode.GRADE_ADJUSTMENT_CRITERION_NOT_EDITABLE);
        assertThatThrownBy(() -> service.adjustCriteria(ATTEMPT, PROFESSOR, new CriteriaCommand(
                null, null, List.of(new DimensionScoreEdit("STYLE", BigDecimal.TEN)), REASON, null, false, 1)))
                .isInstanceOf(GradeAdjustmentCriteriaUnavailableException.class);
    }

    @Test
    void dimensionValidationRejectsUnknownOrNonEditableDimensionsAndLegacyConstructorHasNoNpe() {
        EvaluationProfile profile = EvaluationProfile.builder()
                .weight(DimensionType.CORRECTNESS, new BigDecimal("100"))
                .weight(DimensionType.STYLE, BigDecimal.ZERO)
                .weight(DimensionType.COMPLEXITY, BigDecimal.ZERO)
                .weight(DimensionType.PERFORMANCE, BigDecimal.ZERO)
                .weight(DimensionType.CUSTOM_CRITERIA, BigDecimal.ZERO)
                .correctnessThreshold(new BigDecimal("50"))
                .build();
        List<GradeAdjustmentCriterion> dims = List.of(
                dimension(DimensionType.CORRECTNESS, "100", "100", "70", "70", false, "SANDBOX", false),
                dimension(DimensionType.STYLE, "0", "0", "0", "0", true, "STATIC", false));
        when(baselineProvider.original(ATTEMPT, CORRECTION))
                .thenReturn(Optional.of(new Baseline(GradeAdjustmentKind.DIMENSION, dims, profile)));

        assertFieldIssue(new CriteriaCommand(null, null,
                List.of(new DimensionScoreEdit("COMPLEXITY", BigDecimal.TEN)), REASON, null, false, 1),
                "dimensions[0].dimension", PracticalErrorCode.GRADE_ADJUSTMENT_DIMENSION_NOT_EDITABLE);
        assertFieldIssue(new CriteriaCommand(null, null,
                List.of(new DimensionScoreEdit("STYLE", BigDecimal.TEN)), REASON, null, false, 1),
                "dimensions[0].dimension", PracticalErrorCode.GRADE_ADJUSTMENT_DIMENSION_NOT_EDITABLE);

        AttemptGradeAdjustmentService legacyService = new AttemptGradeAdjustmentService(
                adjustments, corrections, Clock.fixed(NOW, ZoneOffset.UTC), events);
        assertThatThrownBy(() -> legacyService.adjustCriteria(ATTEMPT, PROFESSOR, new CriteriaCommand(
                null, List.of(new CriterionScoreEdit("c1", BigDecimal.TEN)), null, REASON, null, false, 1)))
                .isInstanceOf(GradeAdjustmentCriteriaUnavailableException.class);
    }

    @Test
    void latestCriterionRevisionSkipsBaselineProviderCompletelyEvenIfProviderThrows() {
        List<GradeAdjustmentCriterion> storedRows = List.of(
                criterion("c1", "C1", "60", "60", "80", "60", false, "NON_DETERMINISTIC"),
                criterion("c2", "C2", "40", "40", "50", "50", false, "DETERMINISTIC"));
        GradeAdjustment latest = new GradeAdjustment(UUID.randomUUID(), ATTEMPT, 2, new BigDecimal("55.00"),
                new BigDecimal("68.00"), "Prev", PROFESSOR, NOW, CORRECTION, null, GradeAdjustmentOrigin.MANUAL,
                null, false, Boolean.TRUE, true, storedRows);
        when(adjustments.findLatest(ATTEMPT)).thenReturn(Optional.of(latest));
        when(adjustments.findLatestCriteriaRevision(ATTEMPT)).thenReturn(Optional.of(latest));
        when(adjustments.nextRevision(ATTEMPT)).thenReturn(3);

        GradeAdjustmentBaselineProvider throwingProvider = mock(GradeAdjustmentBaselineProvider.class);
        when(throwingProvider.original(any(), any()))
                .thenThrow(new AssertionError("original baseline must not be queried when latest CRITERION snapshot exists"));
        AttemptGradeAdjustmentService lazyService = new AttemptGradeAdjustmentService(
                adjustments, corrections, Clock.fixed(NOW, ZoneOffset.UTC), events, throwingProvider, true);

        GradeAdjustment rev3 = lazyService.adjustCriteria(ATTEMPT, PROFESSOR, new CriteriaCommand(
                null, List.of(new CriterionScoreEdit("c2", new BigDecimal("75"))), null, REASON, null, false, 2));

        assertThat(rev3.quality()).isEqualByComparingTo("78.00");
        verify(throwingProvider, never()).original(any(), any());
    }

    @Test
    void nullCriteriaAndNullDimensionsFailValidationWithoutLockOrNpe() {
        assertThatThrownBy(() -> service.adjustCriteria(ATTEMPT, PROFESSOR,
                new CriteriaCommand(null, null, null, REASON, null, false, 1)))
                .isInstanceOfSatisfying(GradeAdjustmentValidationException.class, exception ->
                        assertThat(exception.issues()).anySatisfy(issue -> {
                            assertThat(issue.field()).isEqualTo("criteria");
                            assertThat(issue.code()).isEqualTo(PracticalErrorCode.VALIDATION_REQUIRED);
                        }));
        verify(adjustments, never()).lockAttempt(any());
        verify(adjustments, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
    }

    @Test
    void dimensionStructuralAndSemanticValidationCoversFullMatrix() {
        assertFieldIssue(new CriteriaCommand(new BigDecimal("80"), null,
                List.of(new DimensionScoreEdit("STYLE", BigDecimal.TEN)), REASON, null, false, 1),
                "quality", PracticalErrorCode.VALIDATION_INVALID_VALUE);
        assertFieldIssue(new CriteriaCommand(null, null, List.of(), REASON, null, false, 1),
                "dimensions", PracticalErrorCode.VALIDATION_REQUIRED);
        assertFieldIssue(new CriteriaCommand(null, null, Arrays.asList((DimensionScoreEdit) null), REASON, null, false, 1),
                "dimensions[0]", PracticalErrorCode.VALIDATION_REQUIRED);
        assertFieldIssue(new CriteriaCommand(null, null, List.of(new DimensionScoreEdit("  ", null)), REASON, null, false, 1),
                "dimensions[0].dimension", PracticalErrorCode.VALIDATION_REQUIRED);
        assertFieldIssue(new CriteriaCommand(null, null, List.of(new DimensionScoreEdit("STYLE", null)), REASON, null, false, 1),
                "dimensions[0].score", PracticalErrorCode.VALIDATION_REQUIRED);
        assertFieldIssue(new CriteriaCommand(null, null, List.of(
                new DimensionScoreEdit("STYLE", BigDecimal.TEN),
                new DimensionScoreEdit("STYLE", BigDecimal.ONE)), REASON, null, false, 1),
                "dimensions[1].dimension", PracticalErrorCode.VALIDATION_DUPLICATE);
        assertFieldIssue(new CriteriaCommand(null, null, List.of(new DimensionScoreEdit("STYLE", new BigDecimal("-0.01"))),
                REASON, null, false, 1), "dimensions[0].score", PracticalErrorCode.GRADE_ADJUSTMENT_SCORE_OUT_OF_RANGE);
        assertFieldIssue(new CriteriaCommand(null, null, List.of(new DimensionScoreEdit("STYLE", new BigDecimal("100.01"))),
                REASON, null, false, 1), "dimensions[0].score", PracticalErrorCode.GRADE_ADJUSTMENT_SCORE_OUT_OF_RANGE);
        assertFieldIssue(new CriteriaCommand(null, null, List.of(new DimensionScoreEdit("STYLE", new BigDecimal("12.345"))),
                REASON, null, false, 1), "dimensions[0].score", PracticalErrorCode.GRADE_ADJUSTMENT_SCORE_PRECISION);
        assertFieldIssue(new CriteriaCommand(null, null, List.of(new DimensionScoreEdit("STYLE", BigDecimal.TEN)),
                null, null, false, 1), "reason", PracticalErrorCode.VALIDATION_REQUIRED);
        assertFieldIssue(new CriteriaCommand(null, null, List.of(new DimensionScoreEdit("STYLE", BigDecimal.TEN)),
                "   ", null, false, 1), "reason", PracticalErrorCode.VALIDATION_REQUIRED);
        assertFieldIssue(new CriteriaCommand(null, null, List.of(new DimensionScoreEdit("STYLE", BigDecimal.TEN)),
                REASON, null, false, null), "expected_revision", PracticalErrorCode.VALIDATION_REQUIRED);
        assertFieldIssue(new CriteriaCommand(null, null, List.of(new DimensionScoreEdit("STYLE", BigDecimal.TEN)),
                REASON, null, false, 0), "expected_revision", PracticalErrorCode.VALIDATION_OUT_OF_RANGE);

        List<GradeAdjustmentCriterion> dimsWithoutProfile = List.of(
                dimension(DimensionType.CORRECTNESS, "100", "100", "70", "70", false, "SANDBOX", false));
        when(baselineProvider.original(ATTEMPT, CORRECTION))
                .thenReturn(Optional.of(new Baseline(GradeAdjustmentKind.DIMENSION, dimsWithoutProfile, null)));

        assertThatThrownBy(() -> service.adjustCriteria(ATTEMPT, PROFESSOR, new CriteriaCommand(
                null, null, List.of(new DimensionScoreEdit("CORRECTNESS", new BigDecimal("80"))),
                REASON, null, false, 1)))
                .isInstanceOfSatisfying(GradeAdjustmentCriteriaUnavailableException.class,
                        ex -> assertThat(ex.field()).isEqualTo("dimensions"));
    }

    @Test
    void minimumTransitionsAndWaiverRulesApplyConsistentlyWithCriteria() {
        List<GradeAdjustmentCriterion> baselineRows = List.of(
                criterion("c1", "Correctness", "60", "60", "50", "60", false, "NON_DETERMINISTIC"),
                criterion("c2", "Tests", "40", "40", "60", "50", false, "DETERMINISTIC"));
        when(baselineProvider.original(ATTEMPT, CORRECTION))
                .thenReturn(Optional.of(new Baseline(GradeAdjustmentKind.CRITERION, baselineRows, null)));

        // Transition false -> true, plus waiver allowed because published requiredMinimumsMet is false
        GradeAdjustment rev2 = service.adjustCriteria(ATTEMPT, PROFESSOR, new CriteriaCommand(
                null, List.of(new CriterionScoreEdit("c1", new BigDecimal("70"))), null, REASON, null, true, 1));
        assertThat(rev2.requiredMinimumsMet()).isTrue();
        assertThat(rev2.minimumsWaived()).isTrue();

        // Transition true -> false is allowed (not rejected)
        when(adjustments.findLatest(ATTEMPT)).thenReturn(Optional.of(rev2));
        when(adjustments.findLatestCriteriaRevision(ATTEMPT)).thenReturn(Optional.of(rev2));
        when(adjustments.nextRevision(ATTEMPT)).thenReturn(3);

        GradeAdjustment rev3 = service.adjustCriteria(ATTEMPT, PROFESSOR, new CriteriaCommand(
                null, List.of(new CriterionScoreEdit("c1", new BigDecimal("40"))), null, REASON, null, false, 2));
        assertThat(rev3.requiredMinimumsMet()).isFalse();
        assertThat(rev3.minimumsWaived()).isFalse();

        // Waiver rejected when published requiredMinimumsMet is true
        when(adjustments.findLatest(ATTEMPT)).thenReturn(Optional.of(rev3));
        when(adjustments.findPublishedGrade(ATTEMPT))
                .thenReturn(Optional.of(new PublishedGrade(new BigDecimal("55.00"), CORRECTION, "COMPLETED", true)));
        org.mockito.Mockito.clearInvocations(adjustments);
        assertFieldIssue(new CriteriaCommand(
                null, List.of(new CriterionScoreEdit("c1", new BigDecimal("70"))), null, REASON, null, true, 3),
                "minimums_waived", PracticalErrorCode.VALIDATION_INVALID_VALUE);

        ArgumentCaptor<GradeRectifiedPayload> captor = ArgumentCaptor.forClass(GradeRectifiedPayload.class);
        verify(events, times(2)).publishGradeRectified(captor.capture());
        assertValidMotorContract(captor.getAllValues().get(0), GradeAdjustmentKind.CRITERION);
        assertValidMotorContract(captor.getAllValues().get(1), GradeAdjustmentKind.CRITERION);
    }

    @Test
    void disabledFlagBlocksDimensionsAsWellAsCriteriaWhileAllowingGlobal() {
        AttemptGradeAdjustmentService disabledService = new AttemptGradeAdjustmentService(
                adjustments, corrections, Clock.fixed(NOW, ZoneOffset.UTC), events, baselineProvider, false);

        assertThatThrownBy(() -> disabledService.adjustCriteria(ATTEMPT, PROFESSOR, new CriteriaCommand(
                null, null, List.of(new DimensionScoreEdit("STYLE", new BigDecimal("80"))), REASON, null, false, 1)))
                .isInstanceOf(GradeAdjustmentCriteriaDisabledException.class);
        verify(adjustments, never()).insert(any());

        GradeAdjustment global = disabledService.adjust(ATTEMPT, PROFESSOR,
                new AdjustCommand(new BigDecimal("80.00"), REASON, null, false));
        assertThat(global.quality()).isEqualByComparingTo("80.00");
    }

    static void assertValidMotorContract(GradeRectifiedPayload payload, GradeAdjustmentKind expectedKind) {
        assertThat(payload.attemptId()).isNotBlank();
        assertThat(payload.gradeRevision()).isGreaterThanOrEqualTo(2);
        assertThat(payload.quality()).isBetween(BigDecimal.ZERO, new BigDecimal("100"));
        assertThat(payload.auditId()).isNotNull();
        assertThat(payload.reason()).isNotBlank();
        assertThat(payload.performedByUserId()).isNotBlank();
        assertThat(payload.rectifiedAt()).isNotNull();

        List<RectifiedCriterion> criteria = payload.criteria();
        assertThat(criteria).isNotNull().isNotEmpty();
        assertThat(criteria).extracting(RectifiedCriterion::criterionId).doesNotHaveDuplicates();
        assertThat(criteria).allSatisfy(row -> {
            assertThat(row.kind()).isEqualTo(expectedKind);
            assertThat(row.weight()).isBetween(BigDecimal.ZERO, new BigDecimal("100"));
            assertThat(row.effectiveWeight()).isBetween(BigDecimal.ZERO, new BigDecimal("100"));
            assertThat(row.score()).isBetween(BigDecimal.ZERO, new BigDecimal("100"));
            assertThat(row.contribution()).isGreaterThanOrEqualTo(BigDecimal.ZERO);
            if (expectedKind == GradeAdjustmentKind.DIMENSION) {
                assertThat(DimensionType.valueOf(row.criterionId())).isNotNull();
                assertThat(row.minimum()).isNull();
                assertThat(row.minimumMet()).isNull();
                assertThat(row.capped()).isNotNull();
            } else {
                assertThat(row.capped()).isNull();
            }
        });
        if (expectedKind == GradeAdjustmentKind.DIMENSION) {
            assertThat(payload.requiredMinimumsMet()).isNull();
        }
    }

    private void assertFieldIssue(CriteriaCommand command, String field, PracticalErrorCode code) {
        assertThatThrownBy(() -> service.adjustCriteria(ATTEMPT, PROFESSOR, command))
                .isInstanceOfSatisfying(GradeAdjustmentValidationException.class, exception ->
                        assertThat(exception.issues()).anySatisfy(issue -> {
                            assertThat(issue.field()).isEqualTo(field);
                            assertThat(issue.code()).isEqualTo(code);
                        }));
        verify(adjustments, never()).insert(any());
    }

    private static GradeAdjustmentCriterion criterion(String id, String label, String weight, String effectiveWeight,
            String score, String minimum, boolean na, String source) {
        BigDecimal w = new BigDecimal(weight);
        BigDecimal ew = new BigDecimal(effectiveWeight);
        BigDecimal s = new BigDecimal(score);
        BigDecimal min = minimum == null ? null : new BigDecimal(minimum);
        Boolean minMet = !na && min != null ? s.compareTo(min) >= 0 : null;
        return new GradeAdjustmentCriterion(GradeAdjustmentKind.CRITERION, id, label, w, ew, s,
                BigDecimal.ZERO, min, minMet, na, false, source, null);
    }

    private static GradeAdjustmentCriterion dimension(DimensionType type, String weight, String effectiveWeight,
            String score, String contribution, boolean na, String source, boolean capped) {
        return new GradeAdjustmentCriterion(GradeAdjustmentKind.DIMENSION, type.name(), type.name(),
                new BigDecimal(weight), new BigDecimal(effectiveWeight), new BigDecimal(score),
                new BigDecimal(contribution), null, null, na, false, source, capped);
    }
}
