package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageProfileCalculator.PromptReading;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageProfileCalculator.Result;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiUsageProfileProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.AgentChanges;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.Feedback;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.Indicators;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.Pattern;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Arma los items de feedback del perfil (contrato 3.4). Cada item lleva un código, su tipo y los números que el texto
 * necesita; el texto lo arma el front. Como máximo hay tres fortalezas y tres cosas a mejorar, las más relevantes.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods"})
class AiUsageFeedbackRules {

    /** Tipo de una fortaleza. */
    static final String STRENGTH_KIND = "STRENGTH";

    /** Tipo de una cosa a mejorar. */
    static final String IMPROVE = "IMPROVE";

    /** Tipo de una nota. */
    static final String NOTE = "NOTE";

    /** Minimum number of cases needed for a signal. */
    private static final long MIN_COUNT = 1;

    /** Minimum number of iteration cycles needed for a signal. */
    private static final long MIN_CYCLES = 2;

    /** Parámetro con una cantidad. */
    private static final String COUNT_PARAM = "count";

    /** Parámetro con el total sobre el que se cuenta. */
    private static final String TOTAL = "total";

    /** Escala de un porcentaje entero. */
    private static final double PERCENT = 100.0;

    /** Own actions before asking needed for maximum strength weight. */
    private static final double OWN_ACTIONS_FOR_FULL_STRENGTH = 5.0;

    /** Iteration cycles needed for maximum strength weight. */
    private static final double CYCLES_FOR_FULL_STRENGTH = 4.0;

    /** Unchanged pasted lines needed for maximum improvement weight. */
    private static final double PASTED_LINES_FOR_FULL_STRENGTH = 20.0;

    /** Weight of planning first. */
    private static final double PLANNED_FIRST_WEIGHT = 0.6;

    /** Additional weight for requesting the full solution. */
    private static final double ASKS_SOLUTION_BONUS = 0.2;

    /** Weight for asking without trying first. */
    private static final double NO_ATTEMPT_WEIGHT = 0.5;

    /** Weight for hitting limits. */
    private static final double HIT_LIMITS_WEIGHT = 0.4;

    /** Weight for repeating a question. */
    private static final double REPEATED_QUESTION_WEIGHT = 0.5;

    /** Umbrales del feedback. */
    private final AiUsageProfileProperties.Feedback rules;

    /** Umbral de empuje contra los límites, que el feedback comparte con el patrón. */
    private final int limitEvents;

    /**
     * Crea el armador.
     * @param profileProperties ventanas y umbrales del perfil
     */
    AiUsageFeedbackRules(AiUsageProfileProperties profileProperties) {
        this.rules = profileProperties.feedback();
        this.limitEvents = profileProperties.patterns().limitPushing().minEvents();
    }

    /**
     * Un item candidato, con su relevancia para ordenar.
     *
     * @param kind STRENGTH o IMPROVE
     * @param code el código del mensaje
     * @param params números que el texto necesita
     * @param turnIds turnos que lo justifican
     * @param relevance de 0 a 1; a mayor valor, más arriba
     */
    private record Candidate(String kind, String code, Map<String, Number> params, List<String> turnIds,
            double relevance) {
    }

    /**
     * El feedback de un intento sin IA.
     * @return una sola nota
     */
    List<Feedback> noAiUsed() {
        return List.of(new Feedback("NO_AI_USED", NOTE, Map.of(), List.of()));
    }

    /**
     * Arma el feedback de un intento con IA.
     * @param result los indicadores y las lecturas de cada pedido
     * @param patterns los patrones reconocidos
     * @return fortalezas y cosas a mejorar, con los topes del contrato
     */
    List<Feedback> build(Result result, List<Pattern> patterns) {
        List<Candidate> candidates = new ArrayList<>();
        candidates.addAll(strengths(result, patterns));
        candidates.addAll(improvements(result));
        List<Feedback> feedback = new ArrayList<>();
        feedback.addAll(top(candidates, STRENGTH_KIND));
        feedback.addAll(top(candidates, IMPROVE));
        return feedback;
    }

    private List<Feedback> top(List<Candidate> candidates, String kind) {
        return candidates.stream().filter(candidate -> kind.equals(candidate.kind()))
                .sorted(Comparator.comparingDouble(Candidate::relevance).reversed()).limit(rules.maxPerKind())
                .map(candidate -> new Feedback(candidate.code(), kind, candidate.params(), candidate.turnIds()))
                .toList();
    }

    private List<Candidate> strengths(Result result, List<Pattern> patterns) {
        Indicators indicators = result.indicators();
        List<Candidate> found = new ArrayList<>();
        long ownActions = indicators.beforeFirstPrompt().ownEdits() + indicators.beforeFirstPrompt().ownRuns();
        if (ownActions >= rules.minOwnActionsBeforeAsking()) {
            found.add(strength("TRIED_BEFORE_ASKING", params("minutes", indicators.beforeFirstPrompt().minutes(),
                    "actions", ownActions), List.of(), Math.min(1.0, ownActions / OWN_ACTIONS_FOR_FULL_STRENGTH)));
        }
        long conceptual = indicators.intents().asksExplanation() + indicators.intents().asksHowTo();
        if (group(conceptual, indicators.promptsTotal())) {
            found.add(strength("ASKED_FOR_EXPLANATIONS", params(COUNT_PARAM, conceptual, TOTAL, indicators.promptsTotal()),
                    turns(result, reading -> "asks_explanation".equals(reading.intent())
                            || "asks_how_to".equals(reading.intent())),
                    AiUsageProfileCalculator.ratio(conceptual, indicators.promptsTotal())));
        }
        long withContext = count(result, PromptReading::hasContext);
        if (group(withContext, indicators.promptsTotal())) {
            found.add(strength("GAVE_CONTEXT", params(COUNT_PARAM, withContext, TOTAL, indicators.promptsTotal()),
                    turns(result, PromptReading::hasContext),
                    AiUsageProfileCalculator.ratio(withContext, indicators.promptsTotal())));
        }
        found.addAll(agentStrengths(result, patterns));
        return found;
    }

    private List<Candidate> agentStrengths(Result result, List<Pattern> patterns) {
        Indicators indicators = result.indicators();
        AgentChanges changes = indicators.ownership().agentChanges();
        List<Candidate> found = new ArrayList<>();
        long reviewed = changes.modified() + changes.rejected() + changes.editedAfter();
        if (reviewed >= MIN_COUNT) {
            found.add(strength("REVIEWED_AGENT_CHANGES", params(COUNT_PARAM, reviewed, TOTAL, changes.proposed()),
                    List.of(), AiUsageProfileCalculator.ratio(reviewed, changes.proposed())));
        }
        double verification = indicators.verification().aiChangesFollowedByOwnRunRatio();
        if (result.keptChanges() >= MIN_COUNT && verification >= rules.minVerifiedRatio()) {
            found.add(strength("VERIFIED_AI_CHANGES", params(COUNT_PARAM, result.verifiedChanges(), TOTAL,
                    result.keptChanges()), List.of(), verification));
        }
        if (indicators.iteration().cycles() >= MIN_CYCLES) {
            found.add(strength("ITERATED_WITH_OWN_WORK", params("cycles", indicators.iteration().cycles()),
                    turns(result, PromptReading::endsCycle),
                    Math.min(1.0, indicators.iteration().cycles() / CYCLES_FOR_FULL_STRENGTH)));
        }
        if (patterns.stream().anyMatch(pattern -> "PLAN_FIRST".equals(pattern.code()))) {
            found.add(strength("PLANNED_FIRST", params(COUNT_PARAM, indicators.promptQuality().planLikePrompts()),
                    patterns.stream().filter(pattern -> "PLAN_FIRST".equals(pattern.code())).findFirst()
                            .orElseThrow().turnIds(), PLANNED_FIRST_WEIGHT));
        }
        found.addAll(ownCode(result));
        return found;
    }

    private List<Candidate> ownCode(Result result) {
        var origin = result.indicators().ownership().codeOrigin();
        long total = AiUsageProfileCalculator.totalLines(new ar.edu.utn.frc.tup.p4.assessment.evidence.domain
                .CodeOriginBreakdown(origin.humanLines(), origin.agentAppliedLines(),
                        origin.agentAppliedThenEditedLines(), origin.aiPastedLines(), origin.unknownLines()));
        double own = AiUsageProfileCalculator.ratio(origin.humanLines(), total);
        if (total > 0 && own >= rules.ownCodeMajority()) {
            return List.of(strength("OWN_CODE_MAJORITY", params("percent", Math.round(own * PERCENT)), List.of(),
                    own));
        }
        return List.of();
    }

    private List<Candidate> improvements(Result result) {
        Indicators indicators = result.indicators();
        List<Candidate> found = new ArrayList<>();
        long asks = indicators.intents().asksSolution();
        double asksRatio = AiUsageProfileCalculator.ratio(asks, indicators.promptsTotal());
        if (asks >= rules.minGroupCount() && asksRatio >= rules.minGroupRatio()) {
            found.add(improvement("ASKED_FOR_FULL_SOLUTION", params(COUNT_PARAM, asks, TOTAL, indicators.promptsTotal()),
                    turns(result, reading -> "asks_solution".equals(reading.intent())), asksRatio + ASKS_SOLUTION_BONUS));
        }
        long ownActions = indicators.beforeFirstPrompt().ownEdits() + indicators.beforeFirstPrompt().ownRuns();
        if (ownActions == 0) {
            found.add(improvement("NO_ATTEMPT_BEFORE_ASKING", params("minutes",
                    indicators.beforeFirstPrompt().minutes()), List.of(), NO_ATTEMPT_WEIGHT));
        }
        found.addAll(agentImprovements(result));
        found.addAll(promptImprovements(result));
        return found;
    }

    private List<Candidate> agentImprovements(Result result) {
        Indicators indicators = result.indicators();
        List<Candidate> found = new ArrayList<>();
        double verification = indicators.verification().aiChangesFollowedByOwnRunRatio();
        if (result.keptChanges() >= MIN_COUNT && verification < rules.maxUnverifiedRatio()) {
            found.add(improvement("ACCEPTED_WITHOUT_VERIFYING", params(COUNT_PARAM,
                    result.keptChanges() - result.verifiedChanges(), TOTAL, result.keptChanges()), List.of(),
                    1.0 - verification));
        }
        long pasted = indicators.ownership().codeOrigin().aiPastedLines();
        if (pasted >= rules.pastedLinesMin()) {
            found.add(improvement("PASTED_AI_CODE_UNCHANGED", params("lines", pasted), List.of(),
                    Math.min(1.0, pasted / PASTED_LINES_FOR_FULL_STRENGTH)));
        }
        long limitEventsSeen = result.blockedEvents();
        if (limitEventsSeen >= limitEvents) {
            found.add(improvement("HIT_LIMITS", params(COUNT_PARAM, limitEventsSeen), List.of(), HIT_LIMITS_WEIGHT));
        }
        return found;
    }

    private List<Candidate> promptImprovements(Result result) {
        Indicators indicators = result.indicators();
        List<Candidate> found = new ArrayList<>();
        long withoutContext = count(result, reading -> !reading.hasContext());
        if (group(withoutContext, indicators.promptsTotal())) {
            found.add(improvement("PROMPTS_WITHOUT_CONTEXT", params(COUNT_PARAM, withoutContext, TOTAL,
                    indicators.promptsTotal()), turns(result, reading -> !reading.hasContext()),
                    AiUsageProfileCalculator.ratio(withoutContext, indicators.promptsTotal())));
        }
        if (indicators.iteration().reAsks() >= rules.minGroupCount()) {
            found.add(improvement("REPEATED_SAME_QUESTION", params(COUNT_PARAM, indicators.iteration().reAsks()),
                    List.of(), REPEATED_QUESTION_WEIGHT));
        }
        long unused = indicators.iteration().answersWithoutFollowup();
        if (group(unused, indicators.promptsTotal())) {
            found.add(improvement("ANSWERS_NOT_USED", params(COUNT_PARAM, unused), turns(result,
                    PromptReading::withoutFollowup), AiUsageProfileCalculator.ratio(unused,
                            indicators.promptsTotal())));
        }
        return found;
    }

    // Un grupo de pedidos cuenta cuando son suficientes y alcanzan la parte mínima del total.
    private boolean group(long part, long total) {
        return part >= rules.minGroupCount() && AiUsageProfileCalculator.ratio(part, total) >= rules.minGroupRatio();
    }

    private static long count(Result result, Predicate<PromptReading> test) {
        return result.readings().stream().filter(test).count();
    }

    private static List<String> turns(Result result, Predicate<PromptReading> test) {
        return result.readings().stream().filter(test).map(reading -> reading.prompt().turnId())
                .filter(java.util.Objects::nonNull).distinct().toList();
    }

    private static Map<String, Number> params(Object... pairs) {
        Map<String, Number> params = new LinkedHashMap<>();
        for (int index = 0; index + 1 < pairs.length; index += 2) {
            params.put((String) pairs[index], (Number) pairs[index + 1]);
        }
        return params;
    }

    private static Candidate strength(String code, Map<String, Number> params, List<String> turnIds,
            double relevance) {
        return new Candidate(STRENGTH_KIND, code, params, turnIds, relevance);
    }

    private static Candidate improvement(String code, Map<String, Number> params, List<String> turnIds,
            double relevance) {
        return new Candidate(IMPROVE, code, params, turnIds, relevance);
    }
}
