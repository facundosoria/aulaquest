package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.corrections.ResolveTotalGradeConflictRequest.Choice;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationRevisionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradeRectificationEntity;
import ar.edu.utn.frc.tup.p4.entities.RecalculationEntity;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.models.RevisionStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeRectificationRepository;
import ar.edu.utn.frc.tup.p4.repositories.RecalculationRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** O-6 / HU53: la decision docente conserva o rectifica desde la ultima nota enviada, por intento. */
@ExtendWith(MockitoExtension.class)
class ManualTotalConflictServiceTest {

    /** Profesor del contenido. */
    private static final String TEACHER = "prof-1";
    /** Organizacion del contenido de prueba. */
    private static final UUID ORGANIZATION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    /** Id de entrega del intento: el attempt_id que lista y resuelve el profesor. */
    private static final UUID ATTEMPT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    /** Contenido propio del intento. */
    private static final UUID CONTENT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    /** Evaluacion del intento. */
    private static final UUID EVALUATION_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    /** Pedido HU53. */
    private static final Long JOB_ID = 5L;
    /** Instante de decision. */
    private static final Instant NOW = Instant.parse("2026-10-27T12:00:00Z");

    /** Contenidos, para la autoria. */
    @Mock
    private ContentRepository contents;
    /** Intentos entregados y bloqueo. */
    @Mock
    private ContentAccessGuard access;

    @Mock
    private EvaluationRepository evaluations;
    /** Detalle academico. */
    @Mock
    private EvaluationItemRepository details;
    /** Preparaciones. */
    @Mock
    private EvaluationRevisionRepository preparations;
    /** Pedidos. */
    @Mock
    private RecalculationRepository recalculations;
    /** Candidato persistido. */
    @Mock
    private RecalculationScorer scorer;
    /** Asientos de HU54. */
    @Mock
    private GradeRectificationRepository rectifications;
    /** Publicacion transaccional. */
    @Mock
    private CorrectionEventWriter events;
    /** HU116: levanta las anulaciones de integridad vigentes. */
    @Mock
    private IntegrityAnnulmentLiftService annulmentLifts;

    /** Flujo bajo prueba. */
    private ManualTotalConflictService service;

    @BeforeEach
    void setUp() {
        final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        final GradeRevisionService revisions = new GradeRevisionService(rectifications, preparations, details, events,
                JsonMapper.builder().build(), clock);
        service = new ManualTotalConflictService(evaluations, contents, access, details, preparations, recalculations,
                scorer, new GradeConsolidator(), revisions, clock, annulmentLifts);
    }

    /** Contenido del profesor indicado, con la escala por defecto. */
    private static ContentEntity content(final String authorId) {
        final ContentEntity content = new ContentEntity();
        content.setId(CONTENT_ID);
        content.setAuthorId(authorId);
        return content;
    }

    /** Prepara una nota manual que ya fue enviada al Motor como revision dos, en un intento sin correccion manual. */
    private EvaluationEntity givenConflict(final EvaluationRevisionEntity conflict) {
        final EvaluationEntity evaluation = EvaluationEntity.builder().id(EVALUATION_ID).deliveryId(ATTEMPT_ID)
                .contentId(CONTENT_ID).status(EvaluationStatus.FINAL).grade(new BigDecimal("80.00")).gradeRevision(2)
                .criterionFingerprint("viejo").build();
        final EvaluationItemEntity item = new EvaluationItemEntity(EVALUATION_ID, 1L,
                new BigDecimal("100.00"), new BigDecimal("70.00"));
        when(evaluations.findRefByDeliveryIdAndOrganizationId(ATTEMPT_ID, ORGANIZATION_ID))
                .thenReturn(Optional.of(new EvaluationRepository.DeliveryRef(EVALUATION_ID, CONTENT_ID)));
        when(contents.findByIdAndOrganizationIdAndDeletedAtIsNull(CONTENT_ID, ORGANIZATION_ID))
                .thenReturn(Optional.of(content(TEACHER)));
        when(evaluations.lockById(EVALUATION_ID)).thenReturn(Optional.of(evaluation));
        when(preparations.findUnfinished(EVALUATION_ID)).thenReturn(List.of(conflict));
        when(details.findByEvaluationId(EVALUATION_ID)).thenReturn(List.of(item));
        when(scorer.snapshot(List.of(item))).thenReturn("base");
        when(scorer.read("candidato")).thenReturn(List.of(new RecalculationScorer.Score(1L,
                new BigDecimal("100.00"), new BigDecimal("90.00"))));
        final RecalculationEntity job = new RecalculationEntity();
        job.setId(JOB_ID);
        job.setCriterionFingerprint("nuevo");
        job.setOperationId(UUID.randomUUID());
        when(recalculations.findById(JOB_ID)).thenReturn(Optional.of(job));
        return evaluation;
    }

    /** Construye una preparacion incompatible por ajuste total. */
    private static EvaluationRevisionEntity conflict() {
        final EvaluationRevisionEntity conflict = new EvaluationRevisionEntity();
        conflict.setId(UUID.randomUUID());
        conflict.setEvaluationId(EVALUATION_ID);
        conflict.setRecalculationId(JOB_ID);
        conflict.setStatus(RevisionStatus.INCOMPATIBLE);
        conflict.setIncompatibleItems(RevisionStatus.TOTAL_ADJUSTMENT_CONFLICT);
        conflict.setBaseGradeRevision(2);
        conflict.setBaseSnapshot("base");
        conflict.setItemsSnapshot("candidato");
        return conflict;
    }

    @Test
    @DisplayName("O-6 / HU53: intento sin correccion manual, conservar aplica el criterio y deja nota y revision sin evento")
    void keepManualGradeDoesNotPublish() {
        final EvaluationRevisionEntity conflict = conflict();
        final EvaluationEntity evaluation = givenConflict(conflict);

        final var result = service.resolve(ORGANIZATION_ID, TEACHER, ATTEMPT_ID, Choice.KEEP_MANUAL);

        assertThat(result.changed()).isFalse();
        assertThat(result.auditId()).isNull();
        assertThat(evaluation.getGrade()).isEqualByComparingTo("80.00");
        assertThat(evaluation.getGradeRevision()).isEqualTo(2);
        assertThat(evaluation.getCriterionFingerprint()).isEqualTo("nuevo");
        assertThat(conflict.getStatus()).isEqualTo(RevisionStatus.CONFIRMED);
        verify(rectifications, never()).save(any());
        verify(events, never()).writeGradeRectified(any(), any());
    }

    @Test
    @DisplayName("O-6 / HU53: intento sin correccion manual, volver a la calculada encadena previous_grade con la ultima nota enviada")
    void calculatedGradeRectifiesFromManualGrade() {
        final EvaluationRevisionEntity conflict = conflict();
        final EvaluationEntity evaluation = givenConflict(conflict);
        when(rectifications.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        final var result = service.resolve(ORGANIZATION_ID, TEACHER, ATTEMPT_ID, Choice.USE_CALCULATED);

        final ArgumentCaptor<GradeRectificationEntity> saved = ArgumentCaptor.forClass(GradeRectificationEntity.class);
        verify(rectifications).save(saved.capture());
        assertThat(saved.getValue().getPreviousGrade()).isEqualByComparingTo("80.00");
        assertThat(saved.getValue().getNewGrade()).isEqualByComparingTo("90.00");
        assertThat(saved.getValue().getGradeRevision()).isEqualTo(3);
        assertThat(saved.getValue().getOrigin()).isEqualTo(RectificationOrigin.RECALCULATION);
        assertThat(evaluation.getGrade()).isEqualByComparingTo("90.00");
        assertThat(result.gradeRevision()).isEqualTo(3);
        assertThat(result.changed()).isTrue();
        verify(events).writeGradeRectified(evaluation, saved.getValue());
        verify(annulmentLifts).liftByRectification(evaluation, saved.getValue().getId(), TEACHER);
    }

    @Test
    @DisplayName("O-6 / HU53: elegir la calculada cuando es igual a la manual no publica nada y deja de ser un total manual")
    void calculatedGradeEqualToTheManualOneDropsTheManualAuthorityWithoutAnEvent() {
        final EvaluationRevisionEntity conflict = conflict();
        final EvaluationEntity evaluation = givenConflict(conflict);
        evaluation.setGrade(new BigDecimal("90.00"));

        final var result = service.resolve(ORGANIZATION_ID, TEACHER, ATTEMPT_ID, Choice.USE_CALCULATED);

        assertThat(result.changed()).isFalse();
        assertThat(result.auditId()).isNull();
        assertThat(result.gradeRevision()).isEqualTo(2);
        // La eleccion queda en el conflicto, apuntando a la revision vigente: de ahi se lee que la nota ya no es manual.
        assertThat(conflict.getGradeRevision()).isEqualTo(2);
        assertThat(conflict.getStatus()).isEqualTo(RevisionStatus.CONFIRMED);
        verify(rectifications, never()).save(any());
        verify(events, never()).writeGradeRectified(any(), any());
    }

    @Test
    @DisplayName("O-6 / HU53: quien no corrige el curso del contenido recibe 403 y no se bloquea nada")
    void foreignTeacherIsDenied() {
        final EvaluationEntity evaluation = EvaluationEntity.builder().id(EVALUATION_ID).deliveryId(ATTEMPT_ID)
                .contentId(CONTENT_ID).status(EvaluationStatus.FINAL).grade(new BigDecimal("80.00")).gradeRevision(2).build();
        when(evaluations.findRefByDeliveryIdAndOrganizationId(ATTEMPT_ID, ORGANIZATION_ID))
                .thenReturn(Optional.of(new EvaluationRepository.DeliveryRef(EVALUATION_ID, CONTENT_ID)));
        when(contents.findByIdAndOrganizationIdAndDeletedAtIsNull(CONTENT_ID, ORGANIZATION_ID))
                .thenReturn(Optional.of(content("prof-2")));
        doThrow(new OwnershipDeniedException("el docente no corrige el curso")).when(access)
                .requireCorrector(any(), eq(TEACHER));

        assertThatThrownBy(() -> service.resolve(ORGANIZATION_ID, TEACHER, ATTEMPT_ID, Choice.USE_CALCULATED))
                .isInstanceOf(OwnershipDeniedException.class);
        verify(evaluations, never()).lockById(any());
        verify(events, never()).writeGradeRectified(any(), any());
    }

    @Test
    @DisplayName("O-6 / HU53: un intento inexistente responde 404 sin tocar la evaluacion")
    void unknownAttemptIsNotFound() {
        when(evaluations.findRefByDeliveryIdAndOrganizationId(ATTEMPT_ID, ORGANIZATION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.resolve(ORGANIZATION_ID, TEACHER, ATTEMPT_ID, Choice.KEEP_MANUAL))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(evaluations, never()).lockById(any());
    }
}
