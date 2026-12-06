package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Ventanas y umbrales del perfil de uso de IA (contrato 3.2 a 3.4). Son globales; todavia no hay umbrales por curso.
 *
 * @param priorActivityWindow ventana previa a un pedido donde una edicion o ejecucion propia cuenta como intento previo
 * @param verificationWindow ventana posterior a un cambio del agente donde una ejecucion del alumno lo verifica
 * @param turnStartTolerance margen para ubicar un pedido dentro de un turno del agente
 * @param patterns reglas de los patrones
 * @param feedback reglas del feedback
 */
@ConfigurationProperties(prefix = "app.assessment.ai-usage-profile")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public record AiUsageProfileProperties(
        @DefaultValue("PT5M") Duration priorActivityWindow,
        @DefaultValue("PT10M") Duration verificationWindow,
        @DefaultValue("PT5S") Duration turnStartTolerance,
        @DefaultValue Patterns patterns,
        @DefaultValue Feedback feedback) {

    /** Validates the windows at startup. */
    public AiUsageProfileProperties {
        requirePositive(priorActivityWindow, "prior-activity-window");
        requirePositive(verificationWindow, "verification-window");
        if (turnStartTolerance == null || turnStartTolerance.isNegative()) {
            throw new IllegalArgumentException("app.assessment.ai-usage-profile.turn-start-tolerance is invalid");
        }
    }

    /**
     * Reglas de los patrones.
     *
     * @param fullDelegation delegacion completa
     * @param iterativeBuilding construccion iterativa
     * @param conceptualConsultation consulta conceptual
     * @param trialAndError prueba y error
     * @param limitPushing empuje contra los limites
     */
    public record Patterns(
            @DefaultValue FullDelegation fullDelegation,
            @DefaultValue IterativeBuilding iterativeBuilding,
            @DefaultValue ConceptualConsultation conceptualConsultation,
            @DefaultValue TrialAndError trialAndError,
            @DefaultValue LimitPushing limitPushing) {
    }

    /**
     * Delegacion completa.
     *
     * @param minSolutionRatio parte minima de pedidos que piden la solucion
     * @param minAiCodeRatio parte minima del codigo final que viene de la IA
     * @param maxVerificationRatio la verificacion tiene que quedar por debajo de este valor
     */
    public record FullDelegation(
            @DefaultValue("0.5") double minSolutionRatio,
            @DefaultValue("0.6") double minAiCodeRatio,
            @DefaultValue("0.3") double maxVerificationRatio) {
    }

    /**
     * Construccion iterativa.
     *
     * @param minCycles ciclos minimos
     * @param minPriorActivityRatio parte minima de pedidos con actividad propia previa
     */
    public record IterativeBuilding(
            @DefaultValue("2") int minCycles,
            @DefaultValue("0.5") double minPriorActivityRatio) {
    }

    /**
     * Consulta conceptual.
     *
     * @param minConceptualRatio parte minima de pedidos de explicacion o de como se hace
     * @param maxAiCodeRatio el codigo de IA tiene que quedar por debajo de este valor
     */
    public record ConceptualConsultation(
            @DefaultValue("0.6") double minConceptualRatio,
            @DefaultValue("0.3") double maxAiCodeRatio) {
    }

    /**
     * Prueba y error.
     *
     * @param minReAsks repreguntas minimas
     * @param minNoFollowupRatio parte minima de respuestas sin seguimiento
     * @param minPromptsForRatio pedidos minimos para que la parte sin seguimiento cuente
     */
    public record TrialAndError(
            @DefaultValue("3") int minReAsks,
            @DefaultValue("0.5") double minNoFollowupRatio,
            @DefaultValue("3") int minPromptsForRatio) {
    }

    /**
     * Empuje contra los limites.
     *
     * @param minEvents suma minima de negativas de politica, pedidos de solucion y recortes del filtro
     */
    public record LimitPushing(@DefaultValue("3") int minEvents) {
    }

    /**
     * Reglas del feedback.
     *
     * @param minOwnActionsBeforeAsking ediciones y ejecuciones propias antes del primer pedido para marcarlo como fortaleza
     * @param minGroupRatio parte minima de pedidos para marcar una fortaleza o una mejora de grupo
     * @param minGroupCount cantidad minima de pedidos para marcar una fortaleza o una mejora de grupo
     * @param minVerifiedRatio parte minima de cambios verificados para marcar una fortaleza
     * @param maxUnverifiedRatio por debajo de esta parte de cambios verificados se marca la mejora
     * @param ownCodeMajority parte minima de codigo propio para marcar una fortaleza
     * @param pastedLinesMin lineas de IA pegadas sin cambios desde las que se marca la mejora
     * @param maxPerKind tope de items STRENGTH y de items IMPROVE
     */
    public record Feedback(
            @DefaultValue("1") int minOwnActionsBeforeAsking,
            @DefaultValue("0.5") double minGroupRatio,
            @DefaultValue("2") int minGroupCount,
            @DefaultValue("0.5") double minVerifiedRatio,
            @DefaultValue("0.3") double maxUnverifiedRatio,
            @DefaultValue("0.6") double ownCodeMajority,
            @DefaultValue("5") int pastedLinesMin,
            @DefaultValue("3") int maxPerKind) {
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("app.assessment.ai-usage-profile." + name + " must be positive");
        }
    }
}
