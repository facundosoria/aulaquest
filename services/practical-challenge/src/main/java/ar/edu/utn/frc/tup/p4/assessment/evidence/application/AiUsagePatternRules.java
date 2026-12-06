package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageProfileCalculator.PromptReading;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageProfileCalculator.Result;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiUsageProfileProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.Indicators;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.Pattern;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * Reconoce los patrones de uso de IA (contrato 3.3) con las reglas por defecto del contrato, que viven en
 * {@link AiUsageProfileProperties}. Cada patrón lleva su fuerza (0 a 1) y los turnos que lo justifican.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
class AiUsagePatternRules {

    /** Escala de un valor redondeado a dos decimales. */
    private static final double SCALE = 100.0;

    /** Fuerza de un plan planteado en el primer pedido. */
    private static final double PLAN_FIRST_STRENGTH = 1.0;

    /** Fuerza de un plan planteado en el segundo pedido. */
    private static final double PLAN_SECOND_STRENGTH = 0.6;

    /** Minimum requests for a plan followed by more requests. */
    private static final int MIN_READINGS_FOR_PLAN = 2;

    /** Signals averaged to measure full delegation. */
    private static final double FULL_DELEGATION_SIGNALS = 3.0;

    /** Umbrales de los patrones. */
    private final AiUsageProfileProperties.Patterns rules;

    /**
     * Crea el reconocedor.
     * @param profileProperties ventanas y umbrales del perfil
     */
    AiUsagePatternRules(AiUsageProfileProperties profileProperties) {
        this.rules = profileProperties.patterns();
    }

    /**
     * Reconoce los patrones de un intento.
     * @param result los indicadores y las lecturas de cada pedido
     * @return los patrones, del más fuerte al más débil
     */
    List<Pattern> recognize(Result result) {
        List<Pattern> found = new ArrayList<>();
        add(found, fullDelegation(result));
        add(found, iterativeBuilding(result));
        add(found, planFirst(result));
        add(found, conceptualConsultation(result));
        add(found, trialAndError(result));
        add(found, limitPushing(result));
        found.sort(Comparator.comparingDouble(Pattern::strength).reversed());
        return found;
    }

    private static void add(List<Pattern> found, Pattern pattern) {
        if (pattern != null) {
            found.add(pattern);
        }
    }

    private Pattern fullDelegation(Result result) {
        Indicators indicators = result.indicators();
        double asks = AiUsageProfileCalculator.ratio(indicators.intents().asksSolution(), indicators.promptsTotal());
        double verification = indicators.verification().aiChangesFollowedByOwnRunRatio();
        AiUsageProfileProperties.FullDelegation limits = rules.fullDelegation();
        if (asks < limits.minSolutionRatio() || result.aiCodeRatio() < limits.minAiCodeRatio()
                || verification >= limits.maxVerificationRatio()) {
            return null;
        }
        return pattern("FULL_DELEGATION", (asks + result.aiCodeRatio() + 1 - verification) / FULL_DELEGATION_SIGNALS,
                turns(result, reading -> "asks_solution".equals(reading.intent())));
    }

    private Pattern iterativeBuilding(Result result) {
        Indicators indicators = result.indicators();
        double prior = indicators.turnsWithPriorOwnActivityRatio();
        long reworked = indicators.ownership().agentChanges().editedAfter()
                + indicators.ownership().agentChanges().modified();
        AiUsageProfileProperties.IterativeBuilding limits = rules.iterativeBuilding();
        if (indicators.iteration().cycles() < limits.minCycles() || prior < limits.minPriorActivityRatio()
                || (reworked < 1 && indicators.verification().testsImprovedAfterOwnEdits() < 1)) {
            return null;
        }
        double cycles = Math.min(1.0, indicators.iteration().cycles() / (2.0 * limits.minCycles()));
        return pattern("ITERATIVE_BUILDING", (cycles + prior) / 2, turns(result, PromptReading::endsCycle));
    }

    // El primer pedido, o el segundo, plantea un plan y después siguen más pedidos.
    private Pattern planFirst(Result result) {
        List<PromptReading> readings = result.readings();
        if (readings.size() < MIN_READINGS_FOR_PLAN) {
            return null;
        }
        boolean first = readings.get(0).planLike();
        boolean second = readings.get(1).planLike();
        if (!first && !second) {
            return null;
        }
        PromptReading chosen = first ? readings.get(0) : readings.get(1);
        String turnId = chosen.prompt().turnId();
        return pattern("PLAN_FIRST", first ? PLAN_FIRST_STRENGTH : PLAN_SECOND_STRENGTH,
                turnId == null ? List.of() : List.of(turnId));
    }

    private Pattern conceptualConsultation(Result result) {
        Indicators indicators = result.indicators();
        double conceptual = AiUsageProfileCalculator.ratio(
                indicators.intents().asksExplanation() + indicators.intents().asksHowTo(), indicators.promptsTotal());
        AiUsageProfileProperties.ConceptualConsultation limits = rules.conceptualConsultation();
        if (conceptual < limits.minConceptualRatio() || result.aiCodeRatio() >= limits.maxAiCodeRatio()) {
            return null;
        }
        return pattern("CONCEPTUAL_CONSULTATION", conceptual, turns(result,
                reading -> "asks_explanation".equals(reading.intent()) || "asks_how_to".equals(reading.intent())));
    }

    private Pattern trialAndError(Result result) {
        Indicators indicators = result.indicators();
        AiUsageProfileProperties.TrialAndError limits = rules.trialAndError();
        double noFollowup = AiUsageProfileCalculator.ratio(indicators.iteration().answersWithoutFollowup(),
                indicators.promptsTotal());
        boolean repeated = indicators.iteration().reAsks() >= limits.minReAsks();
        boolean ignored = indicators.promptsTotal() >= limits.minPromptsForRatio()
                && noFollowup >= limits.minNoFollowupRatio();
        if (!repeated && !ignored) {
            return null;
        }
        double fromRepeats = Math.min(1.0, indicators.iteration().reAsks() / (2.0 * limits.minReAsks()));
        return pattern("TRIAL_AND_ERROR", Math.max(repeated ? fromRepeats : 0, ignored ? noFollowup : 0),
                turns(result, PromptReading::withoutFollowup));
    }

    private Pattern limitPushing(Result result) {
        long events = result.blockedEvents();
        int minimum = rules.limitPushing().minEvents();
        if (events < minimum) {
            return null;
        }
        return pattern("LIMIT_PUSHING", Math.min(1.0, events / (2.0 * minimum)),
                turns(result, reading -> "asks_solution".equals(reading.intent())));
    }

    private static List<String> turns(Result result, Predicate<PromptReading> test) {
        return result.readings().stream().filter(test).map(reading -> reading.prompt().turnId())
                .filter(java.util.Objects::nonNull).distinct().toList();
    }

    private static Pattern pattern(String code, double strength, List<String> turnIds) {
        double bounded = Math.max(0, Math.min(1.0, strength));
        return new Pattern(code, Math.round(bounded * SCALE) / SCALE, turnIds);
    }
}
