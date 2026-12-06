package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentDrawRuleEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.RecalculationEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.services.RecalculationScorer.Score;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU107-CA1 - Tests unitarios de {@link RecalculationScorer} (HU53, CI-68, CI-70).
 *
 * <p>Cada guarda del candidato afirma el mensaje del error; el camino feliz afirma los puntajes, que
 * lo manual se conserva sin pasar por el corrector y que la respuesta ausente llega como
 * {@code MissingNode}.</p>
 */
@ExtendWith(MockitoExtension.class)
class RecalculationScorerTest {

    /** Lo que vale cada pregunta en el pedido. */
    private static final BigDecimal FIFTY = new BigDecimal("50.00");

    /** Claves congeladas del pedido. */
    @Mock
    private RecalculationDefinition definitions;

    /** Contenidos. */
    @Mock
    private ContentRepository contents;

    /** Versiones inmutables. */
    @Mock
    private ItemVersionRepository versions;

    /** Correctores. */
    @Mock
    private GradingService grading;

    /** Mapper real para el snapshot. */
    private final JsonMapper mapper = JsonMapper.builder().build();

    /** Servicio bajo prueba. */
    private RecalculationScorer scorer;

    /** La entrega que se recalcula. */
    private EvaluationEntity evaluation;

    /** El pedido durable. */
    private RecalculationEntity job;

    @BeforeEach
    void setUp() {
        scorer = new RecalculationScorer(definitions, contents, versions, grading, mapper);
        evaluation = EvaluationEntity.builder()
                .id(UUID.randomUUID())
                .deliveryId(UUID.randomUUID())
                .contentId(UUID.randomUUID())
                .answersSnapshot("[respuestas]")
                .build();
        job = new RecalculationEntity();
        job.setDefinitionSnapshot("[definicion]");
    }

    private static ItemVersionEntity version(final long id, final ItemType type) {
        final ItemVersionEntity version = new ItemVersionEntity();
        version.setId(id);
        version.setType(type);
        return version;
    }

    /** Un contenido con una pregunta por version, con ids de fila 100, 101, ... */
    private ContentEntity contentOf(final ItemVersionEntity... seen) {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, evaluation.getContentId(), "prof-1",
                Instant.parse("2026-09-01T00:00:00Z"));
        for (int i = 0; i < seen.length; i++) {
            content.addItem(seen[i], i + 1, FIFTY).setId(100L + i);
        }
        return content;
    }

    private static EvaluationItemEntity detail(final long itemId, final String obtained) {
        return new EvaluationItemEntity(UUID.randomUUID(), itemId, new BigDecimal("40.00"),
                obtained == null ? null : new BigDecimal(obtained));
    }

    private void givenContent(final ContentEntity content) {
        when(contents.findById(evaluation.getContentId())).thenReturn(Optional.of(content));
    }

    /** Lo que el scorer lee antes de validar: la definicion, las claves y las respuestas. */
    private void givenDefinition(final List<RecalculationDefinition.Question> definition,
                                 final Map<Long, JsonNode> responses, final ItemVersionEntity... keys) {
        when(definitions.read("[definicion]")).thenReturn(definition);
        when(versions.findAllByIdInFetchingItem(any())).thenReturn(List.of(keys));
        when(grading.savedResponses("[respuestas]")).thenReturn(responses);
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / CI-70: una pregunta automatica se puntua con la clave del pedido y la manual se conserva")
    void prepare_scoresTheAutomaticQuestionsAndKeepsTheManualOnes() {
        final ItemVersionEntity seenMc = version(7L, ItemType.MULTIPLE_CHOICE);
        final ItemVersionEntity seenOpen = version(8L, ItemType.OPEN_ANSWER);
        final ContentEntity content = contentOf(seenMc, seenOpen);
        givenContent(content);
        final ItemVersionEntity keyMc = version(70L, ItemType.MULTIPLE_CHOICE);
        givenDefinition(List.of(new RecalculationDefinition.Question(100L, 7L, 70L, FIFTY),
                        new RecalculationDefinition.Question(101L, 8L, 80L, FIFTY)),
                Map.of(), keyMc);
        when(grading.scoreAtVersion(any(), any(), any(), any(), any())).thenReturn(new BigDecimal("0.5"));

        final List<Score> scores = scorer.prepare(job, evaluation, List.of(detail(100L, "10.00"), detail(101L, "30.00")));

        assertThat(scores).containsExactly(new Score(100L, FIFTY, new BigDecimal("25.00")),
                new Score(101L, FIFTY, new BigDecimal("30.00")));
        // Sin respuesta guardada para la version vista, el corrector recibe MissingNode, no null.
        verify(grading).scoreAtVersion(same(content), same(content.getItems().get(0)), same(keyMc),
                same(MissingNode.getInstance()), same(evaluation.getDeliveryId()));
        verify(grading, never()).scoreAtVersion(any(), same(content.getItems().get(1)), any(), any(), any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53: la respuesta guardada de la version vista es la que se corrige")
    void prepare_gradesTheSavedResponseOfTheSeenVersion() {
        final ItemVersionEntity seen = version(7L, ItemType.TRUE_FALSE);
        final ContentEntity content = contentOf(seen);
        givenContent(content);
        final ItemVersionEntity key = version(70L, ItemType.TRUE_FALSE);
        final JsonNode saved = mapper.readTree("{\"value\":true}");
        givenDefinition(List.of(new RecalculationDefinition.Question(100L, 7L, 70L, FIFTY)), Map.of(7L, saved), key);
        when(grading.scoreAtVersion(content, content.getItems().get(0), key, saved, evaluation.getDeliveryId()))
                .thenReturn(BigDecimal.ONE);

        final List<Score> scores = scorer.prepare(job, evaluation, List.of(detail(100L, "0.00")));

        assertThat(scores).containsExactly(new Score(100L, FIFTY, new BigDecimal("50.00")));
    }

    @Test
    @DisplayName("HU107-CA1 · HU53: si el contenido no existe, no hay candidato")
    void prepare_withoutTheContent_fails() {
        when(contents.findById(evaluation.getContentId())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> scorer.prepare(job, evaluation, List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("El contenido ya no esta vigente");
        verify(definitions, never()).read(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53: un contenido dado de baja ya no esta vigente")
    void prepare_withADeletedContent_fails() {
        final ContentEntity deleted = contentOf(version(7L, ItemType.TRUE_FALSE));
        deleted.markDeleted(Instant.parse("2026-10-01T00:00:00Z"));
        givenContent(deleted);

        assertThatThrownBy(() -> scorer.prepare(job, evaluation, List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("El contenido ya no esta vigente");
        verify(definitions, never()).read(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53: si el detalle vigente tiene otra cantidad de preguntas que el pedido, no hay candidato")
    void prepare_whenTheDetailSizeDiffersFromTheDefinition_fails() {
        givenContent(contentOf(version(7L, ItemType.TRUE_FALSE)));
        givenDefinition(List.of(new RecalculationDefinition.Question(100L, 7L, 70L, FIFTY)), Map.of());

        assertThatThrownBy(() -> scorer.prepare(job, evaluation, List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("El detalle no coincide con el contenido del pedido");
        verify(grading, never()).scoreAtVersion(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Bolsa de preguntas: el candidato cubre solo las preguntas que recibio la entrega")
    void prepare_withAQuestionPool_scoresOnlyTheReceivedQuestions() {
        final ContentEntity content = contentOf(version(7L, ItemType.TRUE_FALSE), version(8L, ItemType.TRUE_FALSE),
                version(9L, ItemType.TRUE_FALSE));
        final ContentDrawRuleEntity rule = content.addDrawRule(1, 2);
        content.getItems().forEach(item -> item.setDrawRule(rule));
        givenContent(content);
        final ItemVersionEntity key7 = version(70L, ItemType.TRUE_FALSE);
        final ItemVersionEntity key9 = version(90L, ItemType.TRUE_FALSE);
        givenDefinition(List.of(new RecalculationDefinition.Question(100L, 7L, 70L, FIFTY),
                        new RecalculationDefinition.Question(101L, 8L, 80L, FIFTY),
                        new RecalculationDefinition.Question(102L, 9L, 90L, FIFTY)),
                Map.of(), key7, key9);
        when(grading.scoreAtVersion(any(), any(), any(), any(), any())).thenReturn(BigDecimal.ONE);

        final List<Score> scores = scorer.prepare(job, evaluation, List.of(detail(100L, "0.00"), detail(102L, "0.00")));

        assertThat(scores).containsExactly(new Score(100L, FIFTY, FIFTY), new Score(102L, FIFTY, FIFTY));
        verify(grading, never()).scoreAtVersion(any(), same(content.getItems().get(1)), any(), any(), any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53: una pregunta del pedido que ya no esta en el contenido vigente (o dada de baja) falla")
    void prepare_whenAQuestionIsGoneFromTheContent_fails() {
        final ContentEntity content = contentOf(version(7L, ItemType.TRUE_FALSE));
        content.getItems().get(0).markDeleted(Instant.parse("2026-10-01T00:00:00Z"));
        givenContent(content);
        givenDefinition(List.of(new RecalculationDefinition.Question(100L, 7L, 70L, FIFTY)), Map.of());

        assertThatThrownBy(() -> scorer.prepare(job, evaluation, List.of(detail(100L, "0.00"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("La pregunta preparada ya no pertenece a la entrega");
    }

    @Test
    @DisplayName("HU107-CA1 · HU53: una pregunta del pedido sin detalle en la entrega falla")
    void prepare_whenTheDeliveryHasNoDetailForAQuestion_fails() {
        givenContent(contentOf(version(7L, ItemType.TRUE_FALSE)));
        givenDefinition(List.of(new RecalculationDefinition.Question(100L, 7L, 70L, FIFTY)), Map.of());

        assertThatThrownBy(() -> scorer.prepare(job, evaluation, List.of(detail(999L, "0.00"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("La pregunta preparada ya no pertenece a la entrega");
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / HU52: si la pregunta del contenido apunta a otra version que la vista, falla")
    void prepare_whenTheContentPointsToAnotherSeenVersion_fails() {
        givenContent(contentOf(version(7L, ItemType.TRUE_FALSE)));
        givenDefinition(List.of(new RecalculationDefinition.Question(100L, 99L, 70L, FIFTY)), Map.of());

        assertThatThrownBy(() -> scorer.prepare(job, evaluation, List.of(detail(100L, "0.00"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("La pregunta preparada ya no pertenece a la entrega");
        verify(grading, never()).scoreAtVersion(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU53: el snapshot ordena el detalle por pregunta, incluye lo pendiente y se lee de vuelta igual")
    void snapshot_isStableAndReadsBackTheSameScores() {
        final String snapshot = scorer.snapshot(List.of(detail(102L, null), detail(100L, "10.00"), detail(101L, "20.50")));

        assertThat(scorer.read(snapshot)).containsExactly(
                new Score(100L, new BigDecimal("40.00"), new BigDecimal("10.00")),
                new Score(101L, new BigDecimal("40.00"), new BigDecimal("20.50")),
                new Score(102L, new BigDecimal("40.00"), null));
        assertThat(scorer.snapshot(List.of(detail(100L, "10.00"), detail(101L, "20.50"), detail(102L, null))))
                .isEqualTo(snapshot);
    }

    @Test
    @DisplayName("Decision del usuario 2026-10-25 / CI-70: HU53 conserva una corta fijada por el profesor")
    void userDecision20261025PreservesTheFixedShortAnswer() {
        final ItemVersionEntity seen = version(7L, ItemType.SHORT_ANSWER);
        final ContentEntity content = contentOf(seen);
        givenContent(content);
        givenDefinition(List.of(new RecalculationDefinition.Question(100L, 7L, 70L, FIFTY)), Map.of());
        final EvaluationItemEntity fixed = detail(100L, "30.00");
        fixed.fixTeacherScore();

        final List<Score> scores = scorer.prepare(job, evaluation, List.of(fixed));

        assertThat(scores).containsExactly(new Score(100L, FIFTY, new BigDecimal("30.00"), true));
        verify(grading, never()).scoreAtVersion(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Decision del usuario 2026-10-25 / CI-71: cambiar la autoridad invalida la base aunque el numero sea igual")
    void userDecision20261025AuthorityIsPartOfTheSnapshot() {
        final EvaluationItemEntity item = detail(100L, "30.00");
        final String automatic = scorer.snapshot(List.of(item));
        item.fixTeacherScore();
        assertThat(scorer.snapshot(List.of(item))).isNotEqualTo(automatic);
        assertThat(scorer.read("[{\"contentItemId\":100,\"assigned\":40,\"obtained\":30}]"))
                .singleElement().satisfies(score -> assertThat(score.teacherScoreFixed()).isFalse());
    }

    @Test
    @DisplayName("Decision del usuario 2026-10-25: actualizar por el metodo generico de HU116 no fija autoridad docente")
    void userDecision20261025GenericUpdatesKeepTheirPreviousAuthority() {
        final EvaluationItemEntity item = detail(100L, "30.00");
        item.updateManualScore(BigDecimal.ZERO);
        assertThat(item.isTeacherScoreFixed()).isFalse();
    }
}
