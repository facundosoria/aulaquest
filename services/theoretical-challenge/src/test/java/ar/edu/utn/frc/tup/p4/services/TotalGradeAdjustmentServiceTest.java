package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.corrections.AdjustedTotalGradeResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionReasons;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.entities.EvaluationRevisionEntity;
import ar.edu.utn.frc.tup.p4.models.RevisionStatus;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** D-H: el profesor fija la nota total de un intento. */
class TotalGradeAdjustmentServiceTest {

    private static final UUID ATTEMPT = UUID.randomUUID();
    private static final UUID ORGANIZATION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final String TEACHER = "42";

    private final EvaluationRepository evaluations = mock(EvaluationRepository.class);
    private final ContentRepository contents = mock(ContentRepository.class);
    private final ContentAccessGuard access = mock(ContentAccessGuard.class);
    private final GradeRevisionService revisions = mock(GradeRevisionService.class);
    private final EvaluationRevisionRepository preparations = mock(EvaluationRevisionRepository.class);
    private final IntegrityAnnulmentLiftService annulmentLifts = mock(IntegrityAnnulmentLiftService.class);

    private TotalGradeAdjustmentService service;
    private EvaluationEntity evaluation;

    @BeforeEach
    void setUp() {
        service = new TotalGradeAdjustmentService(evaluations, contents, access, revisions, preparations, annulmentLifts);
        evaluation = EvaluationEntity.builder().id(UUID.randomUUID()).contentId(UUID.randomUUID())
                .status(EvaluationStatus.FINAL).grade(new BigDecimal("40.00")).gradeRevision(1).build();
        when(evaluations.findRefByDeliveryIdAndOrganizationId(ATTEMPT, ORGANIZATION_ID))
                .thenReturn(Optional.of(new EvaluationRepository.DeliveryRef(evaluation.getId(), evaluation.getContentId())));
        when(contents.findByIdAndOrganizationIdAndDeletedAtIsNull(evaluation.getContentId(), ORGANIZATION_ID))
                .thenReturn(Optional.of(contentBy(TEACHER)));
        when(evaluations.lockById(evaluation.getId())).thenReturn(Optional.of(evaluation));
        when(contents.findGradeScaleByIdAndOrganizationId(evaluation.getContentId(), ORGANIZATION_ID))
                .thenReturn(Optional.of(100));
    }

    private void confirmReturns(final GradeRevisionService.Outcome outcome, final UUID audit) {
        when(revisions.confirm(any(), any())).thenAnswer(invocation -> {
            final GradeRevisionService.GradeChange change = invocation.getArgument(1);
            if (outcome == GradeRevisionService.Outcome.RECTIFIED) {
                evaluation.setGrade(change.newGrade());
            }
            return new GradeRevisionService.GradeConfirmation(outcome, 2, audit);
        });
    }

    private GradeRevisionService.GradeChange sentChange() {
        final ArgumentCaptor<GradeRevisionService.GradeChange> captor =
                ArgumentCaptor.forClass(GradeRevisionService.GradeChange.class);
        verify(revisions).confirm(any(), captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("D-H: sube la nota por encima de lo que dan las respuestas, con origen TOTAL_ADJUSTMENT")
    void raisesTheGrade() {
        final UUID audit = UUID.randomUUID();
        confirmReturns(GradeRevisionService.Outcome.RECTIFIED, audit);

        final AdjustedTotalGradeResponse response = service.adjustForAttempt(ORGANIZATION_ID, TEACHER, ATTEMPT,
                new BigDecimal("100"), "premio");

        assertThat(response.changed()).isTrue();
        assertThat(response.grade()).isEqualByComparingTo("100");
        assertThat(response.auditId()).isEqualTo(audit);
        assertThat(sentChange().origin()).isEqualTo(RectificationOrigin.TOTAL_ADJUSTMENT);
        assertThat(sentChange().reason()).isEqualTo("premio");
        assertThat(sentChange().actorId()).isEqualTo(TEACHER);
    }

    @Test
    @DisplayName("D-H: baja la nota a 0")
    void lowersTheGradeToZero() {
        confirmReturns(GradeRevisionService.Outcome.RECTIFIED, UUID.randomUUID());

        final AdjustedTotalGradeResponse response = service.adjustForAttempt(ORGANIZATION_ID, TEACHER, ATTEMPT,
                BigDecimal.ZERO, null);

        assertThat(response.grade()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("D-H + D-J: sin motivo viaja el texto estandar")
    void missingReasonUsesTheStandardText() {
        confirmReturns(GradeRevisionService.Outcome.RECTIFIED, UUID.randomUUID());

        service.adjustForAttempt(ORGANIZATION_ID, TEACHER, ATTEMPT, new BigDecimal("60"), "  ");

        assertThat(sentChange().reason()).isEqualTo(CorrectionReasons.DEFAULT_MANUAL_REASON);
    }

    @Test
    @DisplayName("D-H + HU71: en escala 10 la nota se guarda de 0 a 100")
    void scaleTenIsStoredOutOfOneHundred() {
        when(contents.findGradeScaleByIdAndOrganizationId(evaluation.getContentId(), ORGANIZATION_ID))
                .thenReturn(Optional.of(10));
        confirmReturns(GradeRevisionService.Outcome.RECTIFIED, UUID.randomUUID());

        service.adjustForAttempt(ORGANIZATION_ID, TEACHER, ATTEMPT, new BigDecimal("8.5"), null);

        assertThat(sentChange().newGrade()).isEqualByComparingTo("85.00");
    }

    @Test
    @DisplayName("D-H: una nota mayor que la escala del cuestionario da 400 y no se confirma")
    void gradeAboveTheScaleIsRejected() {
        when(contents.findGradeScaleByIdAndOrganizationId(evaluation.getContentId(), ORGANIZATION_ID))
                .thenReturn(Optional.of(10));

        assertThatThrownBy(() -> service.adjustForAttempt(ORGANIZATION_ID, TEACHER, ATTEMPT,
                new BigDecimal("10.01"), null))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(revisions, never()).confirm(any(), any());
    }

    @Test
    @DisplayName("D-H: repetir la misma nota no crea revision")
    void sameGradeIsNotAChange() {
        confirmReturns(GradeRevisionService.Outcome.UNCHANGED, null);

        final AdjustedTotalGradeResponse response = service.adjustForAttempt(ORGANIZATION_ID, TEACHER, ATTEMPT,
                new BigDecimal("40"), null);

        assertThat(response.changed()).isFalse();
        assertThat(response.auditId()).isNull();
    }

    @Test
    @DisplayName("D-H: si el motor todavia no tiene nota da 409")
    void withoutAGradeInTheEngineIs409() {
        confirmReturns(GradeRevisionService.Outcome.NOT_FINAL, null);

        assertThatThrownBy(() -> service.adjustForAttempt(ORGANIZATION_ID, TEACHER, ATTEMPT,
                new BigDecimal("50"), null))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    /** Un contenido de este autor, con el id del contenido de la evaluacion. */
    private ContentEntity contentBy(final String author) {
        return new ContentEntity(ORGANIZATION_ID, UUID.randomUUID(), author, Instant.now());
    }

    @Test
    @DisplayName("D-H: el profesor dueno fija la nota del intento con 200, sin correccion manual")
    void teacherOwnerAdjustsTheAttemptWithoutACorrection() {
        confirmReturns(GradeRevisionService.Outcome.RECTIFIED, UUID.randomUUID());

        final AdjustedTotalGradeResponse response = service.adjustForAttempt(ORGANIZATION_ID, TEACHER, ATTEMPT,
                new BigDecimal("75"), "ajuste");

        assertThat(response.changed()).isTrue();
        assertThat(response.grade()).isEqualByComparingTo("75");
        assertThat(sentChange().origin()).isEqualTo(RectificationOrigin.TOTAL_ADJUSTMENT);
        assertThat(sentChange().actorId()).isEqualTo(TEACHER);
    }

    @Test
    @DisplayName("HU116: una rectificacion a mano levanta las anulaciones vigentes del intento, con el profesor y el asiento")
    void aManualRectificationLiftsTheAnnulments() {
        final UUID audit = UUID.randomUUID();
        confirmReturns(GradeRevisionService.Outcome.RECTIFIED, audit);

        service.adjustForAttempt(ORGANIZATION_ID, TEACHER, ATTEMPT, new BigDecimal("75"), "ajuste");

        verify(annulmentLifts).liftByRectification(evaluation, audit, TEACHER);
    }

    @Test
    @DisplayName("HU116: la misma nota no cambia nada y no levanta la anulacion")
    void sameGradeDoesNotLiftTheAnnulments() {
        confirmReturns(GradeRevisionService.Outcome.UNCHANGED, null);

        service.adjustForAttempt(ORGANIZATION_ID, TEACHER, ATTEMPT, new BigDecimal("40"), "sin cambio");

        verify(annulmentLifts, never()).liftByRectification(any(), any(), any());
    }

    @Test
    @DisplayName("D-H: quien no corrige el curso del contenido recibe 403 y no se toca la nota")
    void anotherTeachersAttemptIsDenied() {
        doThrow(new OwnershipDeniedException("el docente no corrige el curso")).when(access)
                .requireCorrector(any(), eq("99"));

        assertThatThrownBy(() -> service.adjustForAttempt(ORGANIZATION_ID, "99", ATTEMPT,
                new BigDecimal("50"), null))
                .isInstanceOf(OwnershipDeniedException.class);
        verify(evaluations, never()).lockById(any());
        verify(revisions, never()).confirm(any(), any());
    }

    @Test
    @DisplayName("D-H: un intento inexistente da 404")
    void unknownAttemptIs404() {
        when(evaluations.findRefByDeliveryIdAndOrganizationId(ATTEMPT, ORGANIZATION_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.adjustForAttempt(ORGANIZATION_ID, TEACHER, ATTEMPT,
                new BigDecimal("50"), null))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(revisions, never()).confirm(any(), any());
    }

    @Test
    @DisplayName("D-H: un intento cuyo contenido no existe da 404 y no se toca la nota")
    void attemptWithoutContentIs404() {
        when(contents.findByIdAndOrganizationIdAndDeletedAtIsNull(evaluation.getContentId(), ORGANIZATION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.adjustForAttempt(ORGANIZATION_ID, TEACHER, ATTEMPT,
                new BigDecimal("50"), null))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(evaluations, never()).lockById(any());
    }

    @Test
    @DisplayName("D-H: la escala del cuestionario sigue valiendo, con 400 si la nota la excede")
    void adjustForAttemptRespectsTheScale() {
        when(contents.findGradeScaleByIdAndOrganizationId(evaluation.getContentId(), ORGANIZATION_ID))
                .thenReturn(Optional.of(10));

        assertThatThrownBy(() -> service.adjustForAttempt(ORGANIZATION_ID, TEACHER, ATTEMPT,
                new BigDecimal("10.01"), null))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(revisions, never()).confirm(any(), any());
    }

    private EvaluationRevisionEntity openConflict() {
        final EvaluationRevisionEntity conflict = new EvaluationRevisionEntity();
        conflict.setStatus(RevisionStatus.INCOMPATIBLE);
        conflict.setIncompatibleItems(RevisionStatus.TOTAL_ADJUSTMENT_CONFLICT);
        conflict.setBaseGradeRevision(1);
        return conflict;
    }

    @Test
    @DisplayName("D-H + O-6: reajustar el total con un conflicto abierto lo re-basa a la revision nueva")
    void readjustingRebasesTheOpenConflict() {
        final EvaluationRevisionEntity conflict = openConflict();
        when(preparations.findUnfinished(evaluation.getId())).thenReturn(List.of(conflict));
        confirmReturns(GradeRevisionService.Outcome.RECTIFIED, UUID.randomUUID());

        service.adjustForAttempt(ORGANIZATION_ID, TEACHER, ATTEMPT, new BigDecimal("90"), null);

        assertThat(conflict.getBaseGradeRevision()).isEqualTo(2);
        assertThat(conflict.getStatus()).isEqualTo(RevisionStatus.INCOMPATIBLE);
    }

    @Test
    @DisplayName("D-H + O-6: repetir la misma nota no toca el conflicto abierto")
    void sameGradeLeavesTheOpenConflictAlone() {
        final EvaluationRevisionEntity conflict = openConflict();
        when(preparations.findUnfinished(evaluation.getId())).thenReturn(List.of(conflict));
        confirmReturns(GradeRevisionService.Outcome.UNCHANGED, null);

        service.adjustForAttempt(ORGANIZATION_ID, TEACHER, ATTEMPT, new BigDecimal("40"), null);

        assertThat(conflict.getBaseGradeRevision()).isEqualTo(1);
    }
}
