package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemImpactResponse;
import ar.edu.utn.frc.tup.p4.models.EditClassification;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository.ItemUsage;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository.ImpactCandidate;
import ar.edu.utn.frc.tup.p4.services.impl.RecalculationImpactEstimator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU51 #4839 (CI-66): la estimacion de {@link RecalculationImpactEstimator} usa la misma regla de seleccion que el registro del recalculo de HU53
 * ({@link RecalculationSelection}). Esta en este paquete
 * para leer las respuestas con el {@link GradingService} real, sin correctores.
 */
@ExtendWith(MockitoExtension.class)
class RecalculationImpactEstimatorTest {

    private static final long ITEM = 7L;

    private static final long VERSION = 70L;

    private static final UUID CONTENT = UUID.randomUUID();

    private static final String ANSWERED = "[{\"item_version_id\": 70, \"response\": {\"selected_index\": 0}}]";

    private static final Instant AT = Instant.parse("2026-10-20T00:00:00Z");

    @Mock
    private ContentRepository contents;

    @Mock
    private EvaluationRepository evaluations;

    @Mock
    private CalculatedDrawService draws;

    private RecalculationImpactEstimator estimator;

    @BeforeEach
    void setUp() {
        estimator = new RecalculationImpactEstimator(contents, evaluations, new GradingService(List.of(),
                JsonMapper.builder().build(), draws, false));
    }

    @Test
    @DisplayName("HU51 (CI-66): cuentan las pendientes y las que tienen nota recuperable; no las finales sin nota, las "
            + "vencidas, las vencidas o rechazadas por el motor, las vacias ni las que no respondieron la pregunta")
    void theSelectionRuleIsTheOneOfTheRecalculation() {
        when(contents.findActiveUsagesOfItem(ITEM)).thenReturn(List.of(new ItemUsage(CONTENT, null)));
        when(evaluations.findImpactCandidates(any())).thenReturn(List.of(
                candidate(EvaluationStatus.PENDING, null, null, null, ANSWERED),
                candidate(EvaluationStatus.FINAL, new BigDecimal("80.00"), null, null, ANSWERED),
                candidate(EvaluationStatus.FINAL, null, null, null, ANSWERED),
                candidate(EvaluationStatus.EXPIRED, new BigDecimal("50.00"), null, null, ANSWERED),
                candidate(EvaluationStatus.FINAL, new BigDecimal("80.00"), AT, null, ANSWERED),
                candidate(EvaluationStatus.PENDING, null, null, AT, ANSWERED),
                candidate(EvaluationStatus.PENDING, null, null, null, "[]"),
                candidate(EvaluationStatus.PENDING, null, null, null, null),
                candidate(EvaluationStatus.PENDING, null, null, null,
                        "[{\"item_version_id\": 99, \"response\": {\"selected_index\": 0}}]")));

        final ItemImpactResponse impact = estimator.estimate(ITEM, Set.of(VERSION), EditClassification.RECALCULATION);

        assertThat(impact.estimatedSubmissions()).isEqualTo(2);
        assertThat(impact.affectedContents()).singleElement().satisfies(content -> {
            assertThat(content.contentId()).isEqualTo(CONTENT);
            assertThat(content.courseCohortId()).isNull();
            assertThat(content.submissions()).isEqualTo(2);
        });
    }

    @Test
    @DisplayName("HU51 (CI-72): un contenido que usa la pregunta sin entregas que recalcular tambien se lista, con 0")
    void aContentWithoutSubmissionsIsListedWithZero() {
        final UUID empty = UUID.randomUUID();
        when(contents.findActiveUsagesOfItem(ITEM)).thenReturn(List.of(new ItemUsage(empty, UUID.randomUUID()),
                new ItemUsage(CONTENT, null)));
        when(evaluations.findImpactCandidates(any())).thenReturn(List.of(
                candidate(EvaluationStatus.PENDING, null, null, null, ANSWERED)));

        final ItemImpactResponse impact = estimator.estimate(ITEM, Set.of(VERSION), EditClassification.RECALCULATION);

        assertThat(impact.estimatedSubmissions()).isEqualTo(1);
        assertThat(impact.affectedContents()).extracting(content -> content.contentId(), content -> content.submissions())
                .containsExactly(tuple(CONTENT, 1), tuple(empty, 0));
    }

    @Test
    @DisplayName("HU51: una entrega que respondio una version vieja de la pregunta tambien cuenta")
    void anOlderVersionCounts() {
        when(contents.findActiveUsagesOfItem(ITEM)).thenReturn(List.of(new ItemUsage(CONTENT, null)));
        when(evaluations.findImpactCandidates(any())).thenReturn(List.of(
                candidate(EvaluationStatus.PENDING, null, null, null, ANSWERED)));

        assertThat(estimator.estimate(ITEM, Set.of(69L, VERSION, 71L), EditClassification.RECALCULATION)
                .estimatedSubmissions()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU51: una errata no consulta nada y no tiene impacto")
    void anErratumHasNoImpact() {
        final ItemImpactResponse impact = estimator.estimate(ITEM, Set.of(VERSION), EditClassification.ERRATUM);

        assertThat(impact.editClassification()).isEqualTo(EditClassification.ERRATUM);
        assertThat(impact.estimatedSubmissions()).isZero();
        assertThat(impact.affectedContents()).isEmpty();
        verifyNoInteractions(contents, evaluations);
    }

    @Test
    @DisplayName("HU51: una pregunta que no esta en ningun contenido no busca entregas")
    void aQuestionInNoContentHasNoSubmissions() {
        when(contents.findActiveUsagesOfItem(ITEM)).thenReturn(List.of());

        assertThat(estimator.estimate(ITEM, Set.of(VERSION), EditClassification.RECALCULATION).estimatedSubmissions())
                .isZero();
        verifyNoInteractions(evaluations);
    }

    @Test
    @DisplayName("HU51 (HU53, HU55 archivada): ninguna respuesta vuelve a la cola del profesor con el recalculo de hoy")
    void noAnswerIsRequeued() {
        when(contents.findActiveUsagesOfItem(ITEM)).thenReturn(List.of(new ItemUsage(CONTENT, null)));
        when(evaluations.findImpactCandidates(any())).thenReturn(List.of(
                candidate(EvaluationStatus.PENDING, null, null, null, ANSWERED)));

        assertThat(estimator.estimate(ITEM, Set.of(VERSION), EditClassification.RECALCULATION).requeuedAnswers())
                .isZero();
    }

    private static ImpactCandidate candidate(final String status, final BigDecimal grade, final Instant expired,
                                             final Instant rejected, final String answers) {
        return new ImpactCandidate(CONTENT, status, grade, expired, rejected, answers);
    }

    @Test
    @DisplayName("N-08: una pregunta del banco que solo tienen copias en los desafios no recalcula nada: sin contenidos "
            + "ni aviso")
    void aBankQuestionUsedOnlyByCopiesDoesNotRecalculate() {
        when(contents.findActiveUsagesOfItem(ITEM)).thenReturn(List.of());

        final ItemImpactResponse impact = estimator.estimate(ITEM, Set.of(VERSION), EditClassification.RECALCULATION);

        assertThat(impact.editClassification()).isEqualTo(EditClassification.RECALCULATION);
        assertThat(impact.affectedContents()).isEmpty();
        assertThat(impact.recalculates()).isFalse();
        verifyNoInteractions(evaluations);
    }

    @Test
    @DisplayName("N-08: un contenido que usa la pregunta recalcula aunque todavia no tenga entregas")
    void aContentWithoutSubmissionsStillRecalculates() {
        when(contents.findActiveUsagesOfItem(ITEM)).thenReturn(List.of(new ItemUsage(CONTENT, null)));
        when(evaluations.findImpactCandidates(any())).thenReturn(List.of());

        final ItemImpactResponse impact = estimator.estimate(ITEM, Set.of(VERSION), EditClassification.RECALCULATION);

        assertThat(impact.estimatedSubmissions()).isZero();
        assertThat(impact.recalculates()).isTrue();
    }
}
