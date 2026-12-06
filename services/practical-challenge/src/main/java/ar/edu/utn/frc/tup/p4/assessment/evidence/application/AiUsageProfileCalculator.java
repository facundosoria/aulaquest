package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.ProfileEvidence.Prompt;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.ProfileEvidence.Work;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.CodeOriginBreakdown;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiUsageProfileProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.AgentChanges;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.BeforeFirstPrompt;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.Efficiency;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.Indicators;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.Intents;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.Iteration;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.Limits;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.Ownership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.PromptQuality;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.Verification;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageResponse;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Calcula los indicadores del perfil de uso de IA (contrato 3.2) como función pura de la evidencia del intento. No
 * mira nada fuera de {@link ProfileEvidence} y no cambia ninguna nota.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.GodClass"})
class AiUsageProfileCalculator {

    /** Intenciones que llm y el clasificador local pueden devolver; cualquier otra cuenta como {@code other}. */
    private static final Set<String> KNOWN_INTENTS = Set.of("asks_solution", "asks_how_to", "asks_explanation",
            "asks_debug", "off_topic", "other");

    /** Un error, una traza o una falla de test en el texto del pedido. */
    private static final Pattern ERROR_OR_TRACE = Pattern.compile(
            "(?i)exception|error|\\bfailed\\b|\\bat\\s+[\\w.$<>]+\\([\\w.$]+:\\d+\\)|\\bexpected\\b.{0,80}\\bbut\\b");

    /** Un archivo, una línea o un identificador entre backticks. */
    private static final Pattern CODE_REFERENCE = Pattern.compile(
            "(?i)\\b[\\w-]+\\.(?:java|ts|tsx|js|py|kt|cs|cpp|c|h|html|css|sql|xml|json|md|go|rs)\\b"
                    + "|\\bl[ií]neas?\\s*\\d+|\\bline\\s*\\d+|`[^`\\s][^`]*`");

    /** Un renglón numerado o con viñeta. */
    private static final Pattern LIST_LINE = Pattern.compile("(?m)^\\s*(?:\\d+[.)]|[-*\\u2022])\\s+\\S");

    /** Palabras de quien plantea un plan. */
    private static final Pattern PLAN_WORDS = Pattern.compile("(?i)\\b(?:primero|despu[eé]s|plan|paso|first|step)\\b");

    /** Líneas de lista que hacen falta para que un pedido sea un plan. */
    private static final int PLAN_LIST_LINES = 2;

    /** Escala de un cociente redondeado a dos decimales. */
    private static final double SCALE = 100.0;

    /** Escala de un valor redondeado a un decimal. */
    private static final double TENTH = 10.0;

    /** Milisegundos de un minuto. */
    private static final double MINUTE_MILLIS = 60_000.0;

    /** Ventanas del perfil. */
    private final AiUsageProfileProperties properties;

    /** Ventana de seguimiento que ya usa la lectura de uso. */
    private final AiEvidenceProperties evidenceProperties;

    /**
     * Crea el calculador.
     * @param profileProperties ventanas del perfil
     * @param aiEvidenceProperties ventanas de la lectura de uso
     */
    AiUsageProfileCalculator(AiUsageProfileProperties profileProperties, AiEvidenceProperties aiEvidenceProperties) {
        this.properties = profileProperties;
        this.evidenceProperties = aiEvidenceProperties;
    }

    /**
     * Lo que se mide de un pedido.
     *
     * @param prompt el pedido
     * @param intent la intención normalizada
     * @param errorOrTrace si incluye un error o una traza
     * @param codeReference si se refiere a un archivo, una línea o un identificador
     * @param planLike si plantea un plan
     * @param priorActivity si hubo trabajo propio en la ventana anterior
     * @param withoutFollowup si no hubo trabajo propio a continuación
     * @param endsCycle si cierra un ciclo respuesta, trabajo propio y nuevo pedido
     */
    record PromptReading(Prompt prompt, String intent, boolean errorOrTrace, boolean codeReference,
            boolean planLike, boolean priorActivity, boolean withoutFollowup, boolean endsCycle) {

        /**
         * Si el pedido aporta contexto: archivos adjuntos, una referencia al código o el texto de un error.
         * @return true si el pedido da contexto
         */
        boolean hasContext() {
            return prompt.hasContext() || codeReference || errorOrTrace;
        }
    }

    /**
     * El resultado del cálculo: los indicadores y lo que hace falta para los patrones y el feedback.
     *
     * @param indicators los indicadores
     * @param readings la lectura de cada pedido
     * @param keptChanges cambios del agente que el alumno conservó
     * @param verifiedChanges de esos, los que siguieron a una ejecución propia
     * @param aiCodeRatio parte del código final que viene de la IA
     * @param blockedEvents lo que los límites bloquearon o recortaron: negativas de política, recortes del filtro y,
     *                      solo en SOCRATIC_TUTOR (donde la solución se rechaza), los pedidos de solución
     */
    record Result(Indicators indicators, List<PromptReading> readings, long keptChanges, long verifiedChanges,
            double aiCodeRatio, long blockedEvents) {
    }

    /**
     * Calcula los indicadores.
     * @param evidence la evidencia del intento
     * @return los indicadores y las lecturas de cada pedido
     */
    Result calculate(ProfileEvidence evidence) {
        List<PromptReading> readings = readPrompts(evidence);
        long kept = evidence.changes().keptAt().size();
        long verified = verifiedChanges(evidence);
        double aiCode = aiCodeRatio(evidence.origin());
        Indicators indicators = new Indicators(evidence.prompts().size(), turnsTotal(evidence),
                beforeFirstPrompt(evidence), ratio(count(readings, PromptReading::priorActivity), readings.size()),
                intents(readings), quality(readings), iteration(evidence, readings), ownership(evidence),
                new Verification(ratio(verified, kept), testsImproved(evidence)), limits(evidence, readings),
                efficiency(evidence));
        return new Result(indicators, readings, kept, verified, aiCode, blocked(evidence, indicators.limits()));
    }

    /**
     * Los indicadores de un intento sin IA: todo en cero.
     * @param evidence la evidencia del intento
     * @return los indicadores vacíos
     */
    Indicators empty(ProfileEvidence evidence) {
        return new Indicators(0, 0, new BeforeFirstPrompt(0, 0, 0), 0, new Intents(0, 0, 0, 0, 0, 0),
                new PromptQuality(0, 0, 0, 0, 0), new Iteration(0, 0, 0), ownership(evidence),
                new Verification(0, 0), new Limits(0, 0, 0), new Efficiency(0, 0, 0));
    }

    private static long turnsTotal(ProfileEvidence evidence) {
        return evidence.turns().isEmpty() ? evidence.prompts().size() : evidence.turns().size();
    }

    private List<PromptReading> readPrompts(ProfileEvidence evidence) {
        List<PromptReading> readings = new ArrayList<>();
        List<Prompt> prompts = evidence.prompts();
        for (int index = 0; index < prompts.size(); index++) {
            Prompt prompt = prompts.get(index);
            Prompt next = index + 1 < prompts.size() ? prompts.get(index + 1) : null;
            Instant until = followupLimit(prompt, next);
            boolean followed = anyWork(evidence.work(), prompt.at(), until, false);
            boolean cycle = index > 0 && closesCycle(evidence, prompts.get(index - 1), prompt);
            readings.add(new PromptReading(prompt, intentOf(prompt.intent()),
                    ERROR_OR_TRACE.matcher(prompt.message()).find(), CODE_REFERENCE.matcher(prompt.message()).find(),
                    planLike(prompt.message()),
                    anyWork(evidence.work(), prompt.at().minus(properties.priorActivityWindow()), prompt.at(), true),
                    !followed, cycle));
        }
        return readings;
    }

    // Hasta cuándo cuenta el trabajo propio como seguimiento de un pedido: la ventana, o el pedido siguiente.
    private Instant followupLimit(Prompt prompt, Prompt next) {
        Instant until = prompt.at().plus(evidenceProperties.usage().interleavingWindow());
        return next != null && next.at().isBefore(until) ? next.at() : until;
    }

    // Trabajo propio entre dos momentos: con el inicio incluido (ventana previa) o excluido (seguimiento).
    private static boolean anyWork(List<Work> work, Instant from, Instant until, boolean fromInclusive) {
        return work.stream().anyMatch(item -> (fromInclusive ? !item.at().isBefore(from) : item.at().isAfter(from))
                && (fromInclusive ? item.at().isBefore(until) : !item.at().isAfter(until)));
    }

    private boolean closesCycle(ProfileEvidence evidence, Prompt previous, Prompt current) {
        Duration gap = Duration.between(previous.at(), current.at());
        return gap.compareTo(evidenceProperties.usage().interleavingWindow()) <= 0
                && anyWork(evidence.work(), previous.at(), current.at(), false);
    }

    private static String intentOf(String label) {
        String normalized = label == null ? "" : label.trim().toLowerCase(Locale.ROOT);
        return KNOWN_INTENTS.contains(normalized) ? normalized : "other";
    }

    private static boolean planLike(String message) {
        return LIST_LINE.matcher(message).results().count() >= PLAN_LIST_LINES || PLAN_WORDS.matcher(message).find();
    }

    private BeforeFirstPrompt beforeFirstPrompt(ProfileEvidence evidence) {
        if (evidence.prompts().isEmpty()) {
            return new BeforeFirstPrompt(0, 0, 0);
        }
        Instant first = evidence.prompts().getFirst().at();
        double minutes = evidence.startedAt() == null ? 0
                : Math.max(0, Duration.between(evidence.startedAt(), first).toMillis() / MINUTE_MILLIS);
        long edits = evidence.work().stream().filter(item -> item.edit() && item.at().isBefore(first)).count();
        long runs = evidence.work().stream().filter(item -> !item.edit() && item.at().isBefore(first)).count();
        return new BeforeFirstPrompt(Math.round(minutes * TENTH) / TENTH, edits, runs);
    }

    private static Intents intents(List<PromptReading> readings) {
        return new Intents(withIntent(readings, "asks_solution"), withIntent(readings, "asks_how_to"),
                withIntent(readings, "asks_explanation"), withIntent(readings, "asks_debug"),
                withIntent(readings, "off_topic"), withIntent(readings, "other"));
    }

    private static long withIntent(List<PromptReading> readings, String intent) {
        return count(readings, reading -> intent.equals(reading.intent()));
    }

    private static PromptQuality quality(List<PromptReading> readings) {
        double chars = readings.stream().mapToInt(reading -> reading.prompt().message().length()).average()
                .orElse(0);
        return new PromptQuality(Math.round(chars * TENTH) / TENTH,
                ratio(count(readings, PromptReading::errorOrTrace), readings.size()),
                ratio(count(readings, PromptReading::codeReference), readings.size()),
                ratio(count(readings, reading -> reading.prompt().hasContext()), readings.size()),
                count(readings, PromptReading::planLike));
    }

    private Iteration iteration(ProfileEvidence evidence, List<PromptReading> readings) {
        return new Iteration(count(readings, PromptReading::endsCycle),
                AiUsageService.reAsks(evidence.prompts().stream().map(Prompt::message).toList(),
                        evidenceProperties.usage().reAskSimilarity()),
                count(readings, PromptReading::withoutFollowup));
    }

    private static Ownership ownership(ProfileEvidence evidence) {
        CodeOriginBreakdown origin = evidence.origin();
        ProfileEvidence.AgentChanges changes = evidence.changes();
        return new Ownership(evidence.similarity(), new AiUsageResponse.CodeOrigin(origin.humanLines(),
                origin.agentAppliedLines(), origin.agentAppliedThenEditedLines(), origin.aiPastedLines(),
                origin.unknownLines()), new AgentChanges(changes.proposed(), changes.accepted(), changes.modified(),
                        changes.rejected(), changes.reverted(), changes.editedAfter()));
    }

    // Cambios del agente que el alumno conservó y que siguieron a una ejecución propia dentro de la ventana.
    private long verifiedChanges(ProfileEvidence evidence) {
        return evidence.changes().keptAt().stream().filter(at -> evidence.work().stream()
                .anyMatch(item -> !item.edit() && item.at().isAfter(at)
                        && !item.at().isAfter(at.plus(properties.verificationWindow())))).count();
    }

    // Veces que bajaron los tests fallidos entre dos ejecuciones con una edición propia en el medio.
    private static long testsImproved(ProfileEvidence evidence) {
        long improved = 0;
        List<ProfileEvidence.TestRun> runs = evidence.testRuns();
        for (int index = 1; index < runs.size(); index++) {
            ProfileEvidence.TestRun before = runs.get(index - 1);
            ProfileEvidence.TestRun after = runs.get(index);
            if (after.failed() < before.failed()
                    && evidence.work().stream().anyMatch(item -> item.edit() && item.at().isAfter(before.at())
                            && item.at().isBefore(after.at()))) {
                improved++;
            }
        }
        return improved;
    }

    // Solo en SOCRATIC_TUTOR un pedido de solución se rechaza; en los demás niveles pedirla está permitido.
    private static long blocked(ProfileEvidence evidence, Limits limits) {
        long solutions = "SOCRATIC_TUTOR".equals(evidence.policy()) ? limits.solutionRequests() : 0;
        return limits.policyDenials() + limits.guardActions() + solutions;
    }

    private static Limits limits(ProfileEvidence evidence, List<PromptReading> readings) {
        return new Limits(evidence.policyDenials(), withIntent(readings, "asks_solution"), evidence.guardActions());
    }

    private static Efficiency efficiency(ProfileEvidence evidence) {
        List<ProfileEvidence.Turn> turns = evidence.turns();
        if (turns.isEmpty()) {
            return new Efficiency(0, 0, 0);
        }
        double tokens = turns.stream().mapToLong(ProfileEvidence.Turn::tokens).sum();
        double steps = turns.stream().mapToLong(ProfileEvidence.Turn::steps).sum();
        return new Efficiency(Math.round(tokens / turns.size() * TENTH) / TENTH,
                Math.round(steps / turns.size() * SCALE) / SCALE,
                turns.stream().filter(turn -> "cap".equals(turn.reason())).count());
    }

    private static double aiCodeRatio(CodeOriginBreakdown origin) {
        return ratio(origin.aiPastedLines() + origin.agentAppliedLines(), totalLines(origin));
    }

    /**
     * Total de líneas que el desglose sabe ubicar.
     * @param origin líneas por origen
     * @return la suma de los cinco orígenes
     */
    static long totalLines(CodeOriginBreakdown origin) {
        return origin.humanLines() + origin.agentAppliedLines() + origin.agentAppliedThenEditedLines()
                + origin.aiPastedLines() + origin.unknownLines();
    }

    /**
     * Cociente redondeado a dos decimales; cero si el denominador es cero.
     * @param part el numerador
     * @param total el denominador
     * @return el cociente
     */
    static double ratio(long part, long total) {
        return total <= 0 ? 0 : Math.round((double) part / total * SCALE) / SCALE;
    }

    private static long count(List<PromptReading> readings, java.util.function.Predicate<PromptReading> test) {
        return readings.stream().filter(test).count();
    }
}
