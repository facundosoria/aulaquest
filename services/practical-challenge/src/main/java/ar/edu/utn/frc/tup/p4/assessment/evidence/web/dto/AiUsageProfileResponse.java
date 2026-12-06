package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Perfil de uso de IA de un intento (version {@code aiu-v1}), para el docente. Se calcula sin LLM a partir de la
 * evidencia, es formativo y no entra en la nota. Describe lo que pasó, no la intención del alumno.
 *
 * @param attemptId el intento
 * @param aiPolicy política del intento: ASSISTED, AGENT, SOCRATIC_TUTOR o NONE
 * @param profileVersion versión del cálculo
 * @param computedAt cuándo se calculó
 * @param available false cuando el intento no usó IA
 * @param indicators los indicadores medidos
 * @param patterns los patrones que se reconocieron, del más fuerte al más débil
 * @param feedback los items de feedback, el texto lo arma el front
 */
@SuppressWarnings("PMD.CommentSize")
public record AiUsageProfileResponse(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("ai_policy") String aiPolicy,
        @JsonProperty("profile_version") String profileVersion,
        @JsonProperty("computed_at") Instant computedAt,
        @JsonProperty("available") boolean available,
        @JsonProperty("indicators") Indicators indicators,
        @JsonProperty("patterns") List<Pattern> patterns,
        @JsonProperty("feedback") List<Feedback> feedback) {

    /** Copia las listas para que el valor sea inmutable. */
    public AiUsageProfileResponse {
        patterns = List.copyOf(patterns);
        feedback = List.copyOf(feedback);
    }

    /**
     * Los indicadores.
     *
     * @param promptsTotal pedidos del alumno
     * @param turnsTotal turnos del agente, o pedidos cuando no hubo turnos
     * @param beforeFirstPrompt lo que hizo antes del primer pedido
     * @param turnsWithPriorOwnActivityRatio parte de los pedidos con actividad propia en la ventana anterior
     * @param intents pedidos por intención
     * @param promptQuality calidad del texto de los pedidos
     * @param iteration iteración
     * @param ownership apropiación del código
     * @param verification verificación
     * @param limits límites
     * @param efficiency eficiencia de los turnos
     */
    public record Indicators(
            @JsonProperty("prompts_total") long promptsTotal,
            @JsonProperty("turns_total") long turnsTotal,
            @JsonProperty("before_first_prompt") BeforeFirstPrompt beforeFirstPrompt,
            @JsonProperty("turns_with_prior_own_activity_ratio") double turnsWithPriorOwnActivityRatio,
            @JsonProperty("intents") Intents intents,
            @JsonProperty("prompt_quality") PromptQuality promptQuality,
            @JsonProperty("iteration") Iteration iteration,
            @JsonProperty("ownership") Ownership ownership,
            @JsonProperty("verification") Verification verification,
            @JsonProperty("limits") Limits limits,
            @JsonProperty("efficiency") Efficiency efficiency) {
    }

    /**
     * Antes del primer pedido.
     *
     * @param minutes minutos desde el inicio del intento hasta el primer pedido
     * @param ownEdits ediciones propias antes del primer pedido
     * @param ownRuns ejecuciones propias antes del primer pedido
     */
    public record BeforeFirstPrompt(
            @JsonProperty("minutes") double minutes,
            @JsonProperty("own_edits") long ownEdits,
            @JsonProperty("own_runs") long ownRuns) {
    }

    /**
     * Pedidos por intención.
     *
     * @param asksSolution piden la solución
     * @param asksHowTo piden cómo se hace
     * @param asksExplanation piden una explicación
     * @param asksDebug piden ayuda con un error
     * @param offTopic fuera de tema
     * @param other el resto
     */
    public record Intents(
            @JsonProperty("asks_solution") long asksSolution,
            @JsonProperty("asks_how_to") long asksHowTo,
            @JsonProperty("asks_explanation") long asksExplanation,
            @JsonProperty("asks_debug") long asksDebug,
            @JsonProperty("off_topic") long offTopic,
            @JsonProperty("other") long other) {
    }

    /**
     * Calidad de los pedidos.
     *
     * @param avgChars largo promedio del texto
     * @param withErrorOrTraceRatio parte que incluye un error o una traza
     * @param withCodeReferenceRatio parte que se refiere a un archivo, una línea o un identificador
     * @param withContextRatio parte que adjunta archivos de contexto
     * @param planLikePrompts pedidos que plantean un plan
     */
    public record PromptQuality(
            @JsonProperty("avg_chars") double avgChars,
            @JsonProperty("with_error_or_trace_ratio") double withErrorOrTraceRatio,
            @JsonProperty("with_code_reference_ratio") double withCodeReferenceRatio,
            @JsonProperty("with_context_ratio") double withContextRatio,
            @JsonProperty("plan_like_prompts") long planLikePrompts) {
    }

    /**
     * Iteración.
     *
     * @param cycles secuencias respuesta, trabajo propio y nuevo pedido
     * @param reAsks pedidos que repiten el anterior
     * @param answersWithoutFollowup respuestas sin actividad propia a continuación
     */
    public record Iteration(
            @JsonProperty("cycles") long cycles,
            @JsonProperty("re_asks") long reAsks,
            @JsonProperty("answers_without_followup") long answersWithoutFollowup) {
    }

    /**
     * Apropiación.
     *
     * @param finalCodeAiSimilarity parte del código final que se parece a una respuesta de la IA, o null si no se sabe
     * @param codeOrigin líneas por origen
     * @param agentChanges qué pasó con los cambios del agente
     */
    public record Ownership(
            @JsonProperty("final_code_ai_similarity") Double finalCodeAiSimilarity,
            @JsonProperty("code_origin") AiUsageResponse.CodeOrigin codeOrigin,
            @JsonProperty("agent_changes") AgentChanges agentChanges) {
    }

    /**
     * Qué pasó con los cambios del agente.
     *
     * @param proposed propuestos
     * @param accepted aceptados tal cual
     * @param modified aceptados con cambios
     * @param rejected rechazados
     * @param reverted deshechos
     * @param editedAfter aplicados y editados después
     */
    public record AgentChanges(
            @JsonProperty("proposed") long proposed,
            @JsonProperty("accepted") long accepted,
            @JsonProperty("modified") long modified,
            @JsonProperty("rejected") long rejected,
            @JsonProperty("reverted") long reverted,
            @JsonProperty("edited_after") long editedAfter) {
    }

    /**
     * Verificación.
     *
     * @param aiChangesFollowedByOwnRunRatio parte de los cambios del agente seguida de una ejecución del alumno
     * @param testsImprovedAfterOwnEdits veces que bajaron los tests fallidos tras una edición propia
     */
    public record Verification(
            @JsonProperty("ai_changes_followed_by_own_run_ratio") double aiChangesFollowedByOwnRunRatio,
            @JsonProperty("tests_improved_after_own_edits") long testsImprovedAfterOwnEdits) {
    }

    /**
     * Límites.
     *
     * @param policyDenials negativas de la política
     * @param solutionRequests solution requests (all are counted; only blocked ones feed LIMIT_PUSHING)
     * @param guardActions respuestas que el filtro recortó
     */
    public record Limits(
            @JsonProperty("policy_denials") long policyDenials,
            @JsonProperty("solution_requests") long solutionRequests,
            @JsonProperty("guard_actions") long guardActions) {
    }

    /**
     * Eficiencia.
     *
     * @param tokensPerTurn tokens por turno
     * @param stepsPerTurn pasos por turno
     * @param turnsHitCap turnos que llegaron al tope
     */
    public record Efficiency(
            @JsonProperty("tokens_per_turn") double tokensPerTurn,
            @JsonProperty("steps_per_turn") double stepsPerTurn,
            @JsonProperty("turns_hit_cap") long turnsHitCap) {
    }

    /**
     * Un patrón reconocido.
     *
     * @param code FULL_DELEGATION, ITERATIVE_BUILDING, PLAN_FIRST, CONCEPTUAL_CONSULTATION, TRIAL_AND_ERROR o
     *             LIMIT_PUSHING
     * @param strength fuerza de 0 a 1
     * @param turnIds turnos que lo justifican
     */
    public record Pattern(
            @JsonProperty("code") String code,
            @JsonProperty("strength") double strength,
            @JsonProperty("turn_ids") List<String> turnIds) {

        /** Copia la lista para que el valor sea inmutable. */
        public Pattern {
            turnIds = List.copyOf(turnIds);
        }
    }

    /**
     * Un item de feedback.
     *
     * @param code el código del mensaje; el texto lo arma el front
     * @param kind STRENGTH, IMPROVE o NOTE
     * @param params números que el texto necesita
     * @param turnIds turnos que lo justifican
     */
    public record Feedback(
            @JsonProperty("code") String code,
            @JsonProperty("kind") String kind,
            @JsonProperty("params") Map<String, Number> params,
            @JsonProperty("turn_ids") List<String> turnIds) {

        /** Copia las colecciones para que el valor sea inmutable. */
        public Feedback {
            params = Map.copyOf(params);
            turnIds = List.copyOf(turnIds);
        }
    }
}
