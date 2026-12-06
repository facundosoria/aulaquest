package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.RecalculationEntity;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * HU53, CI-68/CI-70: calcula un candidato sin mutar el detalle vigente ni la autoria docente.
 * Decision del usuario 2026-10-25: tambien conserva el puntaje de una corta fijado por el profesor.
 */
@Component
@RequiredArgsConstructor
public class RecalculationScorer {

    /** Claves congeladas y huellas. */
    private final RecalculationDefinition definitions;
    /** El contenido y las versiones vistas no se sustituyen por las claves nuevas. */
    private final ContentRepository contents;
    /** Versiones inmutables de cada pedido. */
    private final ItemVersionRepository versions;
    /** Correctores compartidos con el cierre inicial. */
    private final GradingService grading;
    /** Snapshot de detalles tecnicos. */
    private final JsonMapper mapper;

    /**
     * Conserva cada componente manual, incluso si sigue pendiente.
     * @param job pedido durable
     * @param evaluation entrega bloqueada
     * @param details detalle vigente
     * @return candidato con ponderaciones del pedido
     */
    public List<Score> prepare(final RecalculationEntity job, final EvaluationEntity evaluation,
                               final List<EvaluationItemEntity> details) {
        final ContentEntity content = contents.findById(evaluation.getContentId()).filter(found -> !found.isDeleted())
                .orElseThrow(() -> new IllegalStateException("El contenido ya no esta vigente"));
        final Map<Long, ContentItemEntity> questions = content.getItems().stream().filter(question -> !question.isDeleted())
                .collect(Collectors.toMap(ContentItemEntity::getId, Function.identity()));
        final Map<Long, EvaluationItemEntity> current = details.stream()
                .collect(Collectors.toMap(EvaluationItemEntity::getContentItemId, Function.identity()));
        // Bolsa de preguntas: el detalle tiene exactamente las preguntas que recibio el intento; las demas
        // de la definicion no son de esta entrega.
        final List<RecalculationDefinition.Question> definition = definitions.read(job.getDefinitionSnapshot()).stream()
                .filter(def -> !content.hasDrawRules() || current.containsKey(def.contentItemId()))
                .toList();
        final Map<Long, ItemVersionEntity> keys = versions.findAllByIdInFetchingItem(
                        definition.stream().map(RecalculationDefinition.Question::gradingVersionId).toList())
                .stream().collect(Collectors.toMap(ItemVersionEntity::getId, Function.identity()));
        final Map<Long, JsonNode> responses = grading.savedResponses(evaluation.getAnswersSnapshot());
        if (current.size() != definition.size()) {
            throw new IllegalStateException("El detalle no coincide con el contenido del pedido");
        }
        return definition.stream().map(def -> {
            final ContentItemEntity question = questions.get(def.contentItemId());
            final EvaluationItemEntity detail = current.get(def.contentItemId());
            if (question == null || detail == null || !question.getItemVersion().getId().equals(def.seenVersionId())) {
                throw new IllegalStateException("La pregunta preparada ya no pertenece a la entrega");
            }
            // Decision del usuario 2026-10-25: la rectificacion fija esta respuesta, sin cambiar SHORT_ANSWER.
            final BigDecimal obtained = question.getItemVersion().getType().needsTeacherReview() || detail.isTeacherScoreFixed()
                    ? detail.getPointsObtained()
                    : def.points().multiply(grading.scoreAtVersion(content, question, keys.get(def.gradingVersionId()),
                            responses.getOrDefault(def.seenVersionId(), MissingNode.getInstance()), evaluation.getDeliveryId()))
                    .setScale(GradeConsolidator.GRADE_SCALE, RoundingMode.HALF_UP);
            return new Score(def.contentItemId(), def.points(), obtained, detail.isTeacherScoreFixed());
        }).toList();
    }

    /**
     * Serializa el detalle en orden estable para detectar cualquier modificacion docente.
     * @param details detalles originales
     * @return snapshot del estado, incluidos pendientes
     */
    public String snapshot(final List<EvaluationItemEntity> details) {
        return write(details.stream().sorted(Comparator.comparing(EvaluationItemEntity::getContentItemId))
                .map(item -> new Score(item.getContentItemId(), item.getPointsAssigned(), item.getPointsObtained(),
                        item.isTeacherScoreFixed())).toList());
    }

    /**
     * Serializa un candidato.
     * @param scores candidato
     * @return JSON tecnico
     */
    public String write(final List<Score> scores) {
        return mapper.writeValueAsString(scores);
    }

    /**
     * Recupera una preparacion persistida tras reiniciar.
     * @param snapshot candidato guardado
     * @return detalle preparado
     */
    public List<Score> read(final String snapshot) {
        return mapper.readValue(snapshot, new TypeReference<>() { });
    }

    /**
     * Un componente candidato; nunca contiene la identidad del alumno.
     * @param contentItemId pregunta
     * @param assigned nuevo maximo
     * @param obtained automatico o manual conservado
     * @param teacherScoreFixed decision docente que invalida una preparacion de autoridad anterior
     */
    public record Score(Long contentItemId, BigDecimal assigned, BigDecimal obtained,
                        @JsonSetter(nulls = Nulls.AS_EMPTY) boolean teacherScoreFixed) {

        /**
         * Un componente sin rectificacion docente; tambien es el valor por defecto de snapshots anteriores.
         * @param question pregunta del contenido
         * @param maximum maximo asignado
         * @param points puntaje actual
         */
        public Score(final Long question, final BigDecimal maximum, final BigDecimal points) {
            this(question, maximum, points, false);
        }
    }
}

