package ar.edu.utn.frc.tup.p4.assistant;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assistant.application.AssistancePolicy;
import ar.edu.utn.frc.tup.p4.assistant.application.AssistantEvidence;
import ar.edu.utn.frc.tup.p4.assistant.application.AssistantService;
import ar.edu.utn.frc.tup.p4.assistant.application.ContextSanitizer;
import ar.edu.utn.frc.tup.p4.assistant.application.OpenAiRequestParser;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantException;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantLlmClient;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepResult;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepStore;
import ar.edu.utn.frc.tup.p4.assistant.domain.CodeFragment;
import ar.edu.utn.frc.tup.p4.assistant.domain.ToolCall;
import ar.edu.utn.frc.tup.p4.assistant.infrastructure.AssistantProperties;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorAiEvidenceRecorder;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorReferenceSolutionResolver;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorAiEventSink;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Wiring of the assistant service with in-memory collaborators. */
final class AssistantKit {

    static final Instant NOW = Instant.parse("2026-11-09T12:00:00Z");
    static final UUID SESSION = UUID.fromString("6b0d6f0e-0000-4000-8000-000000000010");
    static final UUID ORGANIZATION = UUID.fromString("0a0a0a0a-0000-4000-8000-000000000001");
    static final String ATTEMPT = "3f2c1d7e-0000-4000-8000-000000000001";
    static final String STUDENT = "d01739f8-0000-4000-8000-000000000003";
    static final JsonMapper JSON = JsonMapper.builder().build();

    final AdjustableClock clock = new AdjustableClock(NOW);
    final List<Event> events = new ArrayList<>();
    final FakeLlm llm = new FakeLlm();
    final InMemoryStore store = new InMemoryStore();
    final AssistantProperties properties;
    final AssistancePolicy policies;
    final AssistantService service;
    AttemptEntity attempt;
    final AttemptJpaRepository attempts;
    final TutorReferenceSolutionResolver references;
    final SessionPrincipal principal = new SessionPrincipal(SESSION, ATTEMPT, STUDENT, "key", "pk",
            Set.of(SessionScope.AI));

    /** A recorded server event. */
    record Event(String type, int version, ObjectNode payload) {
    }

    AssistantKit(String aiPolicy, boolean llmAllowed, AssistantProperties props) {
        this(aiPolicy, llmAllowed, props, null);
    }

    /** Language name that makes the catalog read fail, as a lazy association does outside a session. */
    static final String UNREADABLE_LANGUAGE = "<unreadable>";

    AssistantKit(String aiPolicy, boolean llmAllowed, AssistantProperties props, String languageName) {
        this.properties = props;
        TutorAiEventSink sink = new TutorAiEventSink() {
            @Override
            public void append(UUID sessionId, String type, ObjectNode payload) {
                append(sessionId, type, 1, payload);
            }

            @Override
            public void append(UUID sessionId, String type, int typeVersion, ObjectNode payload) {
                events.add(new Event(type, typeVersion, payload));
            }
        };
        ChallengeTypeEntity type;
        if (UNREADABLE_LANGUAGE.equals(languageName)) {
            // A catalog read outside a session, as a lazy association fails without one.
            type = mock(ChallengeTypeEntity.class);
            when(type.getProfile()).thenThrow(new org.hibernate.LazyInitializationException("no session"));
        } else {
            type = ChallengeTypeEntity.builder().id("type-1")
                    .profile(languageName == null ? null : ar.edu.utn.frc.tup.p4.entities.ProfileEntity.builder()
                            .language(ar.edu.utn.frc.tup.p4.entities.LanguageEntity.builder().name(languageName)
                                    .build()).build()).build();
        }
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .challengeType(type).statement("s").build();
        this.challenge = challenge;
        this.aiPolicy = aiPolicy;
        this.llmAllowed = llmAllowed;
        this.attempts = mock(AttemptJpaRepository.class);
        useAttempt(null);
        PersistedOrganizationLookup lookup = mock(PersistedOrganizationLookup.class);
        when(lookup.ofAttempt(ATTEMPT)).thenReturn(Optional.of(ORGANIZATION));
        this.references = mock(TutorReferenceSolutionResolver.class);
        when(references.resolve(any())).thenAnswer(call -> call.getArgument(0));
        this.policies = new AssistancePolicy(props, JSON);
        this.service = new AssistantService(attempts, mock(OrganizationAccess.class), lookup, store,
                new OpenAiRequestParser(JSON), policies, new ContextSanitizer(props, policies), llm,
                new TutorAiEvidenceRecorder(sink), new AssistantEvidence(sink), references, props,
                clock);
    }

    private final PracticalChallengeEntity challenge;
    private final String aiPolicy;
    private final boolean llmAllowed;

    /**
     * Freezes a usage budget in the attempt, as the attempt would carry it when it opened.
     * @param maxTurns turn limit, or null
     */
    void useAttempt(Integer maxTurns) {
        this.attempt = AttemptEntity.builder().id(ATTEMPT).practicalChallenge(challenge).studentId(STUDENT)
                .courseCohortId("b1b54a05-0000-4000-8000-000000000004").llmAllowed(llmAllowed).aiPolicy(aiPolicy)
                .attemptMode("PRACTICE").assistantMaxTurns(maxTurns).build();
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt));
    }

    static AssistantProperties properties(boolean allowSocratic, boolean streaming, int maxRequestBytes) {
        return properties(allowSocratic, streaming, maxRequestBytes, 60000);
    }

    static AssistantProperties properties(boolean allowSocratic, boolean streaming, int maxRequestBytes,
            long maxTokensPerTurn) {
        return new AssistantProperties(allowSocratic, streaming, "tpi-assistant", maxRequestBytes, 200, 60000,
                200000, List.of("read_file", "list_dir", "search"),
                List.of("read_file", "list_dir", "search", "apply_patch", "create_file", "run_in_terminal"),
                maxTokensPerTurn, Duration.ofMinutes(5), 5, null, null, 20000);
    }

    // Shared caps far away; ASSISTED: 2000 tokens, 5m, 600 bytes; AGENT: 5000 tokens, 10m, 4096 bytes.
    // SOCRATIC_TUTOR keeps the shared caps (60000 tokens, 5m, 524288 bytes). Steps are never capped.
    static AssistantProperties levelled(boolean allowSocratic, boolean streaming) {
        return new AssistantProperties(allowSocratic, streaming, "tpi-assistant", 524288, 200, 60000, 200000,
                List.of("read_file", "list_dir", "search"),
                List.of("read_file", "list_dir", "search", "apply_patch", "create_file", "run_in_terminal"), 60000,
                Duration.ofMinutes(5), 5, null,
                new AssistantProperties.Levels(new AssistantProperties.Level(2000L, null, 600),
                        new AssistantProperties.Level(5000L, Duration.ofMinutes(10), 4096)), 20000);
    }

    static AssistantKit of(String aiPolicy) {
        return new AssistantKit(aiPolicy, true, properties(false, false, 524288));
    }

    List<String> types() {
        return events.stream().map(Event::type).toList();
    }

    Event first(String type) {
        return events.stream().filter(event -> event.type().equals(type)).findFirst().orElseThrow();
    }

    static String body(String userText, String... toolNames) {
        StringBuilder tools = new StringBuilder();
        for (String name : toolNames) {
            tools.append(tools.isEmpty() ? "" : ",").append("{\"type\":\"function\",\"function\":{\"name\":\"")
                    .append(name).append("\"}}");
        }
        return "{\"model\":\"tpi-assistant\",\"stream\":false,\"messages\":[{\"role\":\"system\",\"content\":"
                + "\"Copilot system prompt\"},{\"role\":\"user\",\"content\":" + JSON.writeValueAsString(userText)
                + "}],\"tools\":[" + tools + "],\"tool_choice\":\"auto\"}";
    }

    /** A clock the test moves. */
    static final class AdjustableClock extends Clock {
        private Instant now;

        AdjustableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration amount) {
            now = now.plus(amount);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    /** Scriptable llm. */
    static final class FakeLlm implements AssistantLlmClient {
        int calls;
        StepCall lastCall;
        AssistantStepResult result = new AssistantStepResult("step_7c9e", "Use entrySet().", List.of(
                new CodeFragment("java", 1, "sha256:9f2a", "sha256:11bc")), List.of(), "asks_how_to", "stop",
                new AssistantStepResult.Usage(812, 96, 4210));
        RuntimeException failure;
        Runnable onStep = () -> { };
        List<StreamEvent> streamEvents = new ArrayList<>();
        final List<String> cancelled = new ArrayList<>();

        @Override
        public AssistantStepResult step(StepCall call) {
            calls++;
            lastCall = call;
            onStep.run();
            if (failure != null) {
                throw failure;
            }
            return result;
        }

        @Override
        public void stream(StepCall call, Consumer<StreamEvent> events) {
            calls++;
            lastCall = call;
            if (failure != null) {
                throw failure;
            }
            streamEvents.forEach(events);
        }

        @Override
        public void cancel(UUID organizationId, String stepId) {
            cancelled.add(stepId);
        }

        void toolCall(String name, String arguments) {
            result = new AssistantStepResult("step_7c9e", "Applying.", List.of(), List.of(new ToolCall("call_1",
                    name, arguments)), "other", "tool_calls", new AssistantStepResult.Usage(100, 20, 10));
        }
    }

    /** Store in memory. */
    static final class InMemoryStore implements AssistantStepStore {
        final Map<String, Step> steps = new java.util.concurrent.ConcurrentHashMap<>();
        final Map<String, Turn> turns = new HashMap<>();
        final Map<String, String> attemptOf = new java.util.concurrent.ConcurrentHashMap<>();
        final Map<String, Boolean> startsTurn = new java.util.concurrent.ConcurrentHashMap<>();

        @Override
        public boolean reserve(Step step, String attemptId, boolean starts) {
            String id = step.sessionId() + "/" + step.idempotencyKey();
            boolean reserved = reserve(step, attemptId);
            if (reserved) {
                attemptOf.put(id, attemptId);
                startsTurn.put(id, starts);
            }
            return reserved;
        }

        @Override
        public boolean hasCountedStepOfTurn(String attemptId, UUID turnId) {
            return steps.entrySet().stream().anyMatch(entry -> attemptId.equals(attemptOf.get(entry.getKey()))
                    && turnId.equals(entry.getValue().turnId()) && (entry.getValue().status() == Status.PENDING
                    || entry.getValue().status() == Status.DONE || entry.getValue().status() == Status.ERASED));
        }

        @Override
        public BudgetUsage budgetUsage(String attemptId) {
            int counted = 0;
            int started = 0;
            for (Map.Entry<String, Step> entry : steps.entrySet()) {
                Status status = entry.getValue().status();
                if (attemptId.equals(attemptOf.get(entry.getKey())) && (status == Status.PENDING
                        || status == Status.DONE || status == Status.ERASED)) {
                    counted++;
                    if (Boolean.TRUE.equals(startsTurn.get(entry.getKey()))) {
                        started++;
                    }
                }
            }
            return new BudgetUsage(counted, started, 0);
        }

        @Override
        public boolean reserve(Step step, String attemptId) {
            return steps.putIfAbsent(step.sessionId() + "/" + step.idempotencyKey(), step) == null;
        }

        @Override
        public Optional<Step> find(UUID sessionId, UUID key) {
            return Optional.ofNullable(steps.get(sessionId + "/" + key));
        }

        @Override
        public Optional<Step> findByStepId(UUID sessionId, String stepId) {
            return steps.values().stream().filter(step -> stepId.equals(step.stepId())
                    || stepId.equals(step.llmStepId()) || stepId.equals(step.idempotencyKey().toString()))
                    .findFirst();
        }

        @Override
        public void finish(UUID sessionId, UUID key, Status status, String stepId, String llmStepId,
                String response) {
            Step old = steps.get(sessionId + "/" + key);
            steps.put(sessionId + "/" + key, new Step(sessionId, key, old.requestHash(), status, stepId,
                    llmStepId == null ? old.llmStepId() : llmStepId, response, old.organizationId(), old.turnId()));
        }

        @Override
        public void attachLlmStep(UUID sessionId, UUID key, String llmStepId) {
            Step old = steps.get(sessionId + "/" + key);
            steps.put(sessionId + "/" + key, new Step(sessionId, key, old.requestHash(), old.status(), old.stepId(),
                    llmStepId, old.response(), old.organizationId(), old.turnId()));
        }

        @Override
        public Optional<Turn> turn(UUID sessionId, UUID turnId) {
            return Optional.ofNullable(turns.get(sessionId + "/" + turnId));
        }

        @Override
        public void addToTurn(UUID sessionId, UUID turnId, String attemptId, UUID organizationId, StepUsage usage,
                Instant stepStartedAt, Instant now) {
            long promptTokens = usage.promptTokens();
            long completionTokens = usage.completionTokens();
            long cachedTokens = usage.cachedTokens();
            int toolCalls = usage.toolCalls();
            Turn old = turns.get(sessionId + "/" + turnId);
            long tokens = promptTokens + completionTokens;
            turns.put(sessionId + "/" + turnId, old == null
                    ? new Turn(1, tokens, toolCalls, stepStartedAt, null, promptTokens, completionTokens, cachedTokens)
                    : new Turn(old.steps() + 1, old.tokens() + tokens, old.toolCalls() + toolCalls,
                            old.startedAt(), old.finishedReason(), old.promptTokens() + promptTokens,
                            old.completionTokens() + completionTokens, old.cachedTokens() + cachedTokens));
        }

        @Override
        public boolean finishTurn(UUID sessionId, UUID turnId, String reason) {
            Turn old = turns.get(sessionId + "/" + turnId);
            if (old == null || old.finishedReason() != null) {
                return false;
            }
            turns.put(sessionId + "/" + turnId, new Turn(old.steps(), old.tokens(), old.toolCalls(),
                    old.startedAt(), reason, old.promptTokens(), old.completionTokens(), old.cachedTokens()));
            return true;
        }
    }

    static AssistantException expect(Runnable action) {
        try {
            action.run();
        } catch (AssistantException failure) {
            return failure;
        }
        throw new AssertionError("an AssistantException was expected");
    }
}
