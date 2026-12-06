package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.contract.AiEvidenceTypes;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.Provenance;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiUsageProfileProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiUsageProfileRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiUsageProfileRepository.AttemptFacts;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.AttemptEvent;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Lee la evidencia de un intento y la deja en la forma que necesita el perfil de uso de IA. Reutiliza lo que ya existe:
 * los eventos de IA del servidor, la clasificación de los cambios del agente, la procedencia del código y la
 * similitud con el código final. Solo lee.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
class ProfileEvidenceReader {

    /** Valor de {@code launchedBy} cuando la ejecución o el cambio los hizo el agente. */
    private static final String AGENT = "AGENT";

    /** Campo del payload con la identidad que comparten un pedido y su respuesta. */
    private static final String INTERACTION_KEY = "interactionKey";

    /** Lectura de los eventos de IA del servidor. */
    private final AssessmentEventReadRepository events;

    /** Lectura de los eventos de trabajo y de las ejecuciones. */
    private final AiUsageProfileRepository profiles;

    /** Los cambios que hizo el agente. */
    private final AgentEditCorrelationService agentEdits;

    /** De dónde salió el código. */
    private final CodeProvenanceService provenance;

    /** Similitud del código final con las respuestas de la IA. */
    private final FinalCodeAiSimilarityService finalSimilarity;

    /** Ventanas del perfil. */
    private final AiUsageProfileProperties properties;

    /** Codec JSON de los payloads guardados. */
    private final JsonMapper json;

    /**
     * Crea el lector.
     * @param eventReadRepository lectura de los eventos de IA del servidor
     * @param profileRepository lectura de los eventos de trabajo
     * @param agentEditCorrelation los cambios que hizo el agente
     * @param codeProvenanceService de dónde salió el código
     * @param finalCodeAiSimilarityService similitud del código final con las respuestas de la IA
     * @param profileProperties ventanas del perfil
     * @param jsonMapper el mapper JSON compartido
     */
    ProfileEvidenceReader(AssessmentEventReadRepository eventReadRepository, AiUsageProfileRepository profileRepository,
            AgentEditCorrelationService agentEditCorrelation, CodeProvenanceService codeProvenanceService,
            FinalCodeAiSimilarityService finalCodeAiSimilarityService, AiUsageProfileProperties profileProperties,
            JsonMapper jsonMapper) {
        this.events = eventReadRepository;
        this.profiles = profileRepository;
        this.agentEdits = agentEditCorrelation;
        this.provenance = codeProvenanceService;
        this.finalSimilarity = finalCodeAiSimilarityService;
        this.properties = profileProperties;
        this.json = jsonMapper;
    }

    /**
     * Lee la evidencia del intento.
     * @param attemptId el intento
     * @param facts política e inicio del intento
     * @return la evidencia lista para calcular
     */
    ProfileEvidence read(String attemptId, AttemptFacts facts) {
        List<AttemptEvent> serverEvents = events.findAiServerEvents(attemptId);
        ServerReading server = readServer(serverEvents);
        AgentEditAnalysis analysis = agentEdits.analyze(attemptId);
        List<AttemptEvent> workEvents = profiles.findWorkEvents(attemptId);
        List<ProfileEvidence.Prompt> prompts = server.prompts().stream()
                .map(prompt -> prompt.inTurn(turnOf(prompt.at(), server.turns()))).toList();
        return new ProfileEvidence(attemptId, policyOf(facts, server.policy()), facts.startedAt(), prompts,
                server.turns(), server.denials(), server.guardActions(), work(workEvents, analysis),
                testRuns(workEvents), changes(workEvents, analysis), provenance.originBreakdown(attemptId),
                finalSimilarity.similarity(attemptId).orElse(null));
    }

    /**
     * Evidence derived from server-side AI events.
     *
     * @param policy active AI policy
     * @param prompts student requests
     * @param turns conversation turns
     * @param denials policy denials
     * @param guardActions responses truncated by the guard
     */
    private record ServerReading(String policy, List<ProfileEvidence.Prompt> prompts,
            List<ProfileEvidence.Turn> turns, long denials, long guardActions) {
    }

    private ServerReading readServer(List<AttemptEvent> serverEvents) {
        List<ProfileEvidence.Prompt> prompts = new ArrayList<>();
        List<ProfileEvidence.Turn> turns = new ArrayList<>();
        Map<String, String> responseIntents = new LinkedHashMap<>();
        Map<UUID, String> keyOfPrompt = new LinkedHashMap<>();
        String policy = "";
        long denials = 0;
        long guardActions = 0;
        for (AttemptEvent event : serverEvents) {
            JsonNode payload = read(event.payload());
            if (payload == null || payload.path("erased").asBoolean(false)) {
                continue;
            }
            policy = payload.path("aiPolicy").asString(policy);
            switch (event.type()) {
                case AiEvidenceTypes.AI_REQUEST -> addPrompt(prompts, keyOfPrompt, event, payload);
                case AiEvidenceTypes.AI_RESPONSE -> {
                    AiUsageService.rememberIntent(responseIntents, payload);
                    guardActions += isGuardAction(payload.path("guardAction").asString("")) ? 1 : 0;
                }
                case AiEvidenceTypes.AI_POLICY_DENIED -> denials++;
                case AiEvidenceTypes.AI_TURN_FINISHED -> turns.add(turn(event, payload));
                default -> { }
            }
        }
        return new ServerReading(policy, withLlmIntents(prompts, responseIntents, keyOfPrompt), turns, denials,
                guardActions);
    }

    // La intención de llm (AI_RESPONSE) gana sobre la del clasificador local (AI_REQUEST).
    private static List<ProfileEvidence.Prompt> withLlmIntents(List<ProfileEvidence.Prompt> prompts,
            Map<String, String> responseIntents, Map<UUID, String> keyOfPrompt) {
        return prompts.stream().map(prompt -> {
            String fromResponse = responseIntents.get(keyOfPrompt.getOrDefault(prompt.eventId(), ""));
            return fromResponse == null ? prompt : new ProfileEvidence.Prompt(prompt.eventId(), prompt.at(),
                    fromResponse, prompt.message(), prompt.hasContext(), prompt.turnId());
        }).toList();
    }

    private static boolean isGuardAction(String action) {
        return !action.isBlank() && !"NONE".equalsIgnoreCase(action);
    }

    private static void addPrompt(List<ProfileEvidence.Prompt> prompts, Map<UUID, String> keys, AttemptEvent event,
            JsonNode payload) {
        if (AiEventReading.isStudentRequest(payload)) {
            keys.put(event.eventId(), payload.path(INTERACTION_KEY).asString(""));
            boolean attached = payload.path("contextFiles").isArray() && !payload.path("contextFiles").isEmpty();
            prompts.add(new ProfileEvidence.Prompt(event.eventId(), event.serverTs(),
                    payload.path("intentLabel").asString(""), AiEventReading.questionOf(payload),
                    attached || AiEventReading.hasEditorContext(payload), null));
        }
    }

    private static ProfileEvidence.Turn turn(AttemptEvent event, JsonNode payload) {
        Instant start = event.serverTs().minusMillis(Math.max(0L, payload.path("durationMs").asLong(0L)));
        long tokens = payload.path("promptTokens").asLong(0L) + payload.path("completionTokens").asLong(0L);
        return new ProfileEvidence.Turn(payload.path("turnId").asString(""), start, event.serverTs(),
                payload.path("steps").asLong(0L), tokens, payload.path("reason").asString(""));
    }

    private String turnOf(Instant at, List<ProfileEvidence.Turn> turns) {
        return turns.stream().filter(turn -> !at.isBefore(turn.start().minus(properties.turnStartTolerance()))
                && !at.isAfter(turn.end())).map(ProfileEvidence.Turn::turnId).findFirst().orElse(null);
    }

    private static String policyOf(AttemptFacts facts, String fromEvents) {
        if (facts.aiPolicy() != null && !facts.aiPolicy().isBlank()) {
            return facts.aiPolicy();
        }
        return fromEvents.isBlank() ? "NONE" : fromEvents;
    }

    // Edición y ejecución propias: lo que el agente aplicó o lanzó no cuenta como trabajo del alumno.
    private List<ProfileEvidence.Work> work(List<AttemptEvent> workEvents, AgentEditAnalysis analysis) {
        List<ProfileEvidence.Work> work = new ArrayList<>();
        for (AttemptEvent event : workEvents) {
            boolean edit = "FILE_CHANGED".equals(event.type());
            boolean run = "RUN_STARTED".equals(event.type());
            JsonNode payload = edit || run ? read(event.payload()) : null;
            if (payload != null && !payload.path("erased").asBoolean(false)
                    && !analysis.recognizedEventIds().contains(event.eventId())
                    && !AGENT.equals(payload.path("launchedBy").asString(""))) {
                work.add(new ProfileEvidence.Work(event.serverTs(), edit));
            }
        }
        return work;
    }

    private List<ProfileEvidence.TestRun> testRuns(List<AttemptEvent> workEvents) {
        List<ProfileEvidence.TestRun> runs = new ArrayList<>();
        for (AttemptEvent event : workEvents) {
            JsonNode payload = "RUN_FINISHED".equals(event.type()) ? read(event.payload()) : null;
            if (payload != null && payload.path("testSummary").path("failed").isNumber()) {
                runs.add(new ProfileEvidence.TestRun(event.serverTs(),
                        payload.path("testSummary").path("failed").asLong(0L)));
            }
        }
        return runs;
    }

    private ProfileEvidence.AgentChanges changes(List<AttemptEvent> workEvents, AgentEditAnalysis analysis) {
        if (analysis.matches().isEmpty()) {
            return ProfileEvidence.AgentChanges.NONE;
        }
        Map<String, Long> resolutions = workEvents.stream()
                .filter(event -> AiEvidenceTypes.AGENT_EDIT_RESOLVED.equals(event.type()))
                .map(event -> read(event.payload()))
                .filter(payload -> payload != null)
                .collect(Collectors.groupingBy(payload -> payload.path("resolution").asString("")
                        .toUpperCase(Locale.ROOT), Collectors.counting()));
        long proposedEvents = workEvents.stream()
                .filter(event -> AiEvidenceTypes.AGENT_EDIT_PROPOSED.equals(event.type())).count();
        long reverted = workEvents.stream()
                .filter(event -> AiEvidenceTypes.AGENT_EDIT_REVERTED.equals(event.type())).count();
        long edited = count(analysis, Provenance.AGENT_APPLIED_THEN_EDITED);
        boolean resolved = !resolutions.isEmpty();
        long proposed = proposedEvents > 0 ? proposedEvents
                : analysis.matches().stream().filter(match -> match.call().allowed()).count();
        return new ProfileEvidence.AgentChanges(proposed,
                resolved ? resolutions.getOrDefault("ACCEPTED", 0L) : count(analysis, Provenance.AGENT_APPLIED),
                resolved ? resolutions.getOrDefault("MODIFIED", 0L) : edited,
                resolved ? resolutions.getOrDefault("REJECTED", 0L) : 0L, reverted, edited, keptAt(analysis));
    }

    private static long count(AgentEditAnalysis analysis, Provenance kind) {
        return analysis.matches().stream().filter(match -> match.classification() == kind).count();
    }

    private static List<Instant> keptAt(AgentEditAnalysis analysis) {
        return analysis.matches().stream()
                .filter(match -> match.classification() == Provenance.AGENT_APPLIED
                        || match.classification() == Provenance.AGENT_APPLIED_THEN_EDITED)
                .map(match -> match.call().at()).toList();
    }

    private JsonNode read(String payload) {
        try {
            return json.readTree(payload);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }
}
