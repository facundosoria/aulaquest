package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.contract.AiEvidenceTypes;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.ToolCall;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.CodeOriginBreakdown;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.AttemptEvent;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiTurnResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageResponse;
import ar.edu.utn.frc.tup.p4.assistant.application.AssistantBudgetReader;
import ar.edu.utn.frc.tup.p4.assistant.application.EditorContextExtractor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Builds the two AI reads of an attempt from its evidence: the usage summary (contract 09 {@code ai-usage}) and the
 * reconstruction of one agent turn ({@code ai-turns/{turnId}}). Both only read; nothing here changes a grade.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.TooManyMethods",
        "PMD.GodClass", "PMD.CognitiveComplexity"})
public class AiUsageService {

    /** Intent label of a request that asks for the solution. */
    private static final String ASKS_SOLUTION = "asks_solution";

    /** Payload field with the intent label of a request or a response. */
    private static final String INTENT_LABEL = "intentLabel";

    /** Payload field with the policy a request was made under. */
    private static final String AI_POLICY = "aiPolicy";

    /** Payload field with the turn of an event. */
    private static final String TURN_ID = "turnId";

    /** Payload field with the identity shared by a request and its response. */
    private static final String INTERACTION_KEY = "interactionKey";

    /** Payload field with the step of an event. */
    private static final String STEP_ID = "stepId";

    /** Payload field with the file of a tool call. */
    private static final String PATH = "path";

    /** Payload field with the reason a turn ended. */
    private static final String REASON = "reason";

    /** Longest preview of the question of a turn in the usage list. */
    private static final int PREVIEW_CHARS = 120;

    /** Scale of a rounded ratio. */
    private static final double SCALE = 100.0;

    /** Read access to the stored evidence. */
    private final AssessmentEventReadRepository events;

    /** The edits an agent made. */
    private final AgentEditCorrelationService agentEdits;

    /** Where the lines of code came from. */
    private final CodeProvenanceService provenance;

    /** Similarity of the final code to the answers of the AI. */
    private final FinalCodeAiSimilarityService finalSimilarity;

    /** Counting settings. */
    private final AiEvidenceProperties properties;

    /** JSON codec of the stored payloads. */
    private final JsonMapper json;

    /** Reads the usage budget counters of the attempt; null when the assistant module is not wired. */
    private AssistantBudgetReader budgets;

    /**
     * Creates the service.
     * @param eventReadRepository read access to the stored evidence
     * @param agentEditCorrelation the edits an agent made
     * @param codeProvenanceService where the lines of code came from
     * @param finalCodeAiSimilarityService similarity of the final code to the answers of the AI
     * @param aiEvidenceProperties counting settings
     * @param jsonMapper the shared JSON mapper
     */
    public AiUsageService(AssessmentEventReadRepository eventReadRepository,
            AgentEditCorrelationService agentEditCorrelation, CodeProvenanceService codeProvenanceService,
            FinalCodeAiSimilarityService finalCodeAiSimilarityService, AiEvidenceProperties aiEvidenceProperties,
            JsonMapper jsonMapper) {
        this.events = eventReadRepository;
        this.agentEdits = agentEditCorrelation;
        this.provenance = codeProvenanceService;
        this.finalSimilarity = finalCodeAiSimilarityService;
        this.properties = aiEvidenceProperties;
        this.json = jsonMapper;
    }

    /**
     * Wires the reader of the assistant usage budget. Optional so isolated tests can build this service without it.
     * @param reader the reader
     */
    @Autowired(required = false)
    public void setBudgets(AssistantBudgetReader reader) {
        this.budgets = reader;
    }

    /**
     * One request of the student, read from an AI_REQUEST.
     *
     * @param at when the server stored it
     * @param profile tutor, ask or agent
     * @param student whether the student asked it, as opposed to a step the agent took on its own
     * @param intent the intent label, or an empty text
     * @param message the question
     * @param stepId the step it started, or an empty text
     * @param interactionKey the identity shared with its response, or an empty text
     */
    private record Request(Instant at, String profile, boolean student, String intent, String message,
            String stepId, String interactionKey) {
    }

    /**
     * Summarizes the AI use of an attempt.
     * @param attemptId the attempt
     * @return the usage, with zeros and nulls when the attempt used no AI
     */
    public AiUsageResponse usage(String attemptId) {
        List<AttemptEvent> serverEvents = events.findAiServerEvents(attemptId);
        List<Request> requests = new ArrayList<>();
        Map<String, String> responseIntents = new LinkedHashMap<>();
        Set<String> requestKeys = new HashSet<>();
        Set<String> responseKeys = new HashSet<>();
        String policy = null;
        String mode = null;
        long promptTokens = 0;
        long completionTokens = 0;
        long denials = 0;
        List<AiUsageResponse.Turn> turns = new ArrayList<>();
        Map<String, JsonNode> firstQuestions = new LinkedHashMap<>();
        for (AttemptEvent event : serverEvents) {
            JsonNode payload = read(event.payload());
            if (payload == null || payload.path("erased").asBoolean(false)) {
                continue;
            }
            switch (event.type()) {
                case AiEvidenceTypes.AI_REQUEST -> {
                    requests.add(request(event, payload));
                    if (AiEventReading.isStudentRequest(payload) && payload.has(TURN_ID)) {
                        firstQuestions.putIfAbsent(payload.path(TURN_ID).asString(""), payload);
                    }
                    requestKeys.add(payload.path(INTERACTION_KEY).asString(""));
                    policy = text(payload, AI_POLICY, policy);
                    mode = text(payload, "attemptMode", mode);
                }
                case AiEvidenceTypes.AI_RESPONSE -> {
                    promptTokens += payload.path("promptTokens").asLong(0L);
                    completionTokens += payload.path("completionTokens").asLong(0L);
                    responseKeys.add(payload.path(INTERACTION_KEY).asString(""));
                    rememberIntent(responseIntents, payload);
                }
                case AiEvidenceTypes.AI_POLICY_DENIED -> {
                    denials++;
                    policy = text(payload, AI_POLICY, policy);
                }
                case AiEvidenceTypes.AI_TURN_FINISHED -> turns.add(turnSummary(event, payload,
                        firstQuestions.get(payload.path(TURN_ID).asString(""))));
                default -> { }
            }
        }
        List<Request> student = requests.stream().filter(Request::student)
                .map(request -> withResponseIntent(request, responseIntents)).toList();
        CodeOriginBreakdown origin = provenance.originBreakdown(attemptId);
        // A step after the first of a turn has a response and no request: it still is a step of the attempt.
        responseKeys.removeAll(requestKeys);
        long steps = requests.size() + responseKeys.size();
        AiUsageResponse response = new AiUsageResponse(attemptId, policy, mode, profiles(student), steps,
                promptTokens, completionTokens, asksSolutionRatio(student), interleaving(attemptId, student),
                reAsks(student), denials, new AiUsageResponse.CodeOrigin(origin.humanLines(),
                        origin.agentAppliedLines(), origin.agentAppliedThenEditedLines(), origin.aiPastedLines(),
                        origin.unknownLines()),
                finalSimilarity.similarity(attemptId).orElse(null), turns);
        // Steps stored before the turn mark existed have no mark: their turns are the student questions of the
        // evidence.
        return budgets == null ? response
                : response.withBudget(budgets.usage(attemptId, student.size()).orElse(null));
    }

    /**
     * Rebuilds one agent turn as the conversation the student had.
     * @param attemptId the attempt
     * @param turnId the turn
     * @return the turn, or empty when the evidence has nothing about it
     */
    public Optional<AiTurnResponse> turn(String attemptId, String turnId) {
        List<AttemptEvent> serverEvents = events.findAiServerEvents(attemptId);
        TurnEvents found = turnEvents(serverEvents, turnId);
        if (found.finished() == null && found.calls().isEmpty() && found.request() == null) {
            return Optional.empty();
        }
        AgentEditAnalysis analysis = agentEdits.analyze(attemptId);
        Map<java.util.UUID, String> classes = new LinkedHashMap<>();
        analysis.matches().forEach(match -> classes.put(match.call().eventId(), match.classification().name()));
        ToolLinks links = toolLinks(attemptId, turnId);
        Instant startedAt = found.finished() == null ? firstMoment(found) : startOf(found.finished(), found.finishedPayload());
        List<Step> steps = steps(found, classes, links, serverEvents, startedAt);
        Step answerStep = steps.stream().filter(step -> step.answer() != null).reduce((first, second) -> second)
                .orElse(null);
        JsonNode request = found.requestPayload();
        String intent = steps.stream().map(Step::response).filter(java.util.Objects::nonNull)
                .map(response -> blankToNull(response.path(INTENT_LABEL).asString(""))).filter(java.util.Objects::nonNull)
                .findFirst().orElse(request == null ? null : blankToNull(request.path(INTENT_LABEL).asString("")));
        JsonNode finished = found.finishedPayload();
        return Optional.of(new AiTurnResponse(turnId, startedAt.toString(),
                found.finished() == null ? null : found.finished().serverTs().toString(),
                finished == null ? null : blankToNull(finished.path(REASON).asString("")),
                finished == null ? 0 : finished.path("promptTokens").asLong(0L),
                finished == null ? 0 : finished.path("completionTokens").asLong(0L),
                steps.stream().map(Step::view).toList(), request == null ? null
                        : blankToNull(AiEventReading.questionOf(request)),
                request == null ? null : initiatorOf(request), intent, request == null ? null : editorContext(request),
                answerStep == null ? null : answerStep.answer(),
                answerStep == null ? null : blankToNull(answerStep.response().path("guardAction").asString("")),
                answerStep == null ? null : blankToNull(answerStep.response().path("model").asString("")),
                finished == null || !finished.has("durationMs") ? null : finished.path("durationMs").asLong()));
    }

    /**
     * What the stored events say about one turn.
     *
     * @param request the AI_REQUEST that carried the question of the student, or null
     * @param requestPayload its payload, or null
     * @param finished the AI_TURN_FINISHED, or null when the turn never reported its end
     * @param finishedPayload its payload, or null
     * @param calls the tool calls of the turn, in order
     * @param ordered the AI_RESPONSE and AI_TOOL_CALL events of the turn, in the order they were stored
     */
    private record TurnEvents(AttemptEvent request, JsonNode requestPayload, AttemptEvent finished,
            JsonNode finishedPayload, List<ToolCall> calls, List<AttemptEvent> ordered) {
    }

    private TurnEvents turnEvents(List<AttemptEvent> serverEvents, String turnId) {
        AttemptEvent request = null;
        JsonNode requestPayload = null;
        AttemptEvent finished = null;
        JsonNode finishedPayload = null;
        List<AttemptEvent> ordered = new ArrayList<>();
        for (AttemptEvent event : serverEvents) {
            JsonNode payload = read(event.payload());
            if (payload == null || payload.path("erased").asBoolean(false)
                    || !turnId.equals(payload.path(TURN_ID).asString(""))) {
                continue;
            }
            switch (event.type()) {
                case AiEvidenceTypes.AI_REQUEST -> {
                    if (request == null && AiEventReading.isStudentRequest(payload)) {
                        request = event;
                        requestPayload = payload;
                    }
                }
                case AiEvidenceTypes.AI_TURN_FINISHED -> {
                    finished = event;
                    finishedPayload = payload;
                }
                case AiEvidenceTypes.AI_RESPONSE, AiEvidenceTypes.AI_TOOL_CALL -> ordered.add(event);
                default -> { }
            }
        }
        List<ToolCall> calls = new ArrayList<>();
        for (ToolCall call : agentEdits.toolCalls(serverEvents)) {
            if (turnId.equals(call.turnId())) {
                calls.add(call);
            }
        }
        return new TurnEvents(request, requestPayload, finished, finishedPayload, calls, ordered);
    }

    private static Instant firstMoment(TurnEvents found) {
        Instant first = found.calls().isEmpty() ? null : found.calls().getFirst().at();
        if (found.request() != null && (first == null || found.request().serverTs().isBefore(first))) {
            first = found.request().serverTs();
        }
        return first == null ? found.ordered().getFirst().serverTs() : first;
    }

    /**
     * A step of the turn with the response that closed it.
     *
     * @param view the step as it is served
     * @param response the payload of the response of the step, or null when it never answered
     * @param answer the text of the response, or null when it said nothing
     */
    private record Step(AiTurnResponse.Step view, JsonNode response, String answer) {
    }

    // A step is what the model did between two responses: the tools it asked for and the response that closed it.
    // The responses of the first events have no stepId, so the order is what ties a response to its tool calls.
    private List<Step> steps(TurnEvents found, Map<java.util.UUID, String> classes, ToolLinks links,
            List<AttemptEvent> serverEvents, Instant startedAt) {
        Map<java.util.UUID, ToolCall> byEvent = new LinkedHashMap<>();
        found.calls().forEach(call -> byEvent.put(call.eventId(), call));
        List<Step> steps = new ArrayList<>();
        List<ToolCall> pending = new ArrayList<>();
        for (AttemptEvent event : found.ordered()) {
            if (AiEvidenceTypes.AI_TOOL_CALL.equals(event.type())) {
                ToolCall call = byEvent.get(event.eventId());
                if (call != null) {
                    pending.add(call);
                }
            } else {
                steps.add(closeStep(steps.size(), pending, event, read(event.payload()), classes, links));
                pending = new ArrayList<>();
            }
        }
        // Tool calls of a step that never got its response (an unfinished or an older turn): grouped by step.
        Map<String, List<ToolCall>> byStep = new LinkedHashMap<>();
        pending.forEach(call -> byStep.computeIfAbsent(call.stepId(), key -> new ArrayList<>()).add(call));
        byStep.forEach((stepId, calls) -> steps.add(new Step(new AiTurnResponse.Step(stepId,
                calls.getFirst().at().toString(), intentOf(serverEvents, stepId, startedAt, calls.getFirst().at()),
                views(calls, classes, links), null, null, null), null, null)));
        return steps;
    }

    private Step closeStep(int ordinal, List<ToolCall> calls, AttemptEvent response, JsonNode payload,
            Map<java.util.UUID, String> classes, ToolLinks links) {
        String stepId = blankToNull(payload.path(STEP_ID).asString(""));
        if (stepId == null) {
            stepId = calls.isEmpty() ? "step_" + (ordinal + 1) : calls.getFirst().stepId();
        }
        String text = blankToNull(payload.path("message").asString(""));
        String guard = blankToNull(payload.path("guardAction").asString(""));
        Long latency = payload.has("latencyMs") ? payload.path("latencyMs").asLong() : null;
        Instant at = calls.isEmpty() ? response.serverTs() : calls.getFirst().at();
        return new Step(new AiTurnResponse.Step(stepId, at.toString(),
                blankToNull(payload.path(INTENT_LABEL).asString("")), views(calls, classes, links), text,
                guard == null || text == null ? null : guard, latency), payload, text);
    }

    private List<AiTurnResponse.ToolCall> views(List<ToolCall> calls, Map<java.util.UUID, String> classes,
            ToolLinks links) {
        return calls.stream().map(call -> new AiTurnResponse.ToolCall(call.toolCallId(), call.toolName(),
                blankToNull(call.path()), call.allowed(), call.linesAdded(), call.linesRemoved(),
                classes.get(call.eventId()), call.kind(), blankToNull(call.command()), links.resolutionOf(call),
                links.outputOf(call))).toList();
    }

    /**
     * What the client events say about the tool calls of a turn: how the student resolved each edit and which
     * terminal command ran each command call.
     *
     * @param resolutions resolution of each proposed edit by the tool call id the extension gave it
     * @param proposals proposal of each edit, by patch hash
     * @param commands terminal commands that name the tool call that launched them
     */
    private record ToolLinks(Map<String, String> resolutions, Map<String, String> proposals,
            Map<String, java.util.UUID> commands) {

        String resolutionOf(ToolCall call) {
            String direct = resolutions.get(call.toolCallId());
            if (direct != null) {
                return direct;
            }
            // An older tool call has no id of the extension: its proposal is found by the hash of its patch.
            String proposed = call.patchSha256() == null || call.patchSha256().isBlank() ? null
                    : proposals.get(call.turnId() + "|" + call.patchSha256());
            return proposed == null ? null : resolutions.get(proposed);
        }

        String outputOf(ToolCall call) {
            java.util.UUID command = commands.get(call.toolCallId());
            return command == null ? null : command.toString();
        }
    }

    private ToolLinks toolLinks(String attemptId, String turnId) {
        Map<String, String> resolutions = new LinkedHashMap<>();
        Map<String, String> proposals = new LinkedHashMap<>();
        for (AttemptEvent event : events.findAgentClientEvents(attemptId)) {
            JsonNode payload = read(event.payload());
            if (payload == null || !turnId.equals(payload.path(TURN_ID).asString(""))) {
                continue;
            }
            String id = payload.path("toolCallId").asString("");
            if (AiEvidenceTypes.AGENT_EDIT_RESOLVED.equals(event.type()) && !id.isBlank()) {
                resolutions.put(id, payload.path("resolution").asString(""));
            } else if (AiEvidenceTypes.AGENT_EDIT_PROPOSED.equals(event.type()) && !id.isBlank()) {
                proposals.put(turnId + "|" + payload.path("patchSha256").asString(""), id);
            }
        }
        Map<String, java.util.UUID> commands = new LinkedHashMap<>();
        for (AttemptEvent event : events.findTerminalCommands(attemptId)) {
            JsonNode payload = read(event.payload());
            if (payload != null && turnId.equals(payload.path(TURN_ID).asString(""))
                    && !payload.path("toolCallId").asString("").isBlank()) {
                commands.putIfAbsent(payload.path("toolCallId").asString(""), event.eventId());
            }
        }
        return new ToolLinks(resolutions, proposals, commands);
    }

    private static String initiatorOf(JsonNode request) {
        return "AGENT".equals(request.path("initiator").asString("")) ? "AGENT" : "STUDENT";
    }

    private static AiTurnResponse.EditorContext editorContext(JsonNode request) {
        JsonNode stored = request.path("editorContext");
        if (stored.isObject()) {
            return new AiTurnResponse.EditorContext(stored.path("activePath").asString(""),
                    stored.has("line") ? stored.path("line").asInt() : null, stored.path("neighbourFiles").asInt(0));
        }
        var legacy = EditorContextExtractor.split(request.path("message").asString("")).context();
        return legacy == null ? null
                : new AiTurnResponse.EditorContext(legacy.activePath(), legacy.line(), legacy.neighbourFiles());
    }

    // Recuerda la intencion que llm devolvio en una respuesta, por interaccion.
    static void rememberIntent(Map<String, String> responseIntents, JsonNode payload) {
        String key = payload.path(INTERACTION_KEY).asString("");
        String label = payload.path(INTENT_LABEL).asString("");
        if (!key.isBlank() && !label.isBlank()) {
            responseIntents.put(key, label);
        }
    }

    // La intencion de llm (AI_RESPONSE) gana sobre la del clasificador local por palabras clave (AI_REQUEST).
    private static Request withResponseIntent(Request request, Map<String, String> responseIntents) {
        String fromResponse = responseIntents.get(request.interactionKey());
        if (fromResponse == null) {
            return request;
        }
        return new Request(request.at(), request.profile(), request.student(), fromResponse, request.message(),
                request.stepId(), request.interactionKey());
    }

    private Request request(AttemptEvent event, JsonNode payload) {
        String policy = payload.path(AI_POLICY).asString("");
        String explicit = payload.path("profile").asString("").toLowerCase(Locale.ROOT);
        String profile = switch (explicit) {
            case "tutor", "ask", "agent" -> explicit;
            default -> "AGENT".equals(policy) ? "agent" : "ASSISTED".equals(policy) ? "ask" : "tutor";
        };
        boolean student = AiEventReading.isStudentRequest(payload);
        return new Request(event.serverTs(), profile, student, payload.path(INTENT_LABEL).asString(""),
                AiEventReading.questionOf(payload), payload.path(STEP_ID).asString(""),
                payload.path(INTERACTION_KEY).asString(""));
    }

    private AiUsageResponse.MessagesByProfile profiles(List<Request> student) {
        long tutor = student.stream().filter(request -> "tutor".equals(request.profile())).count();
        long ask = student.stream().filter(request -> "ask".equals(request.profile())).count();
        long agent = student.stream().filter(request -> "agent".equals(request.profile())).count();
        return new AiUsageResponse.MessagesByProfile(tutor, ask, agent);
    }

    private Double asksSolutionRatio(List<Request> student) {
        if (student.isEmpty()) {
            return null;
        }
        long asks = student.stream().filter(request -> ASKS_SOLUTION.equals(request.intent())).count();
        return Math.round((double) asks / student.size() * SCALE) / SCALE;
    }

    private AiUsageResponse.Interleaving interleaving(String attemptId, List<Request> student) {
        if (student.isEmpty()) {
            return new AiUsageResponse.Interleaving(0, 0, 0);
        }
        List<AttemptEvent> activity = events.findAgentClientEvents(attemptId).stream()
                .filter(event -> "FILE_CHANGED".equals(event.type()) || event.type().startsWith("RUN_")).toList();
        Duration window = properties.usage().interleavingWindow();
        long edits = 0;
        long runs = 0;
        long none = 0;
        for (int index = 0; index < student.size(); index++) {
            Instant from = student.get(index).at();
            Instant until = from.plus(window);
            if (index + 1 < student.size() && student.get(index + 1).at().isBefore(until)) {
                until = student.get(index + 1).at();
            }
            boolean edit = false;
            boolean run = false;
            for (AttemptEvent event : activity) {
                if (event.serverTs().isAfter(from) && !event.serverTs().isAfter(until)) {
                    edit |= "FILE_CHANGED".equals(event.type());
                    run |= event.type().startsWith("RUN_");
                }
            }
            edits += edit ? 1 : 0;
            runs += run ? 1 : 0;
            none += edit || run ? 0 : 1;
        }
        return new AiUsageResponse.Interleaving(edits, runs, none);
    }

    private long reAsks(List<Request> student) {
        return reAsks(student.stream().map(Request::message).toList(), properties.usage().reAskSimilarity());
    }

    /**
     * Counts the questions that repeat the previous one.
     * @param messages the questions in order
     * @param similarity word overlap from which a question repeats the previous one
     * @return how many repeat the one before
     */
    static long reAsks(List<String> messages, double similarity) {
        long repeated = 0;
        for (int index = 1; index < messages.size(); index++) {
            if (overlap(messages.get(index - 1), messages.get(index)) >= similarity) {
                repeated++;
            }
        }
        return repeated;
    }

    /**
     * Jaccard overlap of the words of two texts, ignoring case.
     * @param left one text
     * @param right the other text
     * @return a value between 0 and 1
     */
    static double overlap(String left, String right) {
        Set<String> a = words(left);
        Set<String> b = words(right);
        if (a.isEmpty() || b.isEmpty()) {
            return 0;
        }
        Set<String> common = new HashSet<>(a);
        common.retainAll(b);
        Set<String> all = new HashSet<>(a);
        all.addAll(b);
        return (double) common.size() / all.size();
    }

    private static Set<String> words(String text) {
        Set<String> words = new HashSet<>();
        for (String word : text.toLowerCase(Locale.ROOT).split("\\W+")) {
            if (!word.isEmpty()) {
                words.add(word);
            }
        }
        return words;
    }

    private AiUsageResponse.Turn turnSummary(AttemptEvent event, JsonNode payload, JsonNode question) {
        String text = question == null ? null : blankToNull(AiEventReading.questionOf(question));
        return new AiUsageResponse.Turn(payload.path(TURN_ID).asString(""), startOf(event, payload).toString(),
                payload.path("steps").asLong(0L), blankToNull(payload.path(REASON).asString("")),
                text == null ? null : text.substring(0, Math.min(text.length(), PREVIEW_CHARS)),
                question == null ? null : initiatorOf(question));
    }

    private static Instant startOf(AttemptEvent finished, JsonNode payload) {
        return finished.serverTs().minusMillis(Math.max(0L, payload.path("durationMs").asLong(0L)));
    }

    private String intentOf(List<AttemptEvent> serverEvents, String stepId, Instant turnStart, Instant stepAt) {
        String latest = null;
        for (AttemptEvent event : serverEvents) {
            JsonNode payload = read(event.payload());
            if (!AiEvidenceTypes.AI_REQUEST.equals(event.type()) || payload == null) {
                continue;
            }
            if (!stepId.isEmpty() && stepId.equals(payload.path(STEP_ID).asString(""))) {
                return blankToNull(payload.path(INTENT_LABEL).asString(""));
            }
            if (!event.serverTs().isBefore(turnStart) && !event.serverTs().isAfter(stepAt)) {
                latest = blankToNull(payload.path(INTENT_LABEL).asString(""));
            }
        }
        return latest;
    }

    private static String text(JsonNode payload, String field, String fallback) {
        String value = payload.path(field).asString("");
        return value.isBlank() ? fallback : value;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private JsonNode read(String payload) {
        try {
            return json.readTree(payload);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    /**
     * The classification of an agent edit, exposed for the closing transcript.
     * @param attemptId the attempt
     * @return the analysis of the agent edits
     */
    AgentEditAnalysis analysis(String attemptId) {
        return agentEdits.analyze(attemptId);
    }
}
