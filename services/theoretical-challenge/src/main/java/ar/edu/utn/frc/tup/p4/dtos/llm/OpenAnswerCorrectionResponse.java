package ar.edu.utn.frc.tup.p4.dtos.llm;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;

/**
 * HU91 (#8455): la sugerencia que responde el Tema 07 con {@code 200} ({@code llm-service.openapi.yaml}
 * 4.14.0, PR tpi-llm#287, esquema {@code OpenAnswerCorrection}).
 *
 * <p>{@code correct} es una sugerencia, nunca una nota: el profesor confirma siempre. Los campos son
 * {@code Boolean} y no {@code boolean} para distinguir uno que no vino de un {@code false}. El Tema 07
 * puede sumar campos opcionales sin avisar; los que no estan aca se ignoran.</p>
 *
 * <p>D19 (acuerdo LLM-Teoricos 2026-10-23): el camino con IA corrige con la rubrica del docente y suma
 * {@code ai_outcome}, {@code score}, {@code justification}, {@code prompt_version} y {@code model}. Todos
 * son opcionales al leer: una respuesta guardada antes de la 4.14.0 no los trae. {@code ai_outcome} es la
 * senal de que paso con la IA; un valor desconocido se trata como {@code UNAVAILABLE}
 * ({@link ar.edu.utn.frc.tup.p4.services.LlmCorrectionPort}).</p>
 *
 * <p>Los terminos, {@code suspect_answer}, la cobertura, {@code score} y {@code justification} son solo
 * para el profesor: nunca van a la vista del alumno ni a los logs.</p>
 *
 * <p>D24 (acuerdo LLM-Teoricos 2026-10-31, OpenAPI 4.36.0): con una rubrica con criterios, la IA aplicada suma
 * {@code criteria_scores}, el desglose por criterio en el orden del pedido. {@code score} ya es el total ponderado:
 * Teoricos no recalcula nada con esta lista, solo la muestra al profesor.</p>
 *
 * @param correct          si sugiere que la respuesta es correcta
 * @param needsReview      siempre {@code true} desde la 4.14.0
 * @param reviewReason     el motivo; suma {@code RUBRIC_MET}/{@code RUBRIC_NOT_MET}; uno desconocido se trata como "revisar"
 * @param correctionPath   que camino resolvio
 * @param referenceKind    de donde salio el material de referencia
 * @param coverage         la proporcion de terminos clave presentes, de 0 a 1; no viene sin material
 * @param matchedTerms     los terminos clave hallados
 * @param missingTerms     los terminos clave faltantes
 * @param suspectAnswer    si la respuesta parece traer instrucciones dirigidas a un modelo
 * @param correctorVersion la version de las reglas del corrector; el camino con IA pasa a {@code open-answer-ai-v2}
 * @param aiOutcome        D19: {@code APPLIED}, {@code NOT_APPLIED} o {@code UNAVAILABLE}; ausente en respuestas viejas
 * @param score            D19: puntaje sugerido de 0 a 1, solo con {@code APPLIED}; no es una nota
 * @param justification    D19: fundamento para el docente, solo con {@code APPLIED}; nunca al alumno ni a los logs
 * @param promptVersion    D19: trazabilidad del prompt, solo con {@code APPLIED}
 * @param model            D19: el modelo que corrigio, solo con {@code APPLIED}
 * @param criteriaScores   D24: el desglose por criterio, solo con {@code APPLIED} y una rubrica con criterios
 * @param rubricScore      Penalizaciones (4.80.0): la rubrica antes de descontar, de 0 a 1, solo con {@code APPLIED} y
 *                         penalizaciones; ahi {@code score} es el neto, {@code max(0, rubric_score - deducciones)}
 * @param penaltyScores    Penalizaciones: cuanto no se cumplio cada una y cuanto desconto, en el orden del pedido
 * @param unavailableReason 4.70.0: con {@code ai_outcome UNAVAILABLE}, el corte de politica; ausente por otra causa
 */
public record OpenAnswerCorrectionResponse(
        @JsonProperty("correct") Boolean correct,
        @JsonProperty("needs_review") Boolean needsReview,
        @JsonProperty("review_reason") String reviewReason,
        @JsonProperty("correction_path") String correctionPath,
        @JsonProperty("reference_kind") String referenceKind,
        @JsonProperty("coverage") Double coverage,
        @JsonProperty("matched_terms") List<String> matchedTerms,
        @JsonProperty("missing_terms") List<String> missingTerms,
        @JsonProperty("suspect_answer") Boolean suspectAnswer,
        @JsonProperty("corrector_version") String correctorVersion,
        @JsonProperty("ai_outcome") String aiOutcome,
        @JsonProperty("score") Double score,
        @JsonProperty("justification") String justification,
        @JsonProperty("prompt_version") String promptVersion,
        @JsonProperty("model") String model,
        @JsonProperty("criteria_scores") List<CriterionScore> criteriaScores,
        @JsonProperty("rubric_score") Double rubricScore,
        @JsonProperty("penalty_scores") List<PenaltyScore> penaltyScores,
        @JsonProperty("unavailable_reason") String unavailableReason) {

    /**
     * No expone la {@code justification} (review PR #129): el {@code toString} que genera el record la incluiria,
     * y la tarea prohibe que el fundamento llegue a un log o al mensaje de una excepcion. El resto son senales
     * tecnicas que si sirven para diagnosticar.
     *
     * @return una representacion sin el fundamento
     */
    @Override
    public String toString() {
        return "OpenAnswerCorrectionResponse[correct=" + correct + ", needsReview=" + needsReview
                + ", reviewReason=" + reviewReason + ", correctionPath=" + correctionPath
                + ", aiOutcome=" + aiOutcome + ", score=" + score + ", promptVersion=" + promptVersion
                + ", model=" + model + ", criteriaScores=" + (criteriaScores == null ? 0 : criteriaScores.size())
                + ", rubricScore=" + rubricScore + ", penaltyScores=" + (penaltyScores == null ? 0 : penaltyScores.size())
                + ", unavailableReason=" + unavailableReason + ", justification=omitida]";
    }

    /**
     * D24: el puntaje que la IA le dio a un criterio (esquema {@code OpenAnswerCriterionScore}). No es una nota.
     *
     * @param key           el criterio, como viajo en el pedido
     * @param name          su nombre visible
     * @param weight        su peso en la rubrica
     * @param score         el puntaje del criterio, de 0 a 1
     * @param justification por que; solo para el profesor, nunca al alumno ni a los logs
     */
    public record CriterionScore(
            @JsonProperty("key") String key,
            @JsonProperty("name") String name,
            @JsonProperty("weight") BigDecimal weight,
            @JsonProperty("score") Double score,
            @JsonProperty("justification") String justification) {

        /**
         * Sin el fundamento ni el nombre, que son texto del docente y de la IA.
         *
         * @return una representacion sin textos
         */
        @Override
        public String toString() {
            return "CriterionScore[weight=" + weight + ", score=" + score + ", textos=omitidos]";
        }
    }

    /**
     * Penalizaciones: cuanto no cumplio la respuesta una penalizacion y cuanto desconto (esquema
     * {@code OpenAnswerPenaltyScore}). No es una nota.
     *
     * @param key           la penalizacion, como viajo en el pedido
     * @param name          su nombre visible
     * @param weight        el porcentaje de la pregunta que descuenta si no se cumple nada
     * @param breach        cuanto no se cumplio, de 0 (cumple) a 1 (no cumple nada)
     * @param deduction     lo que desconto, como fraccion de la pregunta: {@code weight / 100 x breach}
     * @param justification por que; solo para el profesor, nunca al alumno ni a los logs
     */
    public record PenaltyScore(
            @JsonProperty("key") String key,
            @JsonProperty("name") String name,
            @JsonProperty("weight") BigDecimal weight,
            @JsonProperty("breach") Double breach,
            @JsonProperty("deduction") Double deduction,
            @JsonProperty("justification") String justification) {

        /**
         * Sin el fundamento ni el nombre, que son texto del docente y de la IA.
         *
         * @return una representacion sin textos
         */
        @Override
        public String toString() {
            return "PenaltyScore[weight=" + weight + ", breach=" + breach + ", deduction=" + deduction
                    + ", textos=omitidos]";
        }
    }
}
