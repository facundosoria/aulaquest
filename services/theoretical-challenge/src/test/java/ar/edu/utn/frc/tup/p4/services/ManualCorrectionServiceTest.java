package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.CorrectionSuggestionSettings;
import ar.edu.utn.frc.tup.p4.configs.ManualCorrectionDeadline;
import ar.edu.utn.frc.tup.p4.dtos.corrections.ReanalysisResponse;
import ar.edu.utn.frc.tup.p4.models.ReanalysisUnavailableReason;
import ar.edu.utn.frc.tup.p4.dtos.corrections.CorrectionHistoryResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.PendingByContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.PendingCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.SettledCorrectionResponse;
import ar.edu.utn.frc.tup.p4.entities.CorrectionHistoryEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionHistoryRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeRectificationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.PendingRow;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.Target;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU36-CA1/CA2, HU56 y HU34: la cola le da un id anonimo a lo que HU33 dejo PENDING, la lista sin
 * datos del alumno, al corregir valida al profesor, delega en recordScore/updateScore y audita en HU34.
 */
@ExtendWith(MockitoExtension.class)
class ManualCorrectionServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-03T12:00:00Z");
    private static final String TEACHER = "42";
    private static final int MAX_REANALYSES = 3;
    private static final String STUDENT = "0f2d7a52-6c1b-5f3e-9c11-5d3a7e9b2c07";
    private static final UUID CORRECTION = UUID.fromString("5b1f0c2e-8d4a-4f6b-9c3e-2a7d1e0b4c58");

    @Mock
    private ManualCorrectionRepository repository;

    @Mock
    private EvaluationItemRepository evaluationItems;

    @Mock
    private CorrectionHistoryRepository history;

    @Mock
    private ManualGradingService manualGrading;

    @Mock
    private ItemVersionRepository versions;

    @Mock
    private CorrectionSuggestionService suggestions;

    @Mock
    private GradeRectificationRepository rectifications;

    @Mock
    private ContentAccessGuard access;

    private ManualCorrectionService service() {
        return new ManualCorrectionService(repository, evaluationItems, history, manualGrading,
                JsonMapper.builder().build(), Clock.fixed(NOW, ZoneOffset.UTC), versions,
                new ManualCorrectionDeadline(Duration.ofHours(1), Duration.ofHours(12), 200), suggestions,
                rectifications, new SettledAnswersService(repository, history, JsonMapper.builder().build(), access), access,
                new CorrectionSuggestionSettings(50, Duration.ofHours(1), Duration.ofMinutes(1), MAX_REANALYSES));
    }

    @Test
    @DisplayName("CA1 / HU33 - al cerrar se encolan solo las preguntas que quedaron PENDING, cada una con su UUID")
    void enqueue_onlyPendingItems() {
        final EvaluationEntity evaluation = EvaluationEntity.builder().id(UUID.randomUUID())
                .status(EvaluationStatus.PENDING).closedAt(NOW).build();
        when(evaluationItems.findByEvaluationId(evaluation.getId())).thenReturn(List.of(
                item(evaluation, 1L, 10L, new BigDecimal("25.00")),
                item(evaluation, 2L, 20L, null),
                item(evaluation, 3L, 30L, null)));

        service().enqueue(evaluation);

        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<ManualCorrectionEntity>> saved = ArgumentCaptor.forClass(List.class);
        verify(repository).saveAll(saved.capture());
        assertThat(saved.getValue()).extracting(ManualCorrectionEntity::getEvaluationItemId).containsExactly(2L, 3L);
        assertThat(saved.getValue()).allSatisfy(entry -> assertThat(entry.getCreatedAt()).isEqualTo(NOW));
        assertThat(saved.getValue()).extracting(ManualCorrectionEntity::getId).doesNotHaveDuplicates()
                .doesNotContainNull();
    }

    @Test
    @DisplayName("HU33-CA4 / HU16-CA5 / HU36-CA1 - una entrega que no quedo PENDING no encola nada")
    void enqueue_notPendingQueuesNothing() {
        for (final String status : new String[] {EvaluationStatus.FINAL, EvaluationStatus.NO_ANSWERS}) {
            service().enqueue(EvaluationEntity.builder().id(UUID.randomUUID()).status(status).closedAt(NOW).build());
        }

        verifyNoInteractions(evaluationItems);
        verify(repository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("HU115 CA cola / D25 / HU71 - "
            + "la cola trae el contador de alertas, la respuesta y el alumno de la entrega")
    void pending_returnsStatementAnswerAndStudentD25() {
        final UUID id = UUID.randomUUID();
        final UUID contentId = UUID.randomUUID();
        final UUID challengeId = UUID.randomUUID();
        // La forma que guarda el front: {answer: texto} (theory-question-answer.component.ts).
        final String answers = "[{\"item_version_id\":2,\"response\":{\"answer\":\"Respuesta larga del alumno\"}},"
                + "{\"item_version_id\":9,\"response\":{\"answer\":\"otra\"}}]";
        when(repository.findPendingOf(TestOrganizations.PRIMARY, TEACHER, NOW)).thenReturn(List.of(new PendingRow(id, contentId, challengeId,
                new BigDecimal("25.00"), 2L, "Explique la herencia", "{\"instructions\":\"Maximo 10 lineas\"}",
                "{\"rubric\":\"Menciona polimorfismo\"}", answers, 10, null, 2L, STUDENT)));

        final List<PendingCorrectionResponse> pending = service().pending(TestOrganizations.PRIMARY, TEACHER);

        // HU123: el desafio viaja para agrupar la cola por su nombre; D25: el alumno, para buscar su nombre.
        assertThat(pending).containsExactly(new PendingCorrectionResponse(id, contentId, challengeId,
                "Explique la herencia", "Maximo 10 lineas", "Menciona polimorfismo", new BigDecimal("25.00"),
                "Respuesta larga del alumno", 10, false, null, false, 2L, null, null, STUDENT,
                new ReanalysisResponse(null, 0, MAX_REANALYSES, false, ReanalysisUnavailableReason.NO_SUGGESTION)));
        assertThat(PendingCorrectionResponse.class.getRecordComponents())
                .extracting(component -> component.getName().toLowerCase())
                .noneMatch(name -> name.contains("attempt")
                        || name.contains("waiting") || name.contains("closed") || name.contains("evaluation")
                        || name.contains("due_at") || name.contains("dueat"));
    }

    @Test
    @DisplayName("HU52 (CI-68) - la cola muestra la rubrica de la version vigente de la copia y la respuesta por la version vista")
    void pending_showsTheCurrentRubricAndFindsTheAnswerByTheSeenVersion() {
        final ItemEntity copy = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        copy.setSourceItemId(1L);
        final ItemVersionEntity seen = copy.addVersion("Explique la herencia", ItemType.OPEN_ANSWER,
                "{\"instructions\":\"Maximo 10 lineas\"}", "{\"rubric\":\"Rubrica con un error\"}", NOW);
        seen.setId(2L);
        copy.addVersion("Explique la herencia", ItemType.OPEN_ANSWER, "{\"instructions\":\"Maximo 10 lineas\"}",
                "{\"rubric\":\"Rubrica arreglada\"}", NOW).setId(3L);
        when(versions.findAllByIdInFetchingItem(Set.of(2L))).thenReturn(List.of(seen));
        final String answers = "[{\"item_version_id\":2,\"response\":{\"answer\":\"Lo que contesto\"}}]";
        when(repository.findPendingOf(TestOrganizations.PRIMARY, TEACHER, NOW)).thenReturn(List.of(new PendingRow(CORRECTION, UUID.randomUUID(),
                null, new BigDecimal("25.00"), 2L, "Explique la herencia", seen.getPayload(), seen.getCriterion(),
                answers, 100, null, 0L, null)));

        final PendingCorrectionResponse pending = service().pending(TestOrganizations.PRIMARY, TEACHER).get(0);

        assertThat(pending.rubric()).isEqualTo("Rubrica arreglada");
        assertThat(pending.answer()).isEqualTo("Lo que contesto");
        assertThat(pending.statement()).isEqualTo("Explique la herencia");
    }

    @Test
    @DisplayName("CA1 - una respuesta guardada como texto suelto o con otra forma se muestra igual, sin perderla")
    void pending_answerFallbacks() {
        final String answers = "[{\"item_version_id\":2,\"response\":\"texto suelto\"},"
                + "{\"item_version_id\":3,\"response\":{\"otra\":1}}]";
        when(repository.findPendingOf(TestOrganizations.PRIMARY, TEACHER, NOW)).thenReturn(List.of(
                new PendingRow(UUID.randomUUID(), UUID.randomUUID(), null, BigDecimal.TEN, 2L, "Q", "{}", "{}", answers, 100, null, 0L, null),
                new PendingRow(UUID.randomUUID(), UUID.randomUUID(), null, BigDecimal.TEN, 3L, "Q", "{}", "{}", answers, 100, null, 0L, null)));

        assertThat(service().pending(TestOrganizations.PRIMARY, TEACHER)).extracting(PendingCorrectionResponse::answer)
                .containsExactly("texto suelto", "{\"otra\":1}");
    }

    @Test
    @DisplayName("CA1 - sin rubrica ni respuesta, ambas viajan nulas y la cola no falla")
    void pending_withoutRubricNorAnswer() {
        when(repository.findPendingOf(TestOrganizations.PRIMARY, TEACHER, NOW)).thenReturn(List.of(new PendingRow(UUID.randomUUID(),
                UUID.randomUUID(), null, new BigDecimal("100.00"), 2L, "Q", "{\"instructions\":\"i\"}", "{}", "[]", 100, null, 0L, null)));

        final List<PendingCorrectionResponse> pending = service().pending(TestOrganizations.PRIMARY, TEACHER);

        assertThat(pending).singleElement().satisfies(item -> {
            assertThat(item.rubric()).isNull();
            assertThat(item.answer()).isNull();
        });
    }

    @Test
    @DisplayName("HU82 CA4 - cada respuesta avisa si vence dentro de las 12 h, sin decir cuando")
    void pending_warnsWhatIsDueSoon() {
        when(repository.findPendingOf(TestOrganizations.PRIMARY, TEACHER, NOW)).thenReturn(List.of(
                new PendingRow(UUID.randomUUID(), UUID.randomUUID(), null, BigDecimal.TEN, 2L, "Q", "{}", "{}", "[]", 100,
                        NOW.plus(Duration.ofHours(11)), 0L, null),
                new PendingRow(UUID.randomUUID(), UUID.randomUUID(), null, BigDecimal.TEN, 3L, "Q", "{}", "{}", "[]", 100,
                        NOW.plus(Duration.ofHours(13)), 0L, null),
                new PendingRow(UUID.randomUUID(), UUID.randomUUID(), null, BigDecimal.TEN, 4L, "Q", "{}", "{}", "[]", 100,
                        null, 0L, null)));

        assertThat(service().pending(TestOrganizations.PRIMARY, TEACHER)).extracting(PendingCorrectionResponse::dueSoon)
                .containsExactly(true, false, false);
    }

    @Test
    @DisplayName("CA1 - sin pendientes devuelve la lista vacia")
    void pending_empty() {
        when(repository.findPendingOf(TestOrganizations.PRIMARY, TEACHER, NOW)).thenReturn(List.of());

        assertThat(service().pending(TestOrganizations.PRIMARY, TEACHER)).isEmpty();
    }

    @Test
    @DisplayName("CA3 - un profesor ajeno recibe 403 y no se llega a recordScore")
    void settle_foreignTeacherIsForbidden() {
        org.mockito.Mockito.doThrow(new OwnershipDeniedException("contenido ajeno"))
                .when(access).requireCorrector(null, "otro");
        final UUID evaluationId = UUID.randomUUID();
        when(repository.findTarget(CORRECTION)).thenReturn(Optional.of(new Target(evaluationId, 20L, TEACHER)));

        assertThatThrownBy(() -> service().settle("otro", CORRECTION, new BigDecimal("10")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        verifyNoInteractions(manualGrading);
    }

    @Test
    @DisplayName("CA2 - una respuesta que no existe da 404")
    void settle_unknownIsNotFound() {
        when(repository.findTarget(CORRECTION)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().settle(TEACHER, CORRECTION, BigDecimal.ONE))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(manualGrading);
    }

    @Test
    @DisplayName("HU33 - el 409 y el 400 de recordScore llegan tal cual y no se marca quien corrigio")
    void settle_propagatesRecordScoreErrors() {
        final UUID evaluationId = UUID.randomUUID();
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(CORRECTION, 2L, NOW);
        when(repository.findTarget(CORRECTION)).thenReturn(Optional.of(new Target(evaluationId, 20L, TEACHER)));
        when(manualGrading.recordScore(any(), any(), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "la correccion ya esta finalizada"));

        assertThatThrownBy(() -> service().settle(TEACHER, CORRECTION, new BigDecimal("40")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        assertThat(entry.getCorrectedBy()).isNull();
        verify(repository, never()).findById(any());
    }

    @Test
    @DisplayName("CA2 - con otra pendiente se asienta la nota por recordScore pero todavia no se califica el desafio")
    void settle_withAnotherPendingDoesNotGrade() {
        final ManualCorrectionEntity entry = givenAnEntry(EvaluationStatus.PENDING);

        final SettledCorrectionResponse response = service().settle(TEACHER, CORRECTION, new BigDecimal("17.5"));

        assertThat(response.pointsObtained()).isEqualByComparingTo("17.50");
        assertThat(response.challengeGraded()).isFalse();
        assertThat(entry.getCorrectedBy()).isEqualTo(TEACHER);
        assertThat(entry.getCorrectedAt()).isEqualTo(NOW);
        verify(manualGrading).recordScore(any(), eq(20L), eq(new BigDecimal("17.5")));
    }

    @Test
    @DisplayName("CA2 / HU33 - si recordScore consolida la nota, la respuesta dice que el desafio quedo calificado")
    void settle_lastOneGradesTheChallenge() {
        givenAnEntry(EvaluationStatus.FINAL);

        final SettledCorrectionResponse response = service().settle(TEACHER, CORRECTION, new BigDecimal("17.50"));

        assertThat(response.challengeGraded()).isTrue();
        assertThat(response.correctionId()).isEqualTo(CORRECTION);
    }

    @Test
    @DisplayName("HU33 - repetir la misma nota no cambia quien corrigio")
    void settle_repeatedKeepsTheFirstCorrector() {
        final ManualCorrectionEntity entry = givenAnEntry(EvaluationStatus.FINAL);
        entry.markCorrected("primero", NOW.minusSeconds(60));

        service().settle(TEACHER, CORRECTION, new BigDecimal("17.50"));

        assertThat(entry.getCorrectedBy()).isEqualTo("primero");
        assertThat(entry.getCorrectedAt()).isEqualTo(NOW.minusSeconds(60));
    }

    @Test
    @DisplayName("HU34 - repetir la misma nota al modificar no asienta auditoria ni altera corrector y respeta estado")
    void settle_modifyWithSameScoreDoesNotSaveAuditNorAlterCorrector() {
        final ManualCorrectionEntity entry = givenAnEntry(EvaluationStatus.PENDING, new BigDecimal("60.00"), false);
        entry.markCorrected("primero", NOW.minusSeconds(60));

        final SettledCorrectionResponse response = service().settle(TEACHER, CORRECTION,
                new BigDecimal("60.00"), "motivo valido");

        assertThat(response.pointsObtained()).isEqualByComparingTo("60.00");
        assertThat(response.challengeGraded()).isFalse();
        assertThat(entry.getCorrectedBy()).isEqualTo("primero");
        assertThat(entry.getCorrectedAt()).isEqualTo(NOW.minusSeconds(60));
        verify(history, never()).save(any());
    }

    @Test
    @DisplayName("HU34 - repetir la misma nota en primera correccion concurrente no asienta auditoria ni altera corrector")
    void settle_firstCorrection_sameScoreDoesNotSaveAuditNorAlterCorrector() {
        final ManualCorrectionEntity entry = givenAnEntry(EvaluationStatus.PENDING, null, false);
        entry.markCorrected("primero", NOW.minusSeconds(60));

        final SettledCorrectionResponse response = service().settle(TEACHER, CORRECTION, new BigDecimal("60.00"));

        assertThat(response.pointsObtained()).isEqualByComparingTo("60.00");
        assertThat(response.challengeGraded()).isFalse();
        assertThat(entry.getCorrectedBy()).isEqualTo("primero");
        assertThat(entry.getCorrectedAt()).isEqualTo(NOW.minusSeconds(60));
        verify(history, never()).save(any());
    }

    @Test
    @DisplayName("HU34 - repetir la misma nota sin motivo no falla con 400")
    void settle_modifyWithSameScoreWithoutReasonDoesNotFail() {
        final ManualCorrectionEntity entry = givenAnEntry(EvaluationStatus.PENDING, new BigDecimal("60.00"), false);
        entry.markCorrected("primero", NOW.minusSeconds(60));

        final SettledCorrectionResponse response = service().settle(TEACHER, CORRECTION,
                new BigDecimal("60.00"), null);

        assertThat(response.pointsObtained()).isEqualByComparingTo("60.00");
        assertThat(response.challengeGraded()).isFalse();
        verify(history, never()).save(any());
    }

    @Test
    @DisplayName("HU34-CA1 / Task #4794 - la primera correccion asienta una fila de auditoria con nota previa null")
    void settle_firstCorrection_recordsHistoryWithNullPreviousPoints() {
        final ManualCorrectionEntity entry = givenAnEntry(EvaluationStatus.PENDING, null);

        final SettledCorrectionResponse response = service().settle(TEACHER, CORRECTION,
                new BigDecimal("60.00"), "primera vez");

        assertThat(response.pointsObtained()).isEqualByComparingTo("60.00");
        final ArgumentCaptor<CorrectionHistoryEntity> captor = ArgumentCaptor.forClass(CorrectionHistoryEntity.class);
        verify(history).save(captor.capture());
        final CorrectionHistoryEntity saved = captor.getValue();
        assertThat(saved.getManualCorrectionId()).isEqualTo(CORRECTION);
        assertThat(saved.getTeacherId()).isEqualTo(TEACHER);
        assertThat(saved.getPreviousPoints()).isNull();
        assertThat(saved.getNewPoints()).isEqualByComparingTo("60.00");
        assertThat(saved.getReason()).isEqualTo("primera vez");
        assertThat(saved.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("HU34-CA1 / Escenario 1 (Task #4798) - de 60 a 75 con motivo registra fila con nota previa 60 y nueva 75")
    void settle_modifyScoreWithReason_recordsHistoryWithBothScores() {
        givenAnEntry(EvaluationStatus.FINAL, new BigDecimal("60.00"));

        final SettledCorrectionResponse response = service().settle(TEACHER, CORRECTION, new BigDecimal("75.00"),
                "se contemplo el desarrollo del punto 3");

        assertThat(response.pointsObtained()).isEqualByComparingTo("75.00");
        final ArgumentCaptor<CorrectionHistoryEntity> captor = ArgumentCaptor.forClass(CorrectionHistoryEntity.class);
        verify(history).save(captor.capture());
        final CorrectionHistoryEntity saved = captor.getValue();
        assertThat(saved.getManualCorrectionId()).isEqualTo(CORRECTION);
        assertThat(saved.getTeacherId()).isEqualTo(TEACHER);
        assertThat(saved.getPreviousPoints()).isEqualByComparingTo("60.00");
        assertThat(saved.getNewPoints()).isEqualByComparingTo("75.00");
        assertThat(saved.getReason()).isEqualTo("se contemplo el desarrollo del punto 3");
        assertThat(saved.getCreatedAt()).isEqualTo(NOW);
        verify(manualGrading).updateScore(any(), eq(20L), eq(new BigDecimal("75.00")),
                eq("se contemplo el desarrollo del punto 3"), any());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    @DisplayName("D-J - modificar nota con motivo nulo o en blanco se acepta")
    void settle_modifyScoreWithoutReason_isAccepted(final String optionalReason) {
        givenAnEntry(EvaluationStatus.FINAL, new BigDecimal("60.00"));

        final SettledCorrectionResponse response = service().settle(TEACHER, CORRECTION,
                new BigDecimal("75.00"), optionalReason);

        assertThat(response.pointsObtained()).isEqualByComparingTo("75.00");
        verify(manualGrading, times(1)).updateScore(any(), eq(20L), eq(new BigDecimal("75.00")),
                eq(optionalReason), any());
    }

    @Test
    @DisplayName("HU34-CA3 / Task #4797 - el historial se consulta completo y ordenado cronologicamente")
    void history_orderedChronologically() {
        when(repository.findTarget(CORRECTION)).thenReturn(Optional.of(
                new Target(UUID.randomUUID(), 20L, TEACHER, new BigDecimal("75.00"))));
        final CorrectionHistoryEntity h1 = new CorrectionHistoryEntity(
                CORRECTION, TEACHER, null, new BigDecimal("60.00"), null, NOW.minusSeconds(100));
        ReflectionTestUtils.setField(h1, "id", 1L);
        final CorrectionHistoryEntity h2 = new CorrectionHistoryEntity(
                CORRECTION, TEACHER, new BigDecimal("60.00"), new BigDecimal("75.00"), "motivo", NOW);
        ReflectionTestUtils.setField(h2, "id", 2L);
        when(history.findByManualCorrectionIdOrderByCreatedAtAscIdAsc(CORRECTION)).thenReturn(List.of(h1, h2));

        final List<CorrectionHistoryResponse> result = service().history(TEACHER, false, CORRECTION);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).id()).isEqualTo(1L);
        assertThat(result.get(0).previousPoints()).isNull();
        assertThat(result.get(0).newPoints()).isEqualByComparingTo("60.00");
        assertThat(result.get(1).id()).isEqualTo(2L);
        assertThat(result.get(1).previousPoints()).isEqualByComparingTo("60.00");
        assertThat(result.get(1).newPoints()).isEqualByComparingTo("75.00");
    }

    @Test
    @DisplayName("HU34 / Task #4797 - un profesor ajeno recibe 403 al consultar el historial")
    void history_otherTeacherGetsForbidden() {
        org.mockito.Mockito.doThrow(new OwnershipDeniedException("contenido ajeno"))
                .when(access).requireReader(null, "otroProfesor");
        when(repository.findTarget(CORRECTION)).thenReturn(Optional.of(
                new Target(UUID.randomUUID(), 20L, TEACHER, new BigDecimal("75.00"))));

        assertThatThrownBy(() -> service().history("otroProfesor", false, CORRECTION))
                .isInstanceOf(OwnershipDeniedException.class);
        verifyNoInteractions(history);
    }

    @Test
    @DisplayName("HU34 / Task #4797 - un ADMIN puede consultar el historial aunque el contenido sea ajeno")
    void history_adminCanViewAnyCorrection() {
        when(repository.findTarget(CORRECTION)).thenReturn(Optional.of(
                new Target(UUID.randomUUID(), 20L, TEACHER, new BigDecimal("75.00"))));
        when(history.findByManualCorrectionIdOrderByCreatedAtAscIdAsc(CORRECTION)).thenReturn(List.of());

        final List<CorrectionHistoryResponse> result = service().history("adminUser", true, CORRECTION);

        assertThat(result).isEmpty();
        verify(history).findByManualCorrectionIdOrderByCreatedAtAscIdAsc(CORRECTION);
    }

    @Test
    @DisplayName("HU34 / Task #4797 - una correccion inexistente da 404 al consultar historial")
    void history_unknownCorrectionThrows404() {
        when(repository.findTarget(CORRECTION)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().history(TEACHER, false, CORRECTION))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(history);
    }

    @Test
    @DisplayName("HU36 extra - el conteo por contenido se arma del repositorio, sin datos del alumno")
    void pendingByContent_mapsTheCounts() {
        final UUID contentId = UUID.randomUUID();
        final UUID challengeId = UUID.randomUUID();
        when(repository.countPendingOf(TestOrganizations.PRIMARY, TEACHER, NOW)).thenReturn(List.of(
                new ManualCorrectionRepository.PendingCount(contentId, challengeId, 12L, NOW.plusSeconds(60))));

        assertThat(service().pendingByContent(TestOrganizations.PRIMARY, TEACHER)).containsExactly(
                new PendingByContentResponse(contentId, challengeId, 12L, NOW.plusSeconds(60), null, null));
    }

    // Una entrada de TEACHER sobre la fila 20 del contenido; recordScore deja la evaluacion en el estado dado.
    private ManualCorrectionEntity givenAnEntry(final String statusAfter) {
        return givenAnEntry(statusAfter, null, true);
    }

    private ManualCorrectionEntity givenAnEntry(final String statusAfter, final BigDecimal currentPoints) {
        return givenAnEntry(statusAfter, currentPoints, true);
    }

    private ManualCorrectionEntity givenAnEntry(final String statusAfter, final BigDecimal currentPoints, final boolean modified) {
        final UUID evaluationId = UUID.randomUUID();
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(CORRECTION, 2L, NOW);
        when(repository.findTarget(CORRECTION)).thenReturn(Optional.of(
                new Target(evaluationId, 20L, TEACHER, currentPoints)));
        if (currentPoints == null) {
            when(manualGrading.recordScore(any(), any(), any()))
                    .thenAnswer(invocation -> new ManualGradingService.ManualCorrectionRecord(
                            EvaluationEntity.builder().id(evaluationId).status(statusAfter).build(), modified,
                            invocation.getArgument(2)));
        } else {
            when(manualGrading.updateScore(any(), any(), any(), any(), any()))
                    .thenReturn(new ManualGradingService.ManualCorrectionUpdate(
                            EvaluationEntity.builder().id(evaluationId).status(statusAfter).build(),
                            currentPoints, modified, currentPoints));
        }
        // HU121 / COR-04: la devolucion puede actualizarse sin cambiar la decision previa.
        if (modified) {
            when(repository.findById(CORRECTION)).thenReturn(Optional.of(entry));
        }
        return entry;
    }

    private static EvaluationItemEntity item(final EvaluationEntity evaluation, final Long id, final Long contentItemId,
                                             final BigDecimal obtained) {
        final EvaluationItemEntity item = new EvaluationItemEntity(evaluation.getId(), contentItemId,
                new BigDecimal("25.00"), obtained);
        ReflectionTestUtils.setField(item, "id", id);
        return item;
    }

    @Test
    @DisplayName("HU91 review 2 - si otra correccion gana la carrera, aceptar da el 409 del bloqueo y no recorrige")
    void acceptSuggestion_losingTheRaceUnderTheLock_returns409() {
        final UUID evaluationId = UUID.randomUUID();
        when(repository.findTarget(CORRECTION)).thenReturn(Optional.of(new Target(evaluationId, 7L, TEACHER, null)));
        when(repository.findById(CORRECTION)).thenReturn(Optional.of(suggested()));
        when(manualGrading.recordSuggestedScore(evaluationId, 7L, null, true))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "la correccion ya esta finalizada"));

        assertThatThrownBy(() -> service().acceptSuggestion(TEACHER, CORRECTION))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        verify(manualGrading, never()).updateScore(any(), any(), any(), any(), any());
        verify(history, never()).save(any());
    }

    @Test
    @DisplayName("HU91 review 2 - aceptar dos veces el mismo puntaje no cambia nada ni duplica el historial")
    void acceptSuggestion_twiceWithTheSamePoints_isIdempotent() {
        final UUID evaluationId = UUID.randomUUID();
        when(repository.findTarget(CORRECTION)).thenReturn(Optional.of(
                new Target(evaluationId, 7L, TEACHER, new BigDecimal("25.00"))));
        when(repository.findById(CORRECTION)).thenReturn(Optional.of(suggested()));
        when(manualGrading.recordSuggestedScore(evaluationId, 7L, null, true)).thenReturn(
                new ManualGradingService.ManualCorrectionRecord(EvaluationEntity.builder().id(evaluationId)
                        .status(EvaluationStatus.FINAL).build(), false, new BigDecimal("25.00")));

        final SettledCorrectionResponse settled = service().acceptSuggestion(TEACHER, CORRECTION);

        assertThat(settled.pointsObtained()).isEqualByComparingTo("25.00");
        assertThat(settled.challengeGraded()).isTrue();
        verify(history, never()).save(any());
    }

    @Test
    @DisplayName("D21 - aceptar una sugerencia con score asienta score x el puntaje de la pregunta")
    void acceptSuggestion_withScore_settlesTheWeightedPoints() {
        final UUID evaluationId = UUID.randomUUID();
        final ManualCorrectionEntity withScore = new ManualCorrectionEntity(CORRECTION, 7L, NOW);
        withScore.requestSuggestion(NOW);
        withScore.recordSuggestion(true, "RUBRIC_MET", false,
                "{\"ai_outcome\":\"APPLIED\",\"score\":0.5,\"correction_path\":\"AI\"}", NOW);
        when(repository.findTarget(CORRECTION)).thenReturn(Optional.of(new Target(evaluationId, 7L, TEACHER, null)));
        when(repository.findById(CORRECTION)).thenReturn(Optional.of(withScore));
        when(manualGrading.recordSuggestedScore(evaluationId, 7L, 0.5, true)).thenReturn(
                new ManualGradingService.ManualCorrectionRecord(EvaluationEntity.builder().id(evaluationId)
                        .status(EvaluationStatus.PENDING).build(), true, new BigDecimal("30.00")));
        when(evaluationItems.findById(7L)).thenReturn(Optional.of(
                new EvaluationItemEntity(evaluationId, 1L, new BigDecimal("60.00"), null)));

        final SettledCorrectionResponse settled = service().acceptSuggestion(TEACHER, CORRECTION);

        assertThat(settled.pointsObtained()).isEqualByComparingTo("30.00");
        verify(manualGrading).recordSuggestedScore(evaluationId, 7L, 0.5, true);
        verify(history).save(any());
    }

    @Test
    @DisplayName("Cambio D21 (2026-11-08) - aceptar una PARTIAL_COVERAGE sin IA asienta y audita el mismo puntaje que "
            + "muestra la cola: coverage x el puntaje de la pregunta")
    void acceptSuggestion_withALexicalPartial_settlesWhatTheQueueShows() {
        final UUID evaluationId = UUID.randomUUID();
        final ManualCorrectionEntity partial = new ManualCorrectionEntity(CORRECTION, 7L, NOW);
        partial.requestSuggestion(NOW);
        partial.recordSuggestion(false, "PARTIAL_COVERAGE", false,
                "{\"correction_path\":\"NO_AI\",\"coverage\":0.5,\"matched_terms\":[\"pila\"]}", NOW);
        final BigDecimal max = new BigDecimal("60.00");
        final BigDecimal shown = CorrectionSuggestionView.of(JsonMapper.builder().build(), partial, max).suggestedPoints();
        when(repository.findTarget(CORRECTION)).thenReturn(Optional.of(new Target(evaluationId, 7L, TEACHER, null)));
        when(repository.findById(CORRECTION)).thenReturn(Optional.of(partial));
        when(manualGrading.recordSuggestedScore(evaluationId, 7L, 0.5, false)).thenReturn(
                new ManualGradingService.ManualCorrectionRecord(EvaluationEntity.builder().id(evaluationId)
                        .status(EvaluationStatus.PENDING).build(), true, SuggestedScore.points(max, 0.5, false)));
        when(evaluationItems.findById(7L)).thenReturn(Optional.of(new EvaluationItemEntity(evaluationId, 1L, max, null)));

        final SettledCorrectionResponse settled = service().acceptSuggestion(TEACHER, CORRECTION);

        assertThat(shown).isEqualByComparingTo("30.00");
        assertThat(settled.pointsObtained()).isEqualByComparingTo(shown);
        verify(manualGrading).recordSuggestedScore(evaluationId, 7L, 0.5, false);
        final ArgumentCaptor<CorrectionHistoryEntity> saved = ArgumentCaptor.forClass(CorrectionHistoryEntity.class);
        verify(history).save(saved.capture());
        assertThat(saved.getValue().getSuggestedPoints()).isEqualByComparingTo(shown);
    }

    @Test
    @DisplayName("Cambio D21 (2026-11-08) - el asentado del sistema (HU96) usa la misma cobertura que la cola")
    void acceptSuggestionAsSystem_withALexicalPartial_usesTheCoverage() {
        final UUID evaluationId = UUID.randomUUID();
        final EvaluationEntity evaluation = EvaluationEntity.builder().id(evaluationId)
                .status(EvaluationStatus.PENDING).build();
        final ManualCorrectionEntity partial = new ManualCorrectionEntity(CORRECTION, 7L, NOW);
        partial.requestSuggestion(NOW);
        partial.recordSuggestion(false, "PARTIAL_COVERAGE", false, "{\"coverage\":0.25}", NOW);
        when(manualGrading.recordSystemSuggestedScore(evaluation, 3L, 0.25, false)).thenReturn(
                new ManualGradingService.ManualCorrectionRecord(evaluation, true, new BigDecimal("15.00")));
        when(repository.findById(CORRECTION)).thenReturn(Optional.of(partial));
        when(evaluationItems.findById(7L)).thenReturn(Optional.of(
                new EvaluationItemEntity(evaluationId, 1L, new BigDecimal("60.00"), null)));

        service().acceptSuggestionAsSystem(evaluation, partial, 3L);

        verify(manualGrading).recordSystemSuggestedScore(evaluation, 3L, 0.25, false);
        final ArgumentCaptor<CorrectionHistoryEntity> saved = ArgumentCaptor.forClass(CorrectionHistoryEntity.class);
        verify(history).save(saved.capture());
        assertThat(saved.getValue().getSuggestedPoints()).isEqualByComparingTo("15.00");
    }

    @Test
    @DisplayName("HU91 respaldo lexico: mientras la sugerencia sigue REQUESTED, el resultado sin IA no se puede aceptar")
    void acceptSuggestion_withAWaitingFallback_returns409() {
        final UUID evaluationId = UUID.randomUUID();
        final ManualCorrectionEntity waiting = new ManualCorrectionEntity(CORRECTION, 11L, NOW);
        waiting.requestSuggestion(NOW);
        waiting.keepFallback(true, "FULL_COVERAGE", false, "{\"ai_outcome\":\"UNAVAILABLE\"}");
        when(repository.findTarget(CORRECTION)).thenReturn(Optional.of(new Target(evaluationId, 7L, TEACHER, null)));
        when(repository.findById(CORRECTION)).thenReturn(Optional.of(waiting));

        assertThatThrownBy(() -> service().acceptSuggestion(TEACHER, CORRECTION))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        verifyNoInteractions(manualGrading);
    }

    // Una entrada de la cola con la sugerencia "correcta" del Tema 07 sobre la fila 11 de evaluation_item.
    private static ManualCorrectionEntity suggested() {
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(CORRECTION, 11L, NOW);
        correction.requestSuggestion(NOW);
        correction.recordSuggestion(true, "FULL_COVERAGE", false, "{}", NOW);
        return correction;
    }
}
