package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.corrections.CorrectionSuggestionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.CriterionScoreResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.PenaltyScoreResponse;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.AiOutcome;
import ar.edu.utn.frc.tup.p4.models.AiUnavailableReason;
import ar.edu.utn.frc.tup.p4.models.ReviewReason;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;

/**
 * HU91-CA2 - La sugerencia del Tema 07 como la ve el profesor en la cola. Vive aparte del servicio de la cola
 * para no engordarlo: arma el DTO desde la entrada de la cola y el detalle guardado.
 *
 * <p>Los terminos, la cobertura, {@code suspect_answer}, {@code score} y {@code justification} son solo para el
 * profesor. Un motivo desconocido se muestra como {@link ReviewReason#REVIEW} y un {@code ai_outcome} desconocido como
 * {@link AiOutcome#UNAVAILABLE}. D19 (2026-10-23): suma
 * {@code ai_outcome}, {@code score} y {@code justification}, y el puntaje sugerido es {@code score} del maximo
 * de la pregunta (D21, {@link SuggestedScore}). Desde el 2026-11-08, una {@code PARTIAL_COVERAGE} sin IA sugiere
 * {@code coverage} del maximo, por la misma {@link SuggestedScore#fraction} que usa el asiento.</p>
 *
 * <p>D24 (2026-10-31): suma {@code criteria_scores}, el desglose por criterio que guardo la sugerencia. Solo se
 * muestra: el puntaje sugerido sigue saliendo de {@code score}. Como el {@code score}, se lee solo con
 * {@code ai_outcome = APPLIED} (review PR #165); {@link SuggestionDetailWriter} ya lo guarda solo entero y valido,
 * asi que aca no se filtra ninguna entrada.</p>
 *
 * <p>Penalizaciones (2026-11-12): suma {@code rubric_score}, {@code rubric_points} y {@code penalty_scores}, con lo
 * que desconto cada regla en puntos. Solo se muestran: el puntaje sugerido sigue saliendo de {@code score}, que ya es
 * el neto que calculo el Tema 07.</p>
 *
 * <p><strong>Issue #202 (2026-11-07):</strong> con {@code ai_outcome = APPLIED} no se muestran {@code coverage},
 * {@code matched_terms} ni {@code missing_terms}. El Tema 07 los manda igual, pero salen del camino sin IA: comparan
 * la respuesta con las palabras mas repetidas del material del curso que encontro buscando por el enunciado, no con
 * la rubrica (terminos de otros temas, cobertura 0 en una respuesta que la IA dio por correcta). El contrato los
 * mandaba aunque el front no los muestra con {@code APPLIED}; se quitan para que ningun cliente los lea como
 * fundamento de la nota de la IA. Se filtran al leer y no al guardar: el detalle queda entero en la base y el filtro
 * tambien arregla las sugerencias ya guardadas. Sin {@code APPLIED} se muestran como siempre, porque ahi son el
 * fundamento de la sugerencia.</p>
 */
public final class CorrectionSuggestionView {

    /** El fundamento de la IA, en la sugerencia y en cada criterio. */
    private static final String JUSTIFICATION = "justification";

    /** El peso de un criterio o de una penalizacion. */
    private static final String WEIGHT = "weight";

    private CorrectionSuggestionView() {
    }

    /**
     * La sugerencia como la ve el profesor.
     *
     * @param mapper    el mapper de la aplicacion, para leer el detalle
     * @param entry     la entrada de la cola, o {@code null}
     * @param maxPoints lo que vale la pregunta
     * @return la sugerencia, o {@code null} si la respuesta se encolo antes de HU91
     */
    public static CorrectionSuggestionResponse of(final JsonMapper mapper, final ManualCorrectionEntity entry,
                                                  final BigDecimal maxPoints) {
        if (entry == null || entry.getSuggestionStatus() == null) {
            return null;
        }
        if (!entry.hasSuggestion()) {
            return new CorrectionSuggestionResponse(entry.getSuggestionStatus(), null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null, unavailableReason(entry, null));
        }
        final JsonNode detail = OpenAnswerTexts.read(mapper, entry.getSuggestionDetail());
        // D19/D21: con score, el puntaje sugerido es score x el puntaje de la pregunta; una parcial lexica usa la
        // cobertura; si no, el completo si es correcta y 0 si no. El docente puede poner cualquier otro valor.
        final Double score = SuggestedScore.from(detail);
        // Se manda normalizado, como el motivo: un valor que el Tema 07 sume despues llega al front como
        // UNAVAILABLE y no como un texto que el front no conoce (y que le ocultaria el respaldo de terminos).
        final AiOutcome aiOutcome = AiOutcome.ofDetail(detail);
        final boolean applied = aiOutcome == AiOutcome.APPLIED;
        final List<CriterionScoreResponse> criteriaScores = applied
                ? criteriaScores(detail.path("criteria_scores")) : List.of();
        // Penalizaciones: como el desglose por criterio, solo con APPLIED; SuggestionDetailWriter ya lo guardo entero.
        final Penalties penalties = applied ? Penalties.of(detail, maxPoints) : Penalties.NONE;
        return new CorrectionSuggestionResponse(SuggestionStatus.SUGGESTED, entry.getSuggestionCorrect(),
                SuggestedScore.points(maxPoints, SuggestedScore.fraction(detail, entry),
                        Boolean.TRUE.equals(entry.getSuggestionCorrect())),
                ReviewReason.of(entry.getSuggestionReason()),
                entry.getSuggestionSource(), entry.getSuggestionSuspect(),
                // Issue #202: con la IA aplicada, la cobertura y los terminos son del camino sin IA y no se muestran.
                applied ? null : coverage(detail),
                applied ? null : terms(detail.path("matched_terms")),
                applied ? null : terms(detail.path("missing_terms")),
                detail.path("needs_review").isBoolean() ? detail.path("needs_review").booleanValue() : null,
                detail.path("correction_path").isString() ? detail.path("correction_path").stringValue() : null,
                aiOutcome == null ? null : aiOutcome.name(),
                score,
                text(detail, JUSTIFICATION),
                criteriaScores.isEmpty() ? null : criteriaScores,
                penalties.rubricScore(), penalties.rubricPoints(), penalties.scores(),
                unavailableReason(entry, aiOutcome));
    }

    /**
     * Avisos de IA - Por que la IA no corrigio: solo sin sugerencia ({@code UNAVAILABLE}) o con la de terminos clave
     * que quedo al fallar la IA ({@code SUGGESTED} + {@code ai_outcome UNAVAILABLE}). Una respuesta que se rindio
     * antes de que se guardara el motivo se muestra como {@link AiUnavailableReason#TECHNICAL}.
     *
     * @param entry     la entrada de la cola
     * @param aiOutcome el {@code ai_outcome} de la sugerencia guardada, o {@code null} si no hay
     * @return el motivo, o {@code null} si la IA no fallo
     */
    private static AiUnavailableReason unavailableReason(final ManualCorrectionEntity entry, final AiOutcome aiOutcome) {
        final boolean aiFailed = entry.getSuggestionStatus() == SuggestionStatus.UNAVAILABLE
                || entry.hasSuggestion() && aiOutcome == AiOutcome.UNAVAILABLE;
        if (!aiFailed) {
            return null;
        }
        return entry.getSuggestionUnavailableReason() == null
                ? AiUnavailableReason.TECHNICAL : entry.getSuggestionUnavailableReason();
    }

    /**
     * D24: el desglose por criterio guardado, tal como lo valido {@link SuggestionDetailWriter}.
     *
     * @param node el {@code criteria_scores} del detalle
     * @return los puntajes en el orden guardado; vacio si no hay
     */
    private static List<CriterionScoreResponse> criteriaScores(final JsonNode node) {
        if (!node.isArray()) {
            return List.of();
        }
        return node.valueStream()
                .map(entry -> new CriterionScoreResponse(text(entry, "key"),
                        text(entry, "name"),
                        decimal(entry, WEIGHT),
                        entry.path("score").isNumber() ? entry.path("score").doubleValue() : null,
                        text(entry, JUSTIFICATION)))
                .toList();
    }

    /**
     * La cobertura guardada del camino sin IA.
     *
     * @param detail el detalle de la sugerencia
     * @return la cobertura, o {@code null} si no hay
     */
    private static Double coverage(final JsonNode detail) {
        return detail.path("coverage").isNumber() ? detail.path("coverage").doubleValue() : null;
    }

    private static Double number(final JsonNode node, final String field) {
        return node.path(field).isNumber() ? node.path(field).doubleValue() : null;
    }

    private static BigDecimal decimal(final JsonNode node, final String field) {
        return node.path(field).isNumber() ? node.path(field).decimalValue() : null;
    }

    private static String text(final JsonNode node, final String field) {
        return node.path(field).isString() ? node.path(field).stringValue() : null;
    }

    private static List<String> terms(final JsonNode node) {
        if (!node.isArray()) {
            return List.of();
        }
        return node.valueStream().filter(JsonNode::isString).map(JsonNode::stringValue).toList();
    }

    /**
     * Penalizaciones: lo que se muestra del descuento, todo nulo si no hay.
     *
     * @param rubricScore  el puntaje de la rubrica antes de descontar, de 0 a 1
     * @param rubricPoints ese puntaje en puntos de la pregunta
     * @param scores       cuanto desconto cada penalizacion
     */
    private record Penalties(Double rubricScore, BigDecimal rubricPoints, List<PenaltyScoreResponse> scores) {

        /** Sin penalizaciones, o sin la IA aplicada. */
        private static final Penalties NONE = new Penalties(null, null, null);

        /**
         * El desglose guardado, con lo que desconto cada penalizacion en puntos de la pregunta.
         *
         * @param detail    el detalle de la sugerencia
         * @param maxPoints lo que vale la pregunta
         * @return el desglose, o {@link #NONE} si no hay
         */
        private static Penalties of(final JsonNode detail, final BigDecimal maxPoints) {
            final Double rubricScore = number(detail, "rubric_score");
            final JsonNode node = detail.path("penalty_scores");
            if (rubricScore == null || !node.isArray() || node.isEmpty()) {
                return NONE;
            }
            final List<PenaltyScoreResponse> scores = node.valueStream()
                    .map(entry -> {
                        final Double deduction = number(entry, "deduction");
                        return new PenaltyScoreResponse(text(entry, "key"), text(entry, "name"), decimal(entry, WEIGHT),
                                number(entry, "breach"), deduction,
                                deduction == null ? null : SuggestedScore.points(maxPoints, deduction, false),
                                text(entry, JUSTIFICATION));
                    })
                    .toList();
            return new Penalties(rubricScore, SuggestedScore.points(maxPoints, rubricScore, false), scores);
        }
    }
}
