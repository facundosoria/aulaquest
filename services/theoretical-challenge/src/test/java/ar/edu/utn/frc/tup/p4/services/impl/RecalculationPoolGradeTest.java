package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemGradePreviewResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentDrawRuleEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.RecalculationEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.EditClassification;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ItemVersionView;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.services.GradeConsolidator;
import ar.edu.utn.frc.tup.p4.services.GradeRevisionService;
import ar.edu.utn.frc.tup.p4.services.GradingService;
import ar.edu.utn.frc.tup.p4.services.RecalculationDefinition;
import ar.edu.utn.frc.tup.p4.services.RecalculationScorer;
import ar.edu.utn.frc.tup.p4.services.RecalculationScorer.Score;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * HU53 con bolsa de sorteo: lo que el recalculo toma de una entrega que solo recibio parte de las preguntas.
 *
 * <p>La bolsa tiene tres preguntas (filas 100, 101 y 102) y el intento recibio la 100 y la 102. Cada pregunta es
 * una copia del contenido (CI-72), asi que una edicion cambia la clave con la que se corrige. El corrector
 * simulado puntua 1 con la clave de la version 2 y 0 con la de la 1; asi se ve con que clave se corrigio cada
 * pregunta, la de la simulacion y la de la ejecucion.</p>
 */
@ExtendWith(MockitoExtension.class)
class RecalculationPoolGradeTest {

    /** Lo que vale cada pregunta. */
    private static final BigDecimal FIFTY = new BigDecimal("50.00");

    private static final Instant NOW = Instant.parse("2026-11-01T00:00:00Z");

    /** Primera fila de pregunta; las otras siguen correlativas. */
    private static final long FIRST_ROW = 100L;

    /** Primer id de version vista; las otras siguen correlativas. */
    private static final long FIRST_SEEN = 10L;

    /** Id de la version 2 (la editada) de la pregunta 0. */
    private static final long EDITED_ID = 70L;

    /** Contenidos de la simulacion. */
    @Mock
    private ContentRepository contents;

    /** Entregas de la simulacion. */
    @Mock
    private EvaluationRepository evaluations;

    /** Detalles vigentes. */
    @Mock
    private EvaluationItemRepository details;

    /** Corrector compartido por la simulacion y la ejecucion. */
    @Mock
    private GradingService grading;

    /** Autoridad de la nota vigente. */
    @Mock
    private GradeRevisionService revisions;

    /** Claves congeladas del pedido. */
    @Mock
    private RecalculationDefinition definitions;

    /** Versiones inmutables. */
    @Mock
    private ItemVersionRepository versions;

    private final GradeConsolidator consolidator = new GradeConsolidator();

    private final JsonMapper mapper = JsonMapper.builder().build();

    private RecalculationGradePreview preview;

    private RecalculationScorer scorer;

    private ContentEntity content;

    private List<ItemEntity> items;

    private EvaluationEntity evaluation;

    @BeforeEach
    void setUp() {
        preview = new RecalculationGradePreview(contents, evaluations, details, grading, consolidator, revisions);
        scorer = new RecalculationScorer(definitions, contents, versions, grading, mapper);
        // La clave editada (version 2) acierta; la original (version 1) no.
        lenient().when(grading.scoreAtVersion(any(), any(), any(), any(), any())).thenAnswer(call -> {
            final ItemVersionEntity key = call.getArgument(2);
            return key.getVersionNumber() == 2 ? BigDecimal.ONE : BigDecimal.ZERO;
        });
    }

    /** Una bolsa de tres preguntas copia, con la regla 1 de dos; el modo de correccion lo fija cada test. */
    private void givenPoolContent(final CorrectionMode mode) {
        content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "prof-1", NOW);
        content.setCorrection(mode);
        final ContentDrawRuleEntity rule = content.addDrawRule(1, 2);
        items = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            final ItemEntity copy = new ItemEntity(TestOrganizations.PRIMARY, "prof-1", NOW);
            copy.setId(1L + i);
            copy.setSourceItemId(900L + i);
            final ItemVersionEntity seen = copy.addVersion("Pregunta " + i, ItemType.TRUE_FALSE, "{}", "{}", NOW);
            seen.setId(FIRST_SEEN + i);
            content.addItem(seen, i + 1, FIFTY).setId(FIRST_ROW + i);
            items.add(copy);
        }
        content.getItems().forEach(item -> item.setDrawRule(rule));
    }

    /** El intento recibio las preguntas 0 y 2, las respondio y cerro FINAL con nota 0. */
    private void givenAttemptThatDrewQuestionsZeroAndTwo() {
        evaluation = EvaluationEntity.builder().id(UUID.randomUUID()).deliveryId(UUID.randomUUID())
                .contentId(content.getId()).status(EvaluationStatus.FINAL).grade(new BigDecimal("0.00"))
                .answersSnapshot("[respuestas]").build();
        final JsonNode answer = mapper.readTree("{\"value\":true}");
        lenient().when(grading.savedResponses("[respuestas]"))
                .thenReturn(Map.of(FIRST_SEEN, answer, FIRST_SEEN + 2, answer));
        lenient().when(details.findByEvaluationIdIn(any())).thenReturn(List.of(storedDetail(0), storedDetail(2)));
        lenient().when(evaluations.findByContentIdAndOrganizationIdAndDeletedAtIsNull(content.getId(),
                TestOrganizations.PRIMARY)).thenReturn(List.of(evaluation));
        lenient().when(contents.findByIdAndOrganizationIdAndDeletedAtIsNull(content.getId(),
                TestOrganizations.PRIMARY)).thenReturn(Optional.of(content));
        lenient().when(contents.findById(content.getId())).thenReturn(Optional.of(content));
    }

    private EvaluationItemEntity storedDetail(final int question) {
        return new EvaluationItemEntity(evaluation.getId(), FIRST_ROW + question, FIFTY, BigDecimal.ZERO);
    }

    /** La simulacion de editar una pregunta: la version propuesta llega aparte, sin persistir. */
    private ItemGradePreviewResponse previewOfEditing(final int question) {
        final ItemEntity item = items.get(question);
        when(contents.findActiveIdsUsingItemAndOrganizationId(item.getId(), TestOrganizations.PRIMARY))
                .thenReturn(List.of(content.getId()));
        final ItemVersionView proposed = new ItemVersionView(ItemType.TRUE_FALSE, "Pregunta " + question,
                mapper.readTree("{}"), mapper.readTree("{}"));
        return preview.estimate(TestOrganizations.PRIMARY,
                List.of(new RecalculationGradePreview.Edit(item, proposed, EditClassification.RECALCULATION)), null);
    }

    @Test
    @DisplayName("HU53 con bolsa: editar una pregunta que el intento no recibio en el sorteo no rectifica su nota")
    void editingAQuestionTheAttemptDidNotDrawLeavesItsGradeAlone() {
        givenPoolContent(CorrectionMode.IMMEDIATE);
        givenAttemptThatDrewQuestionsZeroAndTwo();

        final ItemGradePreviewResponse response = previewOfEditing(1);

        assertThat(response.students()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(CorrectionMode.class)
    @DisplayName("HU53 con bolsa: una pregunta sorteada y respondida da la misma nota en la simulacion y en la ejecucion,"
            + " tambien en un contenido DEFERRED con intento FINAL sin abierta sorteada")
    void aDrawnAnsweredQuestionGetsTheSameGradeInSimulationAndExecution(final CorrectionMode mode) {
        givenPoolContent(mode);
        givenAttemptThatDrewQuestionsZeroAndTwo();

        final ItemGradePreviewResponse response = previewOfEditing(0);

        // La simulacion: la pregunta 0 acierta con la clave nueva y la 2 sigue fallando: 50 de 100.
        assertThat(response.students()).singleElement().satisfies(row -> {
            assertThat(row.deliveryId()).isEqualTo(evaluation.getDeliveryId());
            assertThat(row.newGrade()).isEqualByComparingTo("50.00");
        });
        // La ejecucion: la definicion congelada trae las tres preguntas y la bolsa deja las dos del intento.
        final ItemVersionEntity editedKey = items.get(0)
                .addVersion("Pregunta 0", ItemType.TRUE_FALSE, "{}", "{}", NOW);
        editedKey.setId(EDITED_ID);
        when(definitions.read("[definicion]")).thenReturn(List.of(
                new RecalculationDefinition.Question(FIRST_ROW, FIRST_SEEN, EDITED_ID, FIFTY),
                new RecalculationDefinition.Question(FIRST_ROW + 1, FIRST_SEEN + 1, FIRST_SEEN + 1, FIFTY),
                new RecalculationDefinition.Question(FIRST_ROW + 2, FIRST_SEEN + 2, FIRST_SEEN + 2, FIFTY)));
        when(versions.findAllByIdInFetchingItem(any()))
                .thenReturn(List.of(editedKey, items.get(2).getVersions().get(0)));
        final RecalculationEntity job = new RecalculationEntity();
        job.setDefinitionSnapshot("[definicion]");

        final List<Score> scores = scorer.prepare(job, evaluation, List.of(storedDetail(0), storedDetail(2)));

        final GradeConsolidator.Consolidation executed = consolidator.consolidate(scores.stream()
                .map(score -> new EvaluationItemEntity(evaluation.getId(), score.contentItemId(), score.assigned(),
                        score.obtained())).toList());
        assertThat(scores).extracting(Score::contentItemId).containsExactly(FIRST_ROW, FIRST_ROW + 2);
        assertThat(executed.total()).isEqualByComparingTo(response.students().get(0).newGrade());
    }
}
