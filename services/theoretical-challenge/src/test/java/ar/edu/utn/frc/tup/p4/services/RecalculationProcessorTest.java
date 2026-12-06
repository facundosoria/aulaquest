package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationRevisionEntity;
import ar.edu.utn.frc.tup.p4.entities.RecalculationEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.models.RevisionStatus;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.RecalculationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.services.RecalculationScorer.Score;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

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
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU107-CA1 - Tests unitarios de {@link RecalculationProcessor} (HU53, CI-70, CI-71).
 *
 * <p>La consolidacion es la real ({@link GradeConsolidator}): cada rama afirma el estado que queda en la
 * preparacion, en el detalle y en la evaluacion, y lo que no se tiene que tocar.</p>
 */
@ExtendWith(MockitoExtension.class)
class RecalculationProcessorTest {

    /** Instante fijo del reloj. */
    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");

    /** La evaluacion de prueba. */
    private static final UUID EVALUATION_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e1");

    /** El pedido de recalculo de prueba. */
    private static final Long JOB_ID = 5L;

    /** Lo que vale cada pregunta de prueba. */
    private static final BigDecimal FIFTY = new BigDecimal("50.00");

    /** Evaluaciones. */
    @Mock
    private EvaluationRepository evaluations;

    /** Detalle por pregunta. */
    @Mock
    private EvaluationItemRepository details;

    /** Cola de preparaciones. */
    @Mock
    private EvaluationRevisionRepository preparations;

    /** Pedidos de recalculo. */
    @Mock
    private RecalculationRepository recalculations;

    /** Correctores del candidato. */
    @Mock
    private RecalculationScorer scorer;

    /** Confirmacion de la nota. */
    @Mock
    private GradeRevisionService revisions;

    /** Para refrescar la candidata. */
    @Mock
    private EntityManager entityManager;

    @Mock
    private ContentRepository contents;

    @Mock
    private ChallengeLifecycleService lifecycle;

    /** Servicio bajo prueba, con la consolidacion real. */
    private RecalculationProcessor processor;

    @BeforeEach
    void setUp() {
        processor = new RecalculationProcessor(evaluations, details, preparations, recalculations, scorer,
                new GradeConsolidator(), revisions, entityManager, Clock.fixed(NOW, ZoneOffset.UTC), contents, lifecycle);
    }

    private static EvaluationRevisionEntity preparation(final String status) {
        final EvaluationRevisionEntity preparation = new EvaluationRevisionEntity();
        preparation.setId(UUID.randomUUID());
        preparation.setRecalculationId(JOB_ID);
        preparation.setEvaluationId(EVALUATION_ID);
        preparation.setStatus(status);
        preparation.setCreatedAt(Instant.parse("2026-10-20T10:00:00Z"));
        return preparation;
    }

    private static EvaluationEntity evaluation() {
        return EvaluationEntity.builder()
                .id(EVALUATION_ID)
                .deliveryId(UUID.randomUUID())
                .status(EvaluationStatus.FINAL)
                .grade(new BigDecimal("70.00"))
                .criterionFingerprint("viejo")
                .build();
    }

    private static RecalculationEntity job() {
        final RecalculationEntity job = new RecalculationEntity();
        job.setId(JOB_ID);
        job.setCriterionFingerprint("nuevo");
        job.setReason("clave corregida");
        job.setActorId("prof-1");
        job.setOperationId(UUID.fromString("00000000-0000-0000-0000-00000000000f"));
        return job;
    }

    private static EvaluationItemEntity detail(final long itemId, final String obtained) {
        return new EvaluationItemEntity(EVALUATION_ID, itemId, FIFTY, obtained == null ? null : new BigDecimal(obtained));
    }

    private static Score score(final long itemId, final String obtained) {
        return new Score(itemId, FIFTY, obtained == null ? null : new BigDecimal(obtained));
    }

    /** La preparacion existe, la evaluacion se bloquea y no hay otra anterior esperando. */
    private void givenProcessable(final EvaluationRevisionEntity preparation, final EvaluationEntity evaluation) {
        when(preparations.findById(preparation.getId())).thenReturn(Optional.of(preparation));
        when(evaluations.lockById(EVALUATION_ID)).thenReturn(Optional.ofNullable(evaluation));
        when(preparations.hasEarlier(EVALUATION_ID, JOB_ID)).thenReturn(false);
    }

    /** Deja la evaluacion con el detalle pedido, el pedido de recalculo y la base de la preparacion. */
    private void givenReadyToWork(final EvaluationRevisionEntity preparation, final EvaluationEntity evaluation,
                                  final List<EvaluationItemEntity> items) {
        givenProcessable(preparation, evaluation);
        when(preparations.hasNewerConfirmed(EVALUATION_ID, JOB_ID)).thenReturn(false);
        when(details.findByEvaluationId(EVALUATION_ID)).thenReturn(items);
        when(recalculations.findById(JOB_ID)).thenReturn(Optional.of(job()));
    }

    @Test
    @DisplayName("HU107-CA1 · HU53: si la preparacion ya no existe, process no hace nada")
    void process_withoutThePreparation_doesNothing() {
        final UUID missing = UUID.randomUUID();
        when(preparations.findById(missing)).thenReturn(Optional.empty());

        processor.process(missing);

        verify(evaluations, never()).lockById(any());
        verify(recalculations, never()).findById(any());
    }

    @ParameterizedTest(name = "[{index}] estado={0}")
    @ValueSource(strings = {RevisionStatus.CONFIRMED, RevisionStatus.DISCARDED, RevisionStatus.INCOMPATIBLE})
    @DisplayName("HU107-CA1 · HU53: una preparacion que ya termino no se vuelve a procesar")
    void process_aFinishedPreparation_isLeftAlone(final String status) {
        final EvaluationRevisionEntity finished = preparation(status);
        when(preparations.findById(finished.getId())).thenReturn(Optional.of(finished));
        when(evaluations.lockById(EVALUATION_ID)).thenReturn(Optional.of(evaluation()));

        processor.process(finished.getId());

        assertThat(finished.getStatus()).isEqualTo(status);
        assertThat(finished.getCompletedAt()).isNull();
        verify(preparations, never()).hasEarlier(any(), any());
        verify(scorer, never()).prepare(any(), any(), any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53: una preparacion dada de baja no se procesa aunque siga PENDING")
    void process_aDeletedPendingPreparation_isLeftAlone() {
        final EvaluationRevisionEntity deleted = preparation(RevisionStatus.PENDING);
        deleted.markDeleted(NOW);
        when(preparations.findById(deleted.getId())).thenReturn(Optional.of(deleted));
        when(evaluations.lockById(EVALUATION_ID)).thenReturn(Optional.of(evaluation()));

        processor.process(deleted.getId());

        assertThat(deleted.getStatus()).isEqualTo(RevisionStatus.PENDING);
        verify(preparations, never()).hasEarlier(any(), any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / CI-71: si hay una preparacion anterior sin terminar, esta espera su turno")
    void process_whenAnEarlierPreparationIsWaiting_waitsItsTurn() {
        final EvaluationRevisionEntity waiting = preparation(RevisionStatus.PENDING);
        when(preparations.findById(waiting.getId())).thenReturn(Optional.of(waiting));
        when(evaluations.lockById(EVALUATION_ID)).thenReturn(Optional.of(evaluation()));
        when(preparations.hasEarlier(EVALUATION_ID, JOB_ID)).thenReturn(true);

        processor.process(waiting.getId());

        assertThat(waiting.getStatus()).isEqualTo(RevisionStatus.PENDING);
        verify(scorer, never()).prepare(any(), any(), any());
        verify(recalculations, never()).findById(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53: si la evaluacion ya no existe, la preparacion se descarta")
    void process_whenTheEvaluationIsGone_discardsThePreparation() {
        final EvaluationRevisionEntity pending = preparation(RevisionStatus.PENDING);
        givenProcessable(pending, null);

        processor.process(pending.getId());

        assertThat(pending.getStatus()).isEqualTo(RevisionStatus.DISCARDED);
        assertThat(pending.getCompletedAt()).isEqualTo(NOW);
        verify(recalculations, never()).findById(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / HU82: si el motor ya vencio la entrega, la preparacion se descarta")
    void process_whenTheEngineExpiredTheDelivery_discardsThePreparation() {
        final EvaluationRevisionEntity pending = preparation(RevisionStatus.PENDING);
        final EvaluationEntity expired = evaluation();
        expired.setEngineExpiredAt(Instant.parse("2026-10-19T00:00:00Z"));
        givenProcessable(pending, expired);

        processor.process(pending.getId());

        assertThat(pending.getStatus()).isEqualTo(RevisionStatus.DISCARDED);
        assertThat(pending.getCompletedAt()).isEqualTo(NOW);
        verify(preparations, never()).hasNewerConfirmed(any(), any());
        verify(scorer, never()).prepare(any(), any(), any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / CI-71: si hay un recalculo posterior ya confirmado, la preparacion se descarta")
    void process_whenANewerRecalculationIsConfirmed_discardsThePreparation() {
        final EvaluationRevisionEntity pending = preparation(RevisionStatus.PENDING);
        givenProcessable(pending, evaluation());
        when(preparations.hasNewerConfirmed(EVALUATION_ID, JOB_ID)).thenReturn(true);

        processor.process(pending.getId());

        assertThat(pending.getStatus()).isEqualTo(RevisionStatus.DISCARDED);
        assertThat(pending.getCompletedAt()).isEqualTo(NOW);
        verify(recalculations, never()).findById(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53: con la misma clave que ya tiene la entrega, se confirma sin recalcular")
    void process_whenTheEvaluationAlreadyHasTheCriterion_confirmsWithoutScoring() {
        final EvaluationRevisionEntity pending = preparation(RevisionStatus.PENDING);
        final EvaluationEntity upToDate = evaluation();
        upToDate.setCriterionFingerprint("nuevo");
        givenReadyToWork(pending, upToDate, List.of(detail(1L, "50.00")));

        processor.process(pending.getId());

        assertThat(pending.getStatus()).isEqualTo(RevisionStatus.CONFIRMED);
        assertThat(pending.getCompletedAt()).isEqualTo(NOW);
        verify(scorer, never()).prepare(any(), any(), any());
        verify(preparations).discardEarlierConflicts(EVALUATION_ID, JOB_ID, NOW);
    }

    @Test
    @DisplayName("HU107-CA1 · HU53: preparar guarda el candidato compatible (sin el detalle dado de baja) y queda PREPARING")
    void process_aPendingPreparation_storesTheCompatibleCandidate() {
        final EvaluationRevisionEntity pending = preparation(RevisionStatus.PENDING);
        final EvaluationEntity evaluation = evaluation();
        final EvaluationItemEntity active = detail(1L, "30.00");
        final EvaluationItemEntity removed = detail(2L, "10.00");
        removed.markDeleted(NOW);
        givenReadyToWork(pending, evaluation, List.of(active, removed));
        final List<Score> candidate = List.of(score(1L, "45.00"));
        when(scorer.prepare(any(RecalculationEntity.class), any(EvaluationEntity.class), any())).thenReturn(candidate);
        when(scorer.snapshot(List.of(active))).thenReturn("base");
        when(scorer.write(candidate)).thenReturn("candidato");

        processor.process(pending.getId());

        assertThat(pending.getStatus()).isEqualTo(RevisionStatus.PREPARING);
        assertThat(pending.getBaseGradeRevision()).isEqualTo(evaluation.getGradeRevision());
        assertThat(pending.getBaseSnapshot()).isEqualTo("base");
        assertThat(pending.getItemsSnapshot()).isEqualTo("candidato");
        assertThat(pending.getCriterionFingerprint()).isEqualTo("nuevo");
        assertThat(pending.getIncompatibleItems()).isEqualTo("[]");
        verify(scorer).prepare(any(RecalculationEntity.class), any(EvaluationEntity.class), eq(List.of(active)));
        // Preparar no toca la nota ni el detalle vigente.
        verify(revisions, never()).confirm(any(), any());
        assertThat(active.getPointsObtained()).isEqualByComparingTo("30.00");
    }

    @Test
    @DisplayName("O-6 / HU53: la primera fase guarda el candidato y marca el ajuste total manual en conflicto")
    void manualTotalGradeIsMarkedInConflictWhilePreparing() {
        final EvaluationRevisionEntity pending = preparation(RevisionStatus.PENDING);
        final EvaluationEntity evaluation = evaluation();
        evaluation.setGradeRevision(2);
        final List<EvaluationItemEntity> items = List.of(detail(1L, "35.00"), detail(2L, "35.00"));
        givenReadyToWork(pending, evaluation, items);
        final List<Score> candidate = List.of(score(1L, "45.00"), score(2L, "45.00"));
        when(scorer.prepare(any(RecalculationEntity.class), any(EvaluationEntity.class), any())).thenReturn(candidate);
        when(scorer.snapshot(items)).thenReturn("base");
        when(scorer.write(candidate)).thenReturn("candidato");
        when(revisions.hasManualTotalGrade(evaluation)).thenReturn(true);

        processor.process(pending.getId());

        assertThat(pending.getStatus()).isEqualTo(RevisionStatus.INCOMPATIBLE);
        assertThat(pending.getIncompatibleItems()).isEqualTo(RevisionStatus.TOTAL_ADJUSTMENT_CONFLICT);
        assertThat(pending.getItemsSnapshot()).isEqualTo("candidato");
        assertThat(evaluation.getGrade()).isEqualByComparingTo("70.00");
        verify(revisions, never()).confirm(any(), any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / CI-70: un puntaje manual que supera lo que vale la pregunta deja la preparacion INCOMPATIBLE")
    void process_aManualScoreAboveTheNewMaximum_marksThePreparationIncompatible() {
        final EvaluationRevisionEntity pending = preparation(RevisionStatus.PENDING);
        givenReadyToWork(pending, evaluation(), List.of(detail(1L, "30.00"), detail(2L, "60.00")));
        final List<Score> candidate = List.of(score(1L, "30.00"), new Score(2L, new BigDecimal("40.00"), new BigDecimal("60.00")));
        when(scorer.prepare(any(RecalculationEntity.class), any(EvaluationEntity.class), any())).thenReturn(candidate);
        when(scorer.snapshot(any())).thenReturn("base");
        when(scorer.write(candidate)).thenReturn("candidato");

        processor.process(pending.getId());

        assertThat(pending.getStatus()).isEqualTo(RevisionStatus.INCOMPATIBLE);
        assertThat(pending.getIncompatibleItems()).isEqualTo("[2]");
        verify(revisions, never()).confirm(any(), any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / CI-71: si el detalle cambio desde que se preparo, se descarta y se encola una nueva")
    void process_whenTheBaseChanged_discardsAndQueuesAReplacement() {
        final EvaluationRevisionEntity preparing = preparation(RevisionStatus.PREPARING);
        preparing.setBaseGradeRevision(1);
        preparing.setBaseSnapshot("viejo");
        final List<EvaluationItemEntity> items = List.of(detail(1L, "30.00"));
        givenReadyToWork(preparing, evaluation(), items);
        when(scorer.snapshot(items)).thenReturn("cambio");
        when(preparations.save(any(EvaluationRevisionEntity.class))).thenAnswer(call -> call.getArgument(0));

        processor.process(preparing.getId());

        assertThat(preparing.getStatus()).isEqualTo(RevisionStatus.DISCARDED);
        assertThat(preparing.getCompletedAt()).isEqualTo(NOW);
        final ArgumentCaptor<EvaluationRevisionEntity> saved = ArgumentCaptor.forClass(EvaluationRevisionEntity.class);
        verify(preparations).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(RevisionStatus.PENDING);
        assertThat(saved.getValue().getRecalculationId()).isEqualTo(JOB_ID);
        assertThat(saved.getValue().getEvaluationId()).isEqualTo(EVALUATION_ID);
        assertThat(saved.getValue().getCreatedAt()).isEqualTo(NOW);
        verify(preparations).flush();
        verify(revisions, never()).confirm(any(), any());
    }

    /** Una preparacion PREPARING que sigue siendo valida contra el detalle vigente. */
    private EvaluationRevisionEntity preparingOnTheSameBase(final List<EvaluationItemEntity> items,
                                                            final List<Score> candidate) {
        final EvaluationRevisionEntity preparing = preparation(RevisionStatus.PREPARING);
        preparing.setBaseGradeRevision(1);
        preparing.setBaseSnapshot("base");
        preparing.setItemsSnapshot("candidato");
        when(scorer.snapshot(items)).thenReturn("base");
        when(scorer.read("candidato")).thenReturn(candidate);
        return preparing;
    }

    @ParameterizedTest(name = "[{index}] resultado={0}")
    @EnumSource(GradeRevisionService.Outcome.class)
    @DisplayName("HU107-CA1 · HU53: confirmar aplica el candidato al detalle y a la nota; solo una rectificacion sube la revision")
    void process_aPreparedCandidate_isAppliedAndConfirmed(final GradeRevisionService.Outcome outcome) {
        final List<EvaluationItemEntity> items = List.of(detail(1L, "30.00"), detail(2L, "40.00"));
        final EvaluationRevisionEntity preparing = preparingOnTheSameBase(items,
                List.of(score(1L, "45.00"), score(2L, "50.00")));
        final EvaluationEntity evaluation = evaluation();
        givenReadyToWork(preparing, evaluation, items);
        final UUID audit = UUID.randomUUID();
        when(revisions.confirm(any(EvaluationEntity.class), any(GradeRevisionService.GradeChange.class)))
                .thenReturn(new GradeRevisionService.GradeConfirmation(outcome, 2, audit));

        processor.process(preparing.getId());

        assertThat(items.get(0).getPointsObtained()).isEqualByComparingTo("45.00");
        assertThat(items.get(1).getPointsObtained()).isEqualByComparingTo("50.00");
        final ArgumentCaptor<GradeRevisionService.GradeChange> change =
                ArgumentCaptor.forClass(GradeRevisionService.GradeChange.class);
        verify(revisions).confirm(same(evaluation), change.capture());
        assertThat(change.getValue().newGrade()).isEqualByComparingTo("95.00");
        assertThat(change.getValue().origin()).isEqualTo(RectificationOrigin.RECALCULATION);
        assertThat(change.getValue().reason()).isEqualTo("clave corregida");
        assertThat(change.getValue().actorId()).isEqualTo("prof-1");
        assertThat(change.getValue().recalculationId()).isEqualTo(job().getOperationId());
        assertThat(evaluation.getCriterionFingerprint()).isEqualTo("nuevo");
        assertThat(preparing.getStatus()).isEqualTo(RevisionStatus.CONFIRMED);
        assertThat(preparing.getGradeRevision())
                .isEqualTo(outcome == GradeRevisionService.Outcome.RECTIFIED ? Integer.valueOf(2) : null);
        verify(preparations).discardEarlierConflicts(EVALUATION_ID, JOB_ID, NOW);
    }

    @ParameterizedTest(name = "nota nueva={0}")
    @ValueSource(strings = {"40.00", "70.00", "90.00"})
    @DisplayName("D23 / HU53: la clave puede bajar, conservar o subir la nota, incluso cruzar el aprobado")
    void recalculationAcceptsBothDirectionsAndAnUnchangedGrade(final String newGrade) {
        final List<EvaluationItemEntity> items = List.of(detail(1L, "35.00"), detail(2L, "35.00"));
        final BigDecimal half = new BigDecimal(newGrade).divide(new BigDecimal("2"));
        final EvaluationRevisionEntity preparing = preparingOnTheSameBase(items,
                List.of(new Score(1L, FIFTY, half), new Score(2L, FIFTY, half)));
        final EvaluationEntity evaluation = evaluation();
        givenReadyToWork(preparing, evaluation, items);
        final GradeRevisionService.Outcome outcome = "70.00".equals(newGrade)
                ? GradeRevisionService.Outcome.UNCHANGED : GradeRevisionService.Outcome.RECTIFIED;
        when(revisions.confirm(any(EvaluationEntity.class), any(GradeRevisionService.GradeChange.class)))
                .thenReturn(new GradeRevisionService.GradeConfirmation(outcome,
                        outcome == GradeRevisionService.Outcome.UNCHANGED ? 1 : 2, UUID.randomUUID()));

        processor.process(preparing.getId());

        final ArgumentCaptor<GradeRevisionService.GradeChange> change =
                ArgumentCaptor.forClass(GradeRevisionService.GradeChange.class);
        verify(revisions).confirm(same(evaluation), change.capture());
        assertThat(change.getValue().newGrade()).isEqualByComparingTo(newGrade);
        assertThat(preparing.getStatus()).isEqualTo(RevisionStatus.CONFIRMED);
    }

    @Test
    @DisplayName("O-6 / HU53: una nota total manual conserva nota, revision y detalle hasta la decision docente")
    void manualTotalGradeLeavesRecalculationInConflict() {
        final List<EvaluationItemEntity> items = List.of(detail(1L, "35.00"), detail(2L, "35.00"));
        final EvaluationRevisionEntity preparing = preparingOnTheSameBase(items,
                List.of(score(1L, "45.00"), score(2L, "45.00")));
        final EvaluationEntity evaluation = evaluation();
        evaluation.setGradeRevision(2);
        preparing.setBaseGradeRevision(2);
        givenReadyToWork(preparing, evaluation, items);
        when(revisions.hasManualTotalGrade(evaluation)).thenReturn(true);

        processor.process(preparing.getId());

        assertThat(preparing.getStatus()).isEqualTo(RevisionStatus.INCOMPATIBLE);
        assertThat(preparing.getIncompatibleItems()).isEqualTo(RevisionStatus.TOTAL_ADJUSTMENT_CONFLICT);
        assertThat(evaluation.getGrade()).isEqualByComparingTo("70.00");
        assertThat(evaluation.getGradeRevision()).isEqualTo(2);
        assertThat(items.get(0).getPointsObtained()).isEqualByComparingTo("35.00");
        assertThat(evaluation.getCriterionFingerprint()).isEqualTo("viejo");
        verify(revisions, never()).confirm(any(), any());
    }

    @Test
    @DisplayName("D23 / HU53: un puntaje manual mayor que el maximo nuevo queda INCOMPATIBLE sin rectificar")
    void aManualScoreAboveTheNewMaximumStaysIncompatible() {
        final List<EvaluationItemEntity> items = List.of(detail(1L, "40.00"));
        final EvaluationRevisionEntity preparing = preparingOnTheSameBase(items,
                List.of(new Score(1L, new BigDecimal("30.00"), new BigDecimal("40.00"), true)));
        final EvaluationEntity evaluation = evaluation();
        givenReadyToWork(preparing, evaluation, items);

        processor.process(preparing.getId());

        assertThat(preparing.getStatus()).isEqualTo(RevisionStatus.INCOMPATIBLE);
        assertThat(evaluation.getGrade()).isEqualByComparingTo("70.00");
        verify(revisions, never()).confirm(any(), any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / HU33: con una pregunta todavia sin puntaje se guarda el detalle pero no se confirma una nota")
    void process_anIncompleteCandidate_updatesTheDetailWithoutConfirmingAGrade() {
        final List<EvaluationItemEntity> items = List.of(detail(1L, "30.00"), detail(2L, null));
        final EvaluationRevisionEntity preparing = preparingOnTheSameBase(items,
                List.of(score(1L, "45.00"), score(2L, null)));
        final EvaluationEntity evaluation = evaluation();
        givenReadyToWork(preparing, evaluation, items);

        processor.process(preparing.getId());

        assertThat(items.get(0).getPointsObtained()).isEqualByComparingTo("45.00");
        assertThat(items.get(1).getPointsObtained()).isNull();
        assertThat(evaluation.getCriterionFingerprint()).isEqualTo("nuevo");
        assertThat(preparing.getStatus()).isEqualTo(RevisionStatus.CONFIRMED);
        assertThat(preparing.getGradeRevision()).isNull();
        verify(revisions, never()).confirm(any(), any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / CI-70: si al confirmar el candidato ya es incompatible, no se toca el detalle ni la nota")
    void process_aCandidateThatBecameIncompatible_changesNothing() {
        final List<EvaluationItemEntity> items = List.of(detail(1L, "30.00"));
        final EvaluationRevisionEntity preparing = preparingOnTheSameBase(items,
                List.of(new Score(1L, new BigDecimal("20.00"), new BigDecimal("30.00"))));
        final EvaluationEntity evaluation = evaluation();
        givenReadyToWork(preparing, evaluation, items);

        processor.process(preparing.getId());

        assertThat(preparing.getStatus()).isEqualTo(RevisionStatus.INCOMPATIBLE);
        assertThat(items.get(0).getPointsAssigned()).isEqualByComparingTo(FIFTY);
        assertThat(items.get(0).getPointsObtained()).isEqualByComparingTo("30.00");
        assertThat(evaluation.getCriterionFingerprint()).isEqualTo("viejo");
        verify(revisions, never()).confirm(any(), any());
        verify(preparations, never()).discardEarlierConflicts(any(), any(), any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / B6: synchronize no hace nada con una entrega que ya no es elegible")
    void synchronize_anIneligibleEvaluation_doesNothing() {
        final EvaluationEntity expired = evaluation();
        expired.setEngineRejectedAt(NOW);

        processor.synchronize(expired);

        verify(preparations, never()).findUnfinished(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / B6: synchronize descarta la preparacion que un recalculo posterior ya reemplazo")
    void synchronize_discardsAPreparationReplacedByANewerConfirmedOne() {
        final EvaluationEntity evaluation = evaluation();
        final EvaluationRevisionEntity stale = preparation(RevisionStatus.PREPARING);
        when(preparations.findUnfinished(EVALUATION_ID)).thenReturn(List.of(stale));
        when(preparations.hasNewerConfirmed(EVALUATION_ID, JOB_ID)).thenReturn(true);

        processor.synchronize(evaluation);

        assertThat(stale.getStatus()).isEqualTo(RevisionStatus.DISCARDED);
        assertThat(stale.getCompletedAt()).isEqualTo(NOW);
        verify(recalculations, never()).findById(any());
        verify(scorer, never()).prepare(any(), any(), any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / B6: synchronize prepara y confirma en el mismo paso una preparacion PENDING")
    void synchronize_preparesAndAppliesAPendingPreparation() {
        final EvaluationEntity evaluation = evaluation();
        final EvaluationRevisionEntity pending = preparation(RevisionStatus.PENDING);
        final List<EvaluationItemEntity> items = List.of(detail(1L, "30.00"));
        when(preparations.findUnfinished(EVALUATION_ID)).thenReturn(List.of(pending));
        when(preparations.hasNewerConfirmed(EVALUATION_ID, JOB_ID)).thenReturn(false);
        when(details.findByEvaluationId(EVALUATION_ID)).thenReturn(items);
        when(recalculations.findById(JOB_ID)).thenReturn(Optional.of(job()));
        final List<Score> candidate = List.of(score(1L, "45.00"));
        when(scorer.prepare(any(RecalculationEntity.class), any(EvaluationEntity.class), any())).thenReturn(candidate);
        when(scorer.snapshot(items)).thenReturn("base");
        when(scorer.write(candidate)).thenReturn("candidato");
        when(scorer.read("candidato")).thenReturn(candidate);
        when(revisions.confirm(any(EvaluationEntity.class), any(GradeRevisionService.GradeChange.class)))
                .thenReturn(new GradeRevisionService.GradeConfirmation(GradeRevisionService.Outcome.RECTIFIED, 2,
                        UUID.randomUUID()));

        processor.synchronize(evaluation);

        assertThat(pending.getStatus()).isEqualTo(RevisionStatus.CONFIRMED);
        assertThat(pending.getGradeRevision()).isEqualTo(2);
        assertThat(items.get(0).getPointsObtained()).isEqualByComparingTo("45.00");
        assertThat(evaluation.getCriterionFingerprint()).isEqualTo("nuevo");
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / B6: synchronize confirma sin repreparar una preparacion PREPARING con la base vigente")
    void synchronize_appliesAPreparedCandidateOnTheSameBase() {
        final EvaluationEntity evaluation = evaluation();
        final List<EvaluationItemEntity> items = List.of(detail(1L, "30.00"));
        final EvaluationRevisionEntity preparing = preparingOnTheSameBase(items, List.of(score(1L, "50.00")));
        when(preparations.findUnfinished(EVALUATION_ID)).thenReturn(List.of(preparing));
        when(preparations.hasNewerConfirmed(EVALUATION_ID, JOB_ID)).thenReturn(false);
        when(details.findByEvaluationId(EVALUATION_ID)).thenReturn(items);
        when(recalculations.findById(JOB_ID)).thenReturn(Optional.of(job()));
        when(revisions.confirm(any(EvaluationEntity.class), any(GradeRevisionService.GradeChange.class)))
                .thenReturn(new GradeRevisionService.GradeConfirmation(GradeRevisionService.Outcome.UNCHANGED, 1, null));

        processor.synchronize(evaluation);

        assertThat(preparing.getStatus()).isEqualTo(RevisionStatus.CONFIRMED);
        verify(scorer, never()).prepare(any(), any(), any());
        assertThat(items.get(0).getPointsObtained()).isEqualByComparingTo("50.00");
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / B6: synchronize reemplaza una preparacion PREPARING cuya base cambio y la prepara de nuevo")
    void synchronize_replacesAPreparationWhoseBaseChanged() {
        final EvaluationEntity evaluation = evaluation();
        final List<EvaluationItemEntity> items = List.of(detail(1L, "30.00"));
        final EvaluationRevisionEntity stale = preparation(RevisionStatus.PREPARING);
        stale.setBaseGradeRevision(1);
        stale.setBaseSnapshot("viejo");
        when(preparations.findUnfinished(EVALUATION_ID)).thenReturn(List.of(stale));
        when(preparations.hasNewerConfirmed(EVALUATION_ID, JOB_ID)).thenReturn(false);
        when(details.findByEvaluationId(EVALUATION_ID)).thenReturn(items);
        when(recalculations.findById(JOB_ID)).thenReturn(Optional.of(job()));
        when(scorer.snapshot(items)).thenReturn("actual");
        when(preparations.save(any(EvaluationRevisionEntity.class))).thenAnswer(call -> call.getArgument(0));
        final List<Score> candidate = List.of(score(1L, "50.00"));
        when(scorer.prepare(any(RecalculationEntity.class), any(EvaluationEntity.class), any())).thenReturn(candidate);
        when(scorer.write(candidate)).thenReturn("candidato");
        when(scorer.read("candidato")).thenReturn(candidate);
        when(revisions.confirm(any(EvaluationEntity.class), any(GradeRevisionService.GradeChange.class)))
                .thenReturn(new GradeRevisionService.GradeConfirmation(GradeRevisionService.Outcome.RECTIFIED, 2,
                        UUID.randomUUID()));

        processor.synchronize(evaluation);

        assertThat(stale.getStatus()).isEqualTo(RevisionStatus.DISCARDED);
        final ArgumentCaptor<EvaluationRevisionEntity> replacement = ArgumentCaptor.forClass(EvaluationRevisionEntity.class);
        verify(preparations).save(replacement.capture());
        assertThat(replacement.getValue().getStatus()).isEqualTo(RevisionStatus.CONFIRMED);
        assertThat(items.get(0).getPointsObtained()).isEqualByComparingTo("50.00");
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / B6: sin trabajos sin terminar, la primera nota puede salir")
    void requireCompatible_withoutUnfinishedWork_allowsTheFirstGrade() {
        when(preparations.findUnfinished(EVALUATION_ID)).thenReturn(List.of());

        processor.requireCompatible(evaluation());

        verify(scorer, never()).read(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / B6: con una ponderacion pendiente, la primera nota se rechaza con las preguntas a revisar")
    void requireCompatible_withAPendingWeighting_rejectsListingTheQuestionsToReview() {
        final EvaluationRevisionEntity withoutSnapshot = preparation(RevisionStatus.PENDING);
        final EvaluationRevisionEntity first = preparation(RevisionStatus.INCOMPATIBLE);
        first.setItemsSnapshot("primero");
        final EvaluationRevisionEntity second = preparation(RevisionStatus.INCOMPATIBLE);
        second.setItemsSnapshot("segundo");
        when(preparations.findUnfinished(EVALUATION_ID)).thenReturn(List.of(withoutSnapshot, first, second));
        when(scorer.read("primero")).thenReturn(List.of(
                new Score(9L, new BigDecimal("40.00"), new BigDecimal("60.00")),
                new Score(3L, FIFTY, null),
                new Score(4L, FIFTY, FIFTY)));
        when(scorer.read("segundo")).thenReturn(List.of(
                new Score(3L, new BigDecimal("10.00"), new BigDecimal("20.00"))));

        assertThatThrownBy(() -> processor.requireCompatible(evaluation()))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_RECALCULATION_MANUAL_REVIEW_REQUIRED);
                    // Solo las preguntas cuyo puntaje supera el maximo, sin repetir y en orden.
                    assertThat(ex.params()).containsEntry("contentItemIds", List.of(3L, 9L));
                });
    }

    @Test
    @DisplayName("CUE-02 / HU53: el worker toma el lock del desafio antes que el de la evaluacion")
    void processLocksTheChallengeBeforeTheEvaluation() {
        final EvaluationRevisionEntity preparation = preparation(RevisionStatus.PENDING);
        final UUID contentId = UUID.fromString("00000000-0000-0000-0000-0000000000c4");
        final UUID challengeId = UUID.fromString("00000000-0000-0000-0000-0000000000d4");
        when(preparations.findById(preparation.getId())).thenReturn(Optional.of(preparation));
        when(evaluations.findActiveContentId(EVALUATION_ID)).thenReturn(Optional.of(contentId));
        when(contents.findChallengeIdById(contentId)).thenReturn(Optional.of(challengeId));
        when(evaluations.lockById(EVALUATION_ID)).thenReturn(Optional.empty());

        processor.process(preparation.getId());

        final InOrder order = inOrder(lifecycle, evaluations);
        order.verify(lifecycle).requireActiveForOpening(challengeId);
        order.verify(evaluations).lockById(EVALUATION_ID);
    }

    @Test
    @DisplayName("CUE-02 / HU53: con el desafio archivado el worker no bloquea la evaluacion ni toca la preparacion")
    void processStopsOnAnArchivedChallenge() {
        final EvaluationRevisionEntity preparation = preparation(RevisionStatus.PENDING);
        final UUID contentId = UUID.fromString("00000000-0000-0000-0000-0000000000c4");
        final UUID challengeId = UUID.fromString("00000000-0000-0000-0000-0000000000d4");
        when(preparations.findById(preparation.getId())).thenReturn(Optional.of(preparation));
        when(evaluations.findActiveContentId(EVALUATION_ID)).thenReturn(Optional.of(contentId));
        when(contents.findChallengeIdById(contentId)).thenReturn(Optional.of(challengeId));
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT, "el desafio esta dado de baja"))
                .when(lifecycle).requireActiveForOpening(challengeId);

        assertThatThrownBy(() -> processor.process(preparation.getId())).isInstanceOf(ResponseStatusException.class);
        verify(evaluations, never()).lockById(any());
        assertThat(preparation.getStatus()).isEqualTo(RevisionStatus.PENDING);
    }

    @Test
    @DisplayName("CUE-02 / HU53: sincronizar sobre un desafio archivado falla antes de leer la cola de recalculos")
    void synchronizeRejectsAnArchivedChallenge() {
        final EvaluationEntity evaluation = evaluation();
        final UUID contentId = UUID.fromString("00000000-0000-0000-0000-0000000000c4");
        final UUID challengeId = UUID.fromString("00000000-0000-0000-0000-0000000000d4");
        evaluation.setContentId(contentId);
        when(contents.findChallengeIdById(contentId)).thenReturn(Optional.of(challengeId));
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT, "el desafio esta dado de baja"))
                .when(lifecycle).requireNotDeactivated(List.of(challengeId));

        assertThatThrownBy(() -> processor.synchronize(evaluation)).isInstanceOf(ResponseStatusException.class);
        verify(preparations, never()).findUnfinished(any());
    }
}
