package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.AdjustCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentConflictException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentManualGradingException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentStaleException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentValidationException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository.PublishedGrade;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.events.kafka.GradeRectifiedPayload;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Revisions, the grade each one replaces, and the validation of every field of an adjustment.
 */
class AttemptGradeAdjustmentServiceTest {

    private static final String ATTEMPT = "attempt-1";
    private static final String PROFESSOR = "professor-1";
    private static final UUID CORRECTION = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ANNOUNCED = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID REVIEW = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");
    private static final BigDecimal CORRECTED = new BigDecimal("70.00");
    private static final BigDecimal NO_COMPILE_GRADE = new BigDecimal("0.00");
    private static final String REASON = "The code compiles; a missing semicolon cost the grade.";
    private static final int MAX_REASON = 2000;

    private AttemptGradeAdjustmentRepository adjustments;
    private EngineCorrectionJpaRepository corrections;
    private EventPublisher events;
    private AttemptGradeAdjustmentService service;

    @BeforeEach
    void setUp() {
        adjustments = mock(AttemptGradeAdjustmentRepository.class);
        corrections = mock(EngineCorrectionJpaRepository.class);
        events = mock(EventPublisher.class);
        service = new AttemptGradeAdjustmentService(adjustments, corrections, Clock.fixed(NOW, ZoneOffset.UTC),
                events);
        when(corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(ATTEMPT,
                EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.of(correction(CORRECTED)));
        when(adjustments.nextRevision(ATTEMPT)).thenReturn(2);
        when(adjustments.findLatest(ATTEMPT)).thenReturn(Optional.empty());
        when(adjustments.findPublishedGrade(ATTEMPT))
                .thenReturn(Optional.of(new PublishedGrade(CORRECTED, CORRECTION, "COMPLETED", null)));
    }

    @Test
    void aPublishedPlanUsesItsRealGlobalOwnerWithoutAnyInternalCorrection() {
        when(adjustments.planPinned(ATTEMPT)).thenReturn(true);
        when(adjustments.findPlanPublication(ATTEMPT)).thenReturn(Optional.of(ANNOUNCED));
        when(adjustments.findPublishedGrade(ATTEMPT)).thenReturn(Optional.of(new PublishedGrade(new BigDecimal("94.90"), ANNOUNCED, "COMPLETED", null)));
        when(corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(ATTEMPT,
                EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.empty());
        var result = service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null));
        assertThat(result.previousQuality()).isEqualByComparingTo("94.90");
        assertThat(result.correctionId()).isEqualTo(ANNOUNCED);
        verify(corrections, never()).findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(anyString(), any());
    }

    @Test
    void aPlanAttemptClosedAsACompilationFailureIsAdjustedFromItsAnnouncedZero() {
        when(adjustments.planPinned(ATTEMPT)).thenReturn(true);
        when(adjustments.findPlanPublication(ATTEMPT)).thenReturn(Optional.empty());
        when(adjustments.findPlanCompilationClosure(ATTEMPT)).thenReturn(Optional.of(ANNOUNCED));
        when(adjustments.findPublishedGrade(ATTEMPT)).thenReturn(Optional.of(
                new PublishedGrade(NO_COMPILE_GRADE, ANNOUNCED, "NO_COMPILE", null)));

        var result = service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null));

        assertThat(result.previousQuality()).isEqualByComparingTo(NO_COMPILE_GRADE);
        assertThat(result.correctionId()).isEqualTo(ANNOUNCED);
        verify(adjustments).insert(any());
        verify(events).publishGradeRectified(any());
        verify(corrections, never()).findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(anyString(), any());
    }

    @Test
    void aPlanAttemptWithNeitherAPublicationNorACompilationClosureIsRefused() {
        when(adjustments.planPinned(ATTEMPT)).thenReturn(true);
        when(adjustments.findPlanPublication(ATTEMPT)).thenReturn(Optional.empty());
        when(adjustments.findPlanCompilationClosure(ATTEMPT)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null)))
                .isInstanceOf(GradeAdjustmentConflictException.class)
                .hasMessage("The attempt has no published global plan correction to adjust.");
        verify(adjustments, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
    }

    @Test
    void anUnpublishedPlanCannotAdjustOrExposeAnInternalComponentGrade() {
        when(adjustments.planPinned(ATTEMPT)).thenReturn(true);
        when(adjustments.findPublishedGrade(ATTEMPT)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null)))
                .isInstanceOf(GradeAdjustmentConflictException.class);
        assertThat(service.view(ATTEMPT).currentQuality()).isNull();
        verify(adjustments, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
    }

    @Test
    void aPinnedComponentAnnouncementCannotBecomeTheGlobalRectificationSource() {
        when(adjustments.planPinned(ATTEMPT)).thenReturn(true);
        when(adjustments.findPlanPublication(ATTEMPT)).thenReturn(Optional.of(ANNOUNCED));
        assertThatThrownBy(() -> service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null)))
                .isInstanceOf(GradeAdjustmentConflictException.class);
        verify(adjustments, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
    }

    @Test
    void anAdjustmentDecidedOnARevisionThatIsNoLongerCurrentIsRefusedUnderTheLock() {
        assertThatThrownBy(() -> service.adjustIfCurrent(ATTEMPT, PROFESSOR, command("80", REASON, null), 2))
                .isInstanceOf(GradeAdjustmentStaleException.class);

        verify(adjustments, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
    }

    @Test
    void anAdjustmentDecidedOnTheCurrentRevisionIsAppended() {
        GradeAdjustment stored = service.adjustIfCurrent(ATTEMPT, PROFESSOR, command("80", REASON, null), 1);

        assertThat(stored.gradeRevision()).isEqualTo(2);
        verify(adjustments).insert(stored);
    }

    @Test
    void firstAdjustmentIsRevisionTwoAndReplacesTheCorrectedGrade() {
        GradeAdjustment stored = service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null));

        GradeAdjustment inserted = captured();
        assertThat(inserted).isEqualTo(stored);
        assertThat(inserted.gradeRevision()).isEqualTo(2);
        assertThat(inserted.previousQuality()).isEqualByComparingTo("70.00");
        assertThat(inserted.quality()).isEqualByComparingTo("80.00");
        assertThat(inserted.performedBy()).isEqualTo(PROFESSOR);
        assertThat(inserted.confirmedAt()).isEqualTo(NOW);
        assertThat(inserted.correctionId()).isEqualTo(CORRECTION);
        assertThat(inserted.codeReviewId()).isNull();
        assertThat(inserted.adjustmentId()).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"MANUAL", "MIXED"})
    void anAttemptTheMotorGradesByHandIsNeverAdjusted(String mode) {
        when(adjustments.findGradingMode(ATTEMPT)).thenReturn(Optional.of(mode));

        assertThatThrownBy(() -> service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null)))
                .isInstanceOf(GradeAdjustmentManualGradingException.class);

        verify(adjustments, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"AUTOMATIC", "SOMETHING_NEW"})
    void anAutomaticOrUnknownModeStillAllowsTheAdjustment(String mode) {
        when(adjustments.findGradingMode(ATTEMPT)).thenReturn(Optional.of(mode));

        assertThat(service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null))).isNotNull();

        verify(adjustments).insert(any(GradeAdjustment.class));
    }

    @Test
    void anAttemptWithoutModeStillAllowsTheAdjustment() {
        when(adjustments.findGradingMode(ATTEMPT)).thenReturn(Optional.empty());

        assertThat(service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null))).isNotNull();
    }

    @Test
    void everyAdjustmentQueuesTheEventOfTheStoredRowWithoutAnyFlag() {
        GradeAdjustment stored = service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null));

        ArgumentCaptor<GradeRectifiedPayload> published = ArgumentCaptor.forClass(GradeRectifiedPayload.class);
        InOrder order = inOrder(adjustments, events);
        order.verify(adjustments).insert(any(GradeAdjustment.class));
        order.verify(events).publishGradeRectified(published.capture());
        GradeRectifiedPayload payload = published.getValue();
        assertThat(payload.attemptId()).isEqualTo(ATTEMPT);
        assertThat(payload.gradeRevision()).isEqualTo(2);
        assertThat(payload.previousQuality()).isEqualByComparingTo("70.00");
        assertThat(payload.quality()).isEqualByComparingTo("80.00");
        assertThat(payload.auditId()).isEqualTo(stored.adjustmentId());
        assertThat(payload.reason()).isEqualTo(REASON);
        assertThat(payload.performedByUserId()).isEqualTo(PROFESSOR);
        assertThat(payload.rectifiedAt()).isEqualTo(NOW);
        assertThat(payload.minimumsWaived()).isNull();
    }

    @Test
    void thePreviousGradeOfTheEventKeepsAtMostTwoDecimalsAndTheNewGradeIsNotRounded() {
        when(adjustments.findPublishedGrade(ATTEMPT))
                .thenReturn(Optional.of(new PublishedGrade(new BigDecimal("70.456"), CORRECTION, "COMPLETED", null)));

        service.adjust(ATTEMPT, PROFESSOR, command("80.25", REASON, null));

        ArgumentCaptor<GradeRectifiedPayload> published = ArgumentCaptor.forClass(GradeRectifiedPayload.class);
        verify(events).publishGradeRectified(published.capture());
        assertThat(published.getValue().previousQuality()).isEqualTo(new BigDecimal("70.46"));
        assertThat(published.getValue().quality()).isEqualTo(new BigDecimal("80.25"));
    }

    @Test
    void anInvalidAdjustmentQueuesNothing() {

        assertThatThrownBy(() -> service.adjust(ATTEMPT, PROFESSOR, command("80", "a".repeat(MAX_REASON + 1), null)))
                .isInstanceOf(GradeAdjustmentValidationException.class);

        verify(events, never()).publishGradeRectified(any());
    }

    @Test
    void secondAdjustmentIsRevisionThreeAndReplacesTheFirstAdjustment() {
        GradeAdjustment first = service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null));
        when(adjustments.nextRevision(ATTEMPT)).thenReturn(3);
        when(adjustments.findLatest(ATTEMPT)).thenReturn(Optional.of(first));

        service.adjust(ATTEMPT, PROFESSOR, command("85.5", REASON, null));

        GradeAdjustment second = captured();
        assertThat(second.gradeRevision()).isEqualTo(3);
        assertThat(second.previousQuality()).isEqualByComparingTo("80.00");
        assertThat(second.quality()).isEqualByComparingTo("85.50");
    }

    @Test
    void anAnnouncedNoCompileIsTheBaseAsZeroEvenAfterANewerGradedCorrection() {
        when(adjustments.findPublishedGrade(ATTEMPT))
                .thenReturn(Optional.of(new PublishedGrade(new BigDecimal("0.00"), ANNOUNCED, "NO_COMPILE", null)));

        service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null));

        assertThat(captured().previousQuality()).isEqualByComparingTo("0.00");
        assertThat(captured().previousQuality().scale()).isEqualTo(2);
        assertThat(captured().quality()).isEqualByComparingTo("80.00");
        assertThat(captured().correctionId()).isEqualTo(ANNOUNCED);
    }

    @Test
    void theBaseIsTheAnnouncedGradeAndNotTheNewestFinalCorrection() {
        when(corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(ATTEMPT,
                EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.of(correction(new BigDecimal("95.00"))));
        when(adjustments.findPublishedGrade(ATTEMPT))
                .thenReturn(Optional.of(new PublishedGrade(new BigDecimal("60.00"), ANNOUNCED, "COMPLETED", null)));

        service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null));

        assertThat(captured().previousQuality()).isEqualByComparingTo("60.00");
        assertThat(captured().correctionId()).isEqualTo(ANNOUNCED);
    }

    @Test
    void anAnnouncedGradeWithoutCorrectionRowKeepsTheFinalCorrectionAsReference() {
        when(adjustments.findPublishedGrade(ATTEMPT))
                .thenReturn(Optional.of(new PublishedGrade(new BigDecimal("75.00"), null, "COMPLETED", null)));

        service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null));

        assertThat(captured().previousQuality()).isEqualByComparingTo("75.00");
        assertThat(captured().correctionId()).isEqualTo(CORRECTION);
    }

    @Test
    void aFirstAdjustmentWithoutAnAnnouncedGradeConflictsAndWritesNothing() {
        when(adjustments.findPublishedGrade(ATTEMPT)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null)))
                .isInstanceOf(GradeAdjustmentConflictException.class);
        verify(adjustments, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
    }

    @Test
    void aLaterRevisionReplacesThePreviousAdjustmentAndNotTheAnnouncedGrade() {
        when(adjustments.findLatest(ATTEMPT)).thenReturn(Optional.of(adjustment(2, "88.00")));
        when(adjustments.nextRevision(ATTEMPT)).thenReturn(3);
        when(adjustments.findPublishedGrade(ATTEMPT))
                .thenReturn(Optional.of(new PublishedGrade(new BigDecimal("60.00"), ANNOUNCED, "COMPLETED", null)));

        service.adjust(ATTEMPT, PROFESSOR, command("90", REASON, null));

        assertThat(captured().gradeRevision()).isEqualTo(3);
        assertThat(captured().previousQuality()).isEqualByComparingTo("88.00");
    }

    @Test
    void viewOfAFinalCorrectionWithoutQualityShowsZeroAsTheCurrentGrade() {
        when(adjustments.findAll(ATTEMPT)).thenReturn(List.of());
        when(adjustments.findPublishedGrade(ATTEMPT)).thenReturn(Optional.empty());
        when(corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(ATTEMPT,
                EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.of(correction(null)));

        AttemptGradeAdjustmentService.GradeView view = service.view(ATTEMPT);

        assertThat(view.currentRevision()).isEqualTo(1);
        assertThat(view.currentQuality()).isEqualByComparingTo("0.00");
        assertThat(view.currentQuality().scale()).isEqualTo(2);
    }

    @Test
    void anAttemptWithoutFinalCorrectionNorAnnouncedGradeConflictsAndWritesNothing() {
        when(corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(ATTEMPT,
                EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.empty());
        when(adjustments.findPublishedGrade(ATTEMPT)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null)))
                .isInstanceOf(GradeAdjustmentConflictException.class)
                .hasMessage("The attempt has no final correction to adjust.");
        verify(adjustments, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
    }

    @Test
    void anInlineAttemptIsAdjustedFromItsAnnouncedGradeWithoutCorrectionRow() {
        when(corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(ATTEMPT,
                EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.empty());
        when(adjustments.findPublishedGrade(ATTEMPT))
                .thenReturn(Optional.of(new PublishedGrade(new BigDecimal("50.00"), null, "COMPLETED", null)));

        service.adjust(ATTEMPT, PROFESSOR, command("85", REASON, null));

        GradeAdjustment inserted = captured();
        assertThat(inserted.gradeRevision()).isEqualTo(2);
        assertThat(inserted.previousQuality()).isEqualByComparingTo("50.00");
        assertThat(inserted.quality()).isEqualByComparingTo("85.00");
        assertThat(inserted.correctionId()).isNull();
        ArgumentCaptor<GradeRectifiedPayload> published = ArgumentCaptor.forClass(GradeRectifiedPayload.class);
        verify(events).publishGradeRectified(published.capture());
        assertThat(published.getValue().previousQuality()).isEqualByComparingTo("50.00");
        assertThat(published.getValue().quality()).isEqualByComparingTo("85.00");
    }

    @Test
    void aLaterInlineAdjustmentReplacesThePreviousOne() {
        when(corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(ATTEMPT,
                EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.empty());
        when(adjustments.findPublishedGrade(ATTEMPT))
                .thenReturn(Optional.of(new PublishedGrade(new BigDecimal("50.00"), null, "COMPLETED", null)));
        when(adjustments.findLatest(ATTEMPT)).thenReturn(Optional.of(adjustment(2, "85.00")));
        when(adjustments.nextRevision(ATTEMPT)).thenReturn(3);

        service.adjust(ATTEMPT, PROFESSOR, command("60", REASON, null));

        assertThat(captured().gradeRevision()).isEqualTo(3);
        assertThat(captured().previousQuality()).isEqualByComparingTo("85.00");
        assertThat(captured().correctionId()).isNull();
    }

    @Test
    void theLockIsTakenBeforeTheNextRevisionIsRead() {
        service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null));

        InOrder order = inOrder(adjustments);
        order.verify(adjustments).lockAttempt(ATTEMPT);
        order.verify(adjustments).nextRevision(ATTEMPT);
        order.verify(adjustments).insert(any());
    }

    @Test
    void qualityIsRequired() {
        assertRejected(command(null, REASON, null), "quality", PracticalErrorCode.VALIDATION_REQUIRED);
    }

    @Test
    void qualityOutsideZeroToOneHundredIsRejected() {
        assertRejected(command("100.01", REASON, null), "quality", PracticalErrorCode.VALIDATION_OUT_OF_RANGE);
        assertRejected(command("-0.01", REASON, null), "quality", PracticalErrorCode.VALIDATION_OUT_OF_RANGE);
    }

    @Test
    void qualityWithMoreThanTwoDecimalsIsRejectedWithoutRounding() {
        assertRejected(command("80.005", REASON, null), "quality", PracticalErrorCode.VALIDATION_INVALID_FORMAT);
        verify(adjustments, never()).insert(any());
    }

    @Test
    void theLimitsAndTrailingZerosAreAccepted() {
        service.adjust(ATTEMPT, PROFESSOR, command("0", REASON, null));
        assertThat(captured().quality()).isEqualByComparingTo("0.00");

        service.adjust(ATTEMPT, PROFESSOR, command("100.00", REASON, null));
        assertThat(captured().quality()).isEqualByComparingTo("100.00");

        service.adjust(ATTEMPT, PROFESSOR, command("80.500", REASON, null));
        assertThat(captured().quality()).isEqualByComparingTo("80.50");
    }

    @Test
    void reasonIsTrimmed() {
        service.adjust(ATTEMPT, PROFESSOR, command("80", "  Missing semicolon.  ", null));
        assertThat(captured().reason()).isEqualTo("Missing semicolon.");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "\t\n"})
    void aMissingReasonStoresAndPublishesTheStandardText(String reason) {
        service.adjust(ATTEMPT, PROFESSOR, command("80", reason, null));

        assertThat(captured().reason()).isEqualTo("Ajuste del docente sin motivo indicado");
        ArgumentCaptor<GradeRectifiedPayload> published = ArgumentCaptor.forClass(GradeRectifiedPayload.class);
        verify(events).publishGradeRectified(published.capture());
        assertThat(published.getValue().reason()).isEqualTo("Ajuste del docente sin motivo indicado");
    }

    @Test
    void aWaiverWithoutReasonStoresTheStandardText() {
        when(adjustments.findPublishedGrade(ATTEMPT)).thenReturn(Optional.of(failedMinimums()));

        service.adjust(ATTEMPT, PROFESSOR, new AdjustCommand(new BigDecimal("80"), null, null, true));

        assertThat(captured().minimumsWaived()).isTrue();
        assertThat(captured().reason()).isEqualTo("Ajuste del docente sin motivo indicado");
    }

    @Test
    void reasonLongerThanTwoThousandCharactersIsRejected() {
        assertRejected(command("80", "a".repeat(MAX_REASON + 1), null), "reason",
                PracticalErrorCode.VALIDATION_TOO_LONG);

        service.adjust(ATTEMPT, PROFESSOR, command("80", "a".repeat(MAX_REASON), null));
        assertThat(captured().reason()).hasSize(MAX_REASON);
    }

    @Test
    void reasonLengthIsCountedInCharactersNotUtf16Units() {
        String emoji = "😀";
        service.adjust(ATTEMPT, PROFESSOR, command("80", emoji.repeat(MAX_REASON), null));
        assertThat(captured().reason().codePointCount(0, captured().reason().length())).isEqualTo(MAX_REASON);
    }

    @Test
    void citedCodeReviewMustBePublishedInTheSameAttempt() {
        when(adjustments.isPublishedReviewOf(ATTEMPT, REVIEW)).thenReturn(false);

        assertRejected(command("80", REASON, REVIEW), "code_review_id", PracticalErrorCode.VALIDATION_INVALID_VALUE);
        verify(adjustments, never()).insert(any());
    }

    @Test
    void aPublishedCodeReviewOfTheAttemptIsStoredWithTheAdjustment() {
        when(adjustments.isPublishedReviewOf(ATTEMPT, REVIEW)).thenReturn(true);

        service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, REVIEW));

        assertThat(captured().codeReviewId()).isEqualTo(REVIEW);
    }

    @Test
    void everyBrokenFieldIsReportedTogether() {
        AdjustCommand bad = new AdjustCommand(null, "a".repeat(MAX_REASON + 1), null, false);

        assertThatThrownBy(() -> service.adjust(ATTEMPT, PROFESSOR, bad))
                .isInstanceOfSatisfying(GradeAdjustmentValidationException.class, exception -> assertThat(
                        exception.issues()).extracting(FieldIssue::field).containsExactly("quality", "reason"));
    }

    @Test
    void viewOfAnAttemptWithoutAdjustmentsShowsRevisionOneAndTheCorrectedGrade() {
        when(adjustments.findAll(ATTEMPT)).thenReturn(List.of());

        AttemptGradeAdjustmentService.GradeView view = service.view(ATTEMPT);

        assertThat(view.currentRevision()).isEqualTo(1);
        assertThat(view.currentQuality()).isEqualByComparingTo("70.00");
        assertThat(view.adjustments()).isEmpty();
    }

    @Test
    void viewOfAnAttemptWithoutAdjustmentsShowsTheAnnouncedGradeOverANewerCorrection() {
        when(adjustments.findAll(ATTEMPT)).thenReturn(List.of());
        when(adjustments.findPublishedGrade(ATTEMPT))
                .thenReturn(Optional.of(new PublishedGrade(new BigDecimal("60.00"), ANNOUNCED, "COMPLETED", null)));

        AttemptGradeAdjustmentService.GradeView view = service.view(ATTEMPT);

        assertThat(view.currentRevision()).isEqualTo(1);
        assertThat(view.currentQuality()).isEqualByComparingTo("60.00");
    }

    @Test
    void viewShowsTheNewestAdjustmentAsCurrent() {
        GradeAdjustment newest = adjustment(3, "85.50");
        when(adjustments.findAll(ATTEMPT)).thenReturn(List.of(newest, adjustment(2, "80.00")));

        AttemptGradeAdjustmentService.GradeView view = service.view(ATTEMPT);

        assertThat(view.currentRevision()).isEqualTo(3);
        assertThat(view.currentQuality()).isEqualByComparingTo("85.50");
    }

    @Test
    void viewShowsTheMinimumFactAnnouncedToTheMotor() {
        when(adjustments.findAll(ATTEMPT)).thenReturn(List.of());
        when(adjustments.findPublishedGrade(ATTEMPT)).thenReturn(Optional.of(failedMinimums()));

        assertThat(service.view(ATTEMPT).requiredMinimumsMet()).isFalse();

        when(adjustments.findAll(ATTEMPT)).thenReturn(List.of(adjustment(2, "80.00")));
        assertThat(service.view(ATTEMPT).requiredMinimumsMet()).isFalse();
    }

    @Test
    void viewOfAnAttemptWithoutAnnouncedFactHasNoMinimumFact() {
        when(adjustments.findAll(ATTEMPT)).thenReturn(List.of());

        assertThat(service.view(ATTEMPT).requiredMinimumsMet()).isNull();
    }

    @Test
    void anAttemptClosedWithFailedMinimumsCanWaiveThemAndTheEventSaysSo() {
        when(adjustments.findPublishedGrade(ATTEMPT)).thenReturn(Optional.of(failedMinimums()));

        GradeAdjustment stored = service.adjust(ATTEMPT, PROFESSOR, waiving("80"));

        assertThat(stored.minimumsWaived()).isTrue();
        assertThat(captured().minimumsWaived()).isTrue();
        ArgumentCaptor<GradeRectifiedPayload> published = ArgumentCaptor.forClass(GradeRectifiedPayload.class);
        verify(events).publishGradeRectified(published.capture());
        assertThat(published.getValue().minimumsWaived()).isTrue();
    }

    @Test
    void anAdjustmentWithoutWaiverOfAnAttemptWithFailedMinimumsKeepsThemApplied() {
        when(adjustments.findPublishedGrade(ATTEMPT)).thenReturn(Optional.of(failedMinimums()));

        GradeAdjustment stored = service.adjust(ATTEMPT, PROFESSOR, command("80", REASON, null));

        assertThat(stored.minimumsWaived()).isFalse();
        ArgumentCaptor<GradeRectifiedPayload> published = ArgumentCaptor.forClass(GradeRectifiedPayload.class);
        verify(events).publishGradeRectified(published.capture());
        assertThat(published.getValue().minimumsWaived()).isNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true})
    @NullSource
    void aWaiverIsRejectedUnlessTheMotorClosedTheAttemptWithFailedMinimums(Boolean requiredMinimumsMet) {
        when(adjustments.findPublishedGrade(ATTEMPT))
                .thenReturn(Optional.of(new PublishedGrade(CORRECTED, CORRECTION, "COMPLETED", requiredMinimumsMet)));

        assertRejected(waiving("80"), "minimums_waived", PracticalErrorCode.VALIDATION_INVALID_VALUE);

        verify(adjustments, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
    }

    @Test
    void latestDelegatesToTheRepository() {
        GradeAdjustment newest = adjustment(2, "80.00");
        when(adjustments.findLatest(ATTEMPT)).thenReturn(Optional.of(newest));

        assertThat(service.latest(ATTEMPT)).contains(newest);
    }

    private void assertRejected(AdjustCommand command, String field, PracticalErrorCode code) {
        assertThatThrownBy(() -> service.adjust(ATTEMPT, PROFESSOR, command))
                .isInstanceOfSatisfying(GradeAdjustmentValidationException.class, exception -> assertThat(
                        exception.issues()).anySatisfy(issue -> {
                            assertThat(issue.field()).isEqualTo(field);
                            assertThat(issue.code()).isEqualTo(code);
                        }));
    }

    private GradeAdjustment captured() {
        ArgumentCaptor<GradeAdjustment> captor = ArgumentCaptor.forClass(GradeAdjustment.class);
        verify(adjustments, atLeastOnce()).insert(captor.capture());
        return captor.getValue();
    }

    private static AdjustCommand command(String quality, String reason, UUID codeReviewId) {
        return new AdjustCommand(quality == null ? null : new BigDecimal(quality), reason, codeReviewId, false);
    }

    private static AdjustCommand waiving(String quality) {
        return new AdjustCommand(new BigDecimal(quality), REASON, null, true);
    }

    private static PublishedGrade failedMinimums() {
        return new PublishedGrade(CORRECTED, CORRECTION, "COMPLETED", false);
    }

    private static EngineCorrectionEntity correction(BigDecimal quality) {
        return EngineCorrectionEntity.builder().id(CORRECTION).quality(quality)
                .status(EngineCorrectionStatus.COMPLETED).build();
    }

    private static GradeAdjustment adjustment(int revision, String quality) {
        return new GradeAdjustment(UUID.randomUUID(), ATTEMPT, revision, CORRECTED, new BigDecimal(quality), REASON,
                PROFESSOR, NOW, CORRECTION, null, GradeAdjustmentOrigin.MANUAL, null, false);
    }
}
