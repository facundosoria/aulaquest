package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionResponse.CriterionScore;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionResponse.PenaltyScore;
import ar.edu.utn.frc.tup.p4.models.AiOutcome;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.function.Predicate;

/**
 * HU91 - Arma el detalle que acompana a la sugerencia del Tema 07 y que solo ve el profesor, con las claves en
 * snake_case como el resto del JSON libre (AGENTS 6.6).
 *
 * <p>D19 (acuerdo LLM-Teoricos 2026-10-23): suma lo del camino con IA por rubrica ({@code ai_outcome},
 * {@code score}, {@code justification}, {@code prompt_version}, {@code model}), solo cuando viene. El
 * {@code justification} se guarda en la base para el profesor pero nunca se loguea. Vive aparte del servicio de
 * sugerencias para no engordarlo.</p>
 *
 * <p>D24 (2026-10-31): con una rubrica con criterios suma {@code criteria_scores}, el desglose por criterio, en el
 * orden en que vino. Sus fundamentos tambien son solo para el profesor.</p>
 *
 * <p><strong>Regla (review PR #165):</strong> el desglose se guarda solo con {@code ai_outcome = APPLIED}, igual que
 * {@link SuggestedScore#from} con el {@code score}, y es <em>todo o nada</em>: si alguna entrada no cumple
 * {@code OpenAnswerCriterionScore} (4.36.0: {@code key}, {@code name}, {@code weight}, {@code score} y
 * {@code justification} obligatorios, {@code score} de 0 a 1 y {@code justification} de hasta
 * {@value #MAX_JUSTIFICATION_LENGTH} code points), no se guarda ninguna. El docente confirma la nota mirando el
 * desglose: es mejor no mostrarlo que mostrar uno parcial o fuera de rango. El descarte se loguea sin textos.</p>
 *
 * <p>Penalizaciones (OpenAPI 4.80.0, 2026-11-12): con penalizaciones suma {@code rubric_score} (el puntaje antes de
 * descontar) y {@code penalty_scores}, con la misma regla todo o nada ({@code OpenAnswerPenaltyScore}: {@code breach}
 * y {@code deduction} de 0 a 1). El {@code score} guardado ya es el neto y sigue siendo el unico que pone puntaje.</p>
 */
@Slf4j
public final class SuggestionDetailWriter {

    /**
     * El largo maximo de {@code justification} por criterio en {@code OpenAnswerCriterionScore} (4.36.0). Se cuenta
     * en code points, como el {@code maxLength} de JSON Schema (review PR #165 I3): un emoji cuenta uno.
     */
    static final int MAX_JUSTIFICATION_LENGTH = 1000;

    private SuggestionDetailWriter() {
    }

    /**
     * El detalle de la sugerencia como JSON.
     *
     * @param mapper el mapper de la aplicacion
     * @param answer lo que respondio el Tema 07
     * @return el detalle como texto JSON
     */
    public static String toJson(final JsonMapper mapper, final OpenAnswerCorrectionResponse answer) {
        final ObjectNode detail = mapper.createObjectNode();
        if (answer.coverage() != null) {
            detail.put("coverage", answer.coverage());
        }
        detail.putPOJO("matched_terms", answer.matchedTerms() == null ? List.of() : answer.matchedTerms());
        detail.putPOJO("missing_terms", answer.missingTerms() == null ? List.of() : answer.missingTerms());
        detail.put("reference_kind", answer.referenceKind());
        detail.put("correction_path", answer.correctionPath());
        // H02: se guarda para quien decida promover sin profesor. Desde la 4.14.0 el contrato manda siempre
        // needs_review true (el juez seguro con needs_review false quedo apagado), asi el docente confirma todo.
        if (answer.needsReview() != null) {
            detail.put("needs_review", answer.needsReview());
        }
        detail.put("corrector_version", answer.correctorVersion());
        // D19: lo del camino con IA por rubrica, solo cuando viene (APPLIED). El fundamento se guarda en la base
        // para el profesor pero nunca se loguea (regla "No hacer" de la tarea).
        if (answer.aiOutcome() != null) {
            detail.put("ai_outcome", answer.aiOutcome());
        }
        if (answer.score() != null) {
            detail.put("score", answer.score());
        }
        if (answer.justification() != null) {
            detail.put("justification", answer.justification());
        }
        if (answer.promptVersion() != null) {
            detail.put("prompt_version", answer.promptVersion());
        }
        if (answer.model() != null) {
            detail.put("model", answer.model());
        }
        if (keepsCriteriaScores(answer)) {
            detail.set("criteria_scores", criteriaScores(mapper, answer.criteriaScores()));
        }
        // Penalizaciones: score ya es el neto; rubric_score y el desglose solo explican el descuento al docente.
        if (keepsPenaltyScores(answer)) {
            detail.put("rubric_score", answer.rubricScore());
            detail.set("penalty_scores", penaltyScores(mapper, answer.penaltyScores()));
        }
        return mapper.writeValueAsString(detail);
    }

    /**
     * D24 (review PR #165): si el desglose por criterio se guarda. Solo con {@code APPLIED} y con todas las entradas
     * validas.
     *
     * @param answer lo que respondio el Tema 07
     * @return {@code true} si hay desglose y se puede mostrar entero
     */
    private static boolean keepsCriteriaScores(final OpenAnswerCorrectionResponse answer) {
        return keeps(answer.criteriaScores(), answer.aiOutcome(), SuggestionDetailWriter::followsTheContract,
                new Breakdown("el desglose por criterio", "OpenAnswerCriterionScore", "criterios"));
    }

    /**
     * Penalizaciones: si el desglose de penalizaciones se guarda, con la misma regla todo o nada que el de criterios.
     * Ademas exige {@code rubric_score} de 0 a 1: sin el, el docente no puede ver de donde sale el neto.
     *
     * @param answer lo que respondio el Tema 07
     * @return {@code true} si hay desglose y se puede mostrar entero
     */
    private static boolean keepsPenaltyScores(final OpenAnswerCorrectionResponse answer) {
        final Breakdown penalties = new Breakdown("el desglose de penalizaciones", "OpenAnswerPenaltyScore",
                "penalizaciones");
        if (!keeps(answer.penaltyScores(), answer.aiOutcome(), SuggestionDetailWriter::followsTheContract, penalties)) {
            return false;
        }
        if (!isFraction(answer.rubricScore())) {
            log.warn("Se descarta {}: llego sin rubric_score de 0 a 1 ({} {})", penalties.what(),
                    answer.penaltyScores().size(), penalties.unit());
            return false;
        }
        return true;
    }

    /**
     * La regla comun de los desgloses (review PR #165): hay entradas, la IA corrigio ({@code APPLIED}) y todas
     * cumplen el contrato. Si no, no se guarda ninguna, y el descarte se loguea sin textos.
     *
     * @param scores    las entradas que vinieron, o {@code null}
     * @param aiOutcome el {@code ai_outcome} de la respuesta
     * @param valid     si una entrada cumple el contrato
     * @param breakdown como se nombra en el log
     * @param <T>       el tipo de entrada
     * @return {@code true} si se guarda entero
     */
    private static <T> boolean keeps(final List<T> scores, final String aiOutcome, final Predicate<T> valid,
                                     final Breakdown breakdown) {
        if (scores == null || scores.isEmpty()) {
            return false;
        }
        if (AiOutcome.of(aiOutcome) != AiOutcome.APPLIED) {
            log.warn("Se descarta {}: llego sin ai_outcome APPLIED ({} {})", breakdown.what(), scores.size(),
                    breakdown.unit());
            return false;
        }
        if (!scores.stream().allMatch(valid)) {
            log.warn("Se descarta {}: una entrada no cumple {} ({} {})", breakdown.what(), breakdown.schema(),
                    scores.size(), breakdown.unit());
            return false;
        }
        return true;
    }

    private static boolean followsTheContract(final CriterionScore score) {
        return score != null
                && score.key() != null
                && score.name() != null
                && score.weight() != null
                && isFraction(score.score())
                && fits(score.justification());
    }

    private static boolean followsTheContract(final PenaltyScore score) {
        return score != null
                && score.key() != null
                && score.name() != null
                && score.weight() != null
                && isFraction(score.breach())
                && isFraction(score.deduction())
                && fits(score.justification());
    }

    private static boolean isFraction(final Double value) {
        return value != null && value >= 0 && value <= 1;
    }

    private static boolean fits(final String justification) {
        return justification != null
                && justification.codePointCount(0, justification.length()) <= MAX_JUSTIFICATION_LENGTH;
    }

    private static ArrayNode penaltyScores(final JsonMapper mapper, final List<PenaltyScore> scores) {
        final ArrayNode array = mapper.createArrayNode();
        for (final PenaltyScore score : scores) {
            final ObjectNode node = array.addObject();
            node.put("key", score.key());
            node.put("name", score.name());
            node.put("weight", score.weight());
            node.put("breach", score.breach());
            node.put("deduction", score.deduction());
            node.put("justification", score.justification());
        }
        return array;
    }

    private static ArrayNode criteriaScores(final JsonMapper mapper, final List<CriterionScore> scores) {
        final ArrayNode array = mapper.createArrayNode();
        for (final CriterionScore score : scores) {
            final ObjectNode node = array.addObject();
            node.put("key", score.key());
            node.put("name", score.name());
            node.put("weight", score.weight());
            node.put("score", score.score());
            node.put("justification", score.justification());
        }
        return array;
    }

    /**
     * Como se nombra un desglose en el log, sin textos.
     *
     * @param what   que se descarta
     * @param schema el esquema del contrato que no cumple
     * @param unit   como se cuentan sus entradas
     */
    private record Breakdown(String what, String schema, String unit) {
    }
}
