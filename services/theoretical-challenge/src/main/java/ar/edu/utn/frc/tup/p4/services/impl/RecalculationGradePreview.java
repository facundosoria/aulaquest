package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemGradePreviewResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemGradePreviewResponse.StudentGrade;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.EditClassification;
import ar.edu.utn.frc.tup.p4.models.ItemVersionView;
import ar.edu.utn.frc.tup.p4.models.RevisionStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.services.GradeConsolidator;
import ar.edu.utn.frc.tup.p4.services.GradeRevisionService;
import ar.edu.utn.frc.tup.p4.services.GradingService;
import ar.edu.utn.frc.tup.p4.services.RecalculationRecorder;
import ar.edu.utn.frc.tup.p4.services.RecalculationSelection;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * D23, HU53 - Simula la misma correccion objetiva y consolidacion sin modificar entidades administradas.
 * El umbral de aprobado pertenece al Motor; si no se informa, no se clasifican cruces.
 */
@Component
@RequiredArgsConstructor
public class RecalculationGradePreview {

    /** La nota simulada se asentaria sola. */
    private static final String READY = "READY";

    /** O-6: la nota vigente es un ajuste total del profesor; el recalculo no la cambia. */
    private static final String MANUAL_TOTAL = "MANUAL_TOTAL";

    /** Contenidos vigentes que usan alguna version del item. */
    private final ContentRepository contents;
    /** Entregas vigentes. */
    private final EvaluationRepository evaluations;
    /** Puntajes vigentes. */
    private final EvaluationItemRepository details;
    /** Misma correccion de HU53. */
    private final GradingService grading;
    /** Misma normalizacion de HU53. */
    private final GradeConsolidator consolidator;
    /** O-6: de quien es la autoridad de la nota vigente. */
    private final GradeRevisionService revisions;

    /**
     * Calcula la nota candidata de cada entrega con todas las ediciones de un guardado aplicadas juntas: una
     * entrega que toca mas de una pregunta editada aparece una sola vez y con la nota que de verdad le queda.
     * @param organizationId HU112: caller organization
     * @param edits las preguntas editadas con su version propuesta, sin persistir
     * @param threshold umbral que informa el Motor, o null
     * @return conteos y notas por entrega
     */
    public ItemGradePreviewResponse estimate(final UUID organizationId, final List<Edit> edits,
                                             final BigDecimal threshold) {
        final Map<Long, ItemVersionEntity> candidates = new HashMap<>();
        final Set<Long> versions = new HashSet<>();
        final Set<UUID> contentIds = new LinkedHashSet<>();
        for (final Edit edit : edits) {
            if (edit.classification() == EditClassification.ERRATUM) {
                continue;
            }
            final ItemEntity item = edit.item();
            candidates.put(item.getId(), candidateOf(edit));
            item.getVersions().forEach(version -> versions.add(version.getId()));
            contentIds.addAll(contents.findActiveIdsUsingItemAndOrganizationId(item.getId(), organizationId));
        }
        final List<StudentGrade> rows = new ArrayList<>();
        for (final UUID contentId : contentIds) {
            rows.addAll(estimateContent(organizationId, contentId, candidates, versions));
        }
        rows.sort(Comparator.comparing(StudentGrade::deliveryId));
        return summarize(rows, threshold);
    }

    /**
     * La version propuesta de una pregunta editada, sin persistir.
     *
     * @param edit la edicion con su version propuesta
     * @return la version candidata
     */
    private ItemVersionEntity candidateOf(final Edit edit) {
        final ItemEntity item = edit.item();
        final ItemVersionView proposed = edit.proposed();
        return new ItemVersionEntity(item, item.getVersions().size() + 1, proposed.statement(), proposed.type(),
                proposed.payload().toString(), proposed.criterion().toString(), item.getCreatedAt());
    }

    /**
     * Las notas candidatas de las entregas de un contenido que tocan alguna de las preguntas editadas.
     *
     * @param organizationId organizacion propietaria del contenido
     * @param contentId el contenido a revisar
     * @param candidates la version candidata de cada pregunta editada
     * @param versions las versiones vigentes de las preguntas editadas
     * @return una nota candidata por entrega afectada, como la del recalculo real
     */
    private List<StudentGrade> estimateContent(final UUID organizationId, final UUID contentId,
                                               final Map<Long, ItemVersionEntity> candidates,
                                               final Set<Long> versions) {
        final ContentEntity content = contents.findByIdAndOrganizationIdAndDeletedAtIsNull(contentId, organizationId)
                .orElseThrow();
        final Map<Long, ContentItemEntity> questions = content.getItems().stream().filter(q -> !q.isDeleted())
                .collect(Collectors.toMap(ContentItemEntity::getId, Function.identity()));
        final List<EvaluationEntity> touched = new ArrayList<>();
        final Map<UUID, Map<Long, JsonNode>> answersOf = new HashMap<>();
        for (final EvaluationEntity evaluation : evaluations
                .findByContentIdAndOrganizationIdAndDeletedAtIsNull(contentId, organizationId)) {
            final Map<Long, JsonNode> answers = grading.savedResponses(evaluation.getAnswersSnapshot());
            if (RecalculationRecorder.eligible(evaluation) && evaluation.getGrade() != null
                    && candidates.keySet().stream()
                    .anyMatch(id -> RecalculationSelection.touches(answers.keySet(), id, versions))) {
                touched.add(evaluation);
                answersOf.put(evaluation.getId(), answers);
            }
        }
        // Una consulta para todos los detalles del contenido, no una por entrega.
        final Map<UUID, List<EvaluationItemEntity>> detailsOf = details
                .findByEvaluationIdIn(touched.stream().map(EvaluationEntity::getId).toList()).stream()
                .filter(detail -> !detail.isDeleted())
                .collect(Collectors.groupingBy(EvaluationItemEntity::getEvaluationId));
        return touched.stream()
                .map(evaluation -> estimateOne(candidates, content, evaluation, questions,
                        answersOf.get(evaluation.getId()), detailsOf.getOrDefault(evaluation.getId(), List.of())))
                .toList();
    }

    private StudentGrade estimateOne(final Map<Long, ItemVersionEntity> candidates, final ContentEntity content,
                                     final EvaluationEntity evaluation, final Map<Long, ContentItemEntity> questions,
                                     final Map<Long, JsonNode> answers, final List<EvaluationItemEntity> stored) {
        final List<EvaluationItemEntity> simulated = stored.stream()
                .map(detail -> simulatedDetail(candidates, content, evaluation, questions, answers, detail))
                .toList();
        // Bolsa de preguntas: la entrega tiene detalle solo de las que recibio; cada una ya se busca en el
        // contenido al simularla.
        if (!content.hasDrawRules() && simulated.size() != questions.size()) {
            throw new IllegalStateException("El detalle no coincide con el contenido de la entrega");
        }
        final GradeConsolidator.Consolidation result = consolidator.consolidate(simulated);
        final boolean ready = result.isCompatible() && result.isComplete();
        // O-6: sobre una nota total puesta a mano el recalculo no cambia nada, queda como conflicto.
        final String status = !result.isCompatible() ? RevisionStatus.INCOMPATIBLE
                : !result.isComplete() ? "PENDING"
                : revisions.hasManualTotalGrade(evaluation) ? MANUAL_TOTAL : READY;
        return new StudentGrade(evaluation.getDeliveryId(), evaluation.getGrade(), ready ? result.total() : null, status);
    }

    private EvaluationItemEntity simulatedDetail(final Map<Long, ItemVersionEntity> candidates,
                                                 final ContentEntity content, final EvaluationEntity evaluation,
                                                 final Map<Long, ContentItemEntity> questions,
                                                 final Map<Long, JsonNode> answers, final EvaluationItemEntity detail) {
        final ContentItemEntity question = questions.get(detail.getContentItemId());
        if (question == null) {
            throw new IllegalStateException("El detalle no coincide con el contenido de la entrega");
        }
        BigDecimal obtained = detail.getPointsObtained();
        if (!question.getItemVersion().getType().needsTeacherReview() && !detail.isTeacherScoreFixed()) {
            // CI-72: una pregunta vieja del banco no sigue la nueva clave; una copia del contenido si.
            final ItemEntity questionItem = question.getItemVersion().getItem();
            final ItemVersionEntity edited = questionItem.isCopy() ? candidates.get(questionItem.getId()) : null;
            final ItemVersionEntity key = edited != null ? edited : question.getItemVersion().gradingVersion();
            obtained = question.getPoints().multiply(grading.scoreAtVersion(content, question, key,
                    answers.getOrDefault(question.getItemVersion().getId(), MissingNode.getInstance()),
                    evaluation.getDeliveryId())).setScale(GradeConsolidator.GRADE_SCALE, RoundingMode.HALF_UP);
        }
        return new EvaluationItemEntity(evaluation.getId(), detail.getContentItemId(), question.getPoints(), obtained);
    }

    /**
     * Una pregunta editada y la version que dejaria la edicion.
     *
     * @param item           la pregunta
     * @param proposed       la version propuesta, sin persistir
     * @param classification ERRATUM o RECALCULATION
     */
    public record Edit(ItemEntity item, ItemVersionView proposed, EditClassification classification) {
    }

    /**
     * Si la nota nueva cruza el umbral de aprobado del Motor.
     *
     * @param row       la nota anterior y la nueva de una entrega
     * @param threshold el umbral de aprobado, o {@code null} si no se conoce
     * @return -1 si pasa de aprobado a desaprobado, 1 si pasa de desaprobado a aprobado, 0 si no cruza
     */
    private static int thresholdCrossing(final StudentGrade row, final BigDecimal threshold) {
        if (threshold == null) {
            return 0;
        }
        final boolean before = row.previousGrade().compareTo(threshold) >= 0;
        final boolean after = row.newGrade().compareTo(threshold) >= 0;
        return Boolean.compare(after, before);
    }

    private static ItemGradePreviewResponse summarize(final List<StudentGrade> rows, final BigDecimal threshold) {
        final List<StudentGrade> graded = rows.stream().filter(row -> READY.equals(row.status())).toList();
        final long incompatible = rows.stream()
                .filter(row -> row.newGrade() == null && RevisionStatus.INCOMPATIBLE.equals(row.status())).count();
        return new ItemGradePreviewResponse(
                countWhere(graded, row -> row.newGrade().compareTo(row.previousGrade()) > 0),
                countWhere(graded, row -> row.newGrade().compareTo(row.previousGrade()) < 0),
                countWhere(graded, row -> row.newGrade().compareTo(row.previousGrade()) == 0),
                threshold == null ? null : countWhere(graded, row -> thresholdCrossing(row, threshold) < 0),
                threshold == null ? null : countWhere(graded, row -> thresholdCrossing(row, threshold) > 0),
                (int) incompatible, countWhere(rows, row -> MANUAL_TOTAL.equals(row.status())), rows);
    }

    private static int countWhere(final List<StudentGrade> rows, final Predicate<StudentGrade> condition) {
        return (int) rows.stream().filter(condition).count();
    }
}
