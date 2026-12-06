package ar.edu.utn.frc.tup.p4.assistant.application;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AiPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptMode;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.StudentKeyMode;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantException;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantLlmClient;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantMessage;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantRequest;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepResult;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepStore;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantTool;
import ar.edu.utn.frc.tup.p4.assistant.domain.CodeFragment;
import ar.edu.utn.frc.tup.p4.assistant.domain.StudentKeyModeSource;
import ar.edu.utn.frc.tup.p4.assistant.domain.ToolCall;
import ar.edu.utn.frc.tup.p4.assistant.infrastructure.AssistantProperties;
import ar.edu.utn.frc.tup.p4.composition.application.ChallengeLanguage;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptOwnership;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorAiEvidenceRecorder;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorReferenceSolutionResolver;
import ar.edu.utn.frc.tup.p4.tutor.domain.AiIntentClassifier;
import ar.edu.utn.frc.tup.p4.tutor.domain.AiRequestEvidence;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Use case of {@code POST .../assessment/sessions/{sessionId}/ai/completions}. It admits the request by the policy
 * frozen in the attempt (the llm service is not called for NONE or for a SOCRATIC_TUTOR the endpoint does not
 * serve), replays a step with the same {@code Idempotency-Key}, removes every tool the policy does not allow,
 * sanitises the context, records {@code AI_REQUEST} before the call and {@code AI_RESPONSE} after it, filters the
 * tool calls and the text of the answer, and applies the caps of an agent turn.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.TooManyFields", "PMD.ExcessiveImports",
        "PMD.CognitiveComplexity", "PMD.AssignmentInOperand", "PMD.AvoidInstanceofChecksInCatchClause",
        "PMD.CommentRequired", "PMD.AvoidStringBufferField", "PMD.AvoidDuplicateLiterals"})
public class AssistantService {

    /** Slug of a policy denial. */
    public static final String POLICY_DENIED = "ai-policy-denied";

    /** Slug of a stream request while streaming is off. */
    public static final String STREAM_NOT_AVAILABLE = "ai-stream-not-available";

    /** Slug of a reused idempotency key. */
    public static final String IDEMPOTENCY_CONFLICT = "ai-idempotency-conflict";

    /** Slug of a failure of the llm service. */
    public static final String UPSTREAM_ERROR = "ai-upstream-error";

    /** Slug of a step cut by the token cap. */
    private static final String TOKEN_CAP_REACHED = "ai-token-cap-reached";

    /** Slug of a quota rejection. */
    public static final String QUOTA_EXCEEDED = "ai-quota-exceeded";

    /** Header that names the user turn of a step. */
    private static final String TURN_HEADER = "X-AI-Turn-Id";

    /**
     * Policies whose steps must name their turn: the per-turn caps (steps, tokens, duration) only hold when the
     * turn is known. A client can still mint a new turn id per request, so the caps bound one agent loop, not the
     * total spend of a session.
     */
    private static final Set<AiPolicy> TURN_REQUIRED = Set.of(AiPolicy.ASSISTED, AiPolicy.AGENT);

    /** Longest question kept in the request evidence. */
    private static final int MAX_EVIDENCE_MESSAGE = 4000;

    /** HTTP status 403. */
    private static final int FORBIDDEN = 403;

    /** HTTP status 409. */
    private static final int CONFLICT = 409;

    /** HTTP status 503. */
    private static final int SERVICE_UNAVAILABLE = 503;

    /** Student key mode of an attempt whose course policy was not read yet. */
    private static final String UNRESOLVED_MODE = "UNRESOLVED";

    /** Seconds a client waits before retrying an unresolved mode. */
    private static final String RETRY_AFTER_SECONDS = "5";

    /** HTTP status 502. */
    private static final int BAD_GATEWAY = 502;

    /** HTTP status 413. */
    private static final int TOO_LARGE = 413;

    /** HTTP status 400. */
    private static final int BAD_REQUEST = 400;

    /** Characters of the idempotency key used to name a step the llm service did not name. */
    private static final int STEP_SUFFIX = 8;

    /** Member of the stream events that holds the step id. */
    private static final String STEP_ID = "step_id";

    /** Error code of a failure of the student key. */
    private static final String STUDENT_KEY_CODE = "LLM_STUDENT_KEY";

    /** Name of the error event of the stream. */
    private static final String ERROR_EVENT = "error";

    /** Finish reason of a stream the llm service ended with a failure. */
    private static final String FINISH_ERROR = "error";

    /** Member and event name of a tool call. */
    private static final String TOOL_CALL = "tool_call";

    /** Member of the stream events that holds the finish reason. */
    private static final String FINISH_REASON = "finish_reason";

    /** Finish reason that asks the client to run tools. */
    private static final String TOOL_CALLS = "tool_calls";

    /** Finish reason of a final answer. */
    private static final String STOP = "stop";

    /** Denial reason of a turn that would exceed the turn budget of the attempt. */
    public static final String TURN_BUDGET = "TURN_BUDGET";

    /** Most budget denials remembered for the once-per-attempt-and-reason evidence before the memory is cleared. */
    private static final int MAX_REMEMBERED_DENIALS = 10_000;

    /** Member of a tool call that tells whether the policy lets it run. */
    private static final String ALLOWED = "allowed";

    /** Member of a denied tool call with the policy reason. */
    private static final String REASON = "reason";

    /** Attempts. */
    private final AttemptJpaRepository attempts;

    /** Organization ownership of the attempt. */
    private final OrganizationAccess organizationAccess;

    /** Persisted organization of an attempt. */
    private final PersistedOrganizationLookup organizations;

    /** Steps and turns. */
    private final AssistantStepStore store;

    /** Request parser. */
    private final OpenAiRequestParser parser;

    /** Policy rules. */
    private final AssistancePolicy policies;

    /** Context filter. */
    private final ContextSanitizer sanitizer;

    /** LLM client. */
    private final AssistantLlmClient llm;

    /** AI_REQUEST and AI_RESPONSE writer. */
    private final TutorAiEvidenceRecorder requests;

    /** Other assistant events. */
    private final AssistantEvidence evidence;

    /** Reference solution, for leak detection. */
    private final TutorReferenceSolutionResolver references;

    /** Configuration. */
    private final AssistantProperties properties;

    /** Time source. */
    private final Clock clock;

    /** Cancel flags of the streams that run in this instance, by idempotency key. */
    private final Map<UUID, AtomicBoolean> running = new ConcurrentHashMap<>();

    /** Runs the budget check and the reservation of a step in one transaction; none unless wired. */
    private TransactionOperations transactions = TransactionOperations.withoutTransaction();

    /** Attempt and reason of the budget denials already written to the evidence (once per attempt and reason). */
    private final Set<String> budgetDenials = ConcurrentHashMap.newKeySet();

    /** Course mode lookup, used only to resolve an attempt that opened with an unresolved mode. */
    private StudentKeyModeSource studentKeyModes;

    /** Stack of the attempt, the source of the workspace context; absent when no environment is wired. */
    private ChallengeEnvironmentPort environment;

    /**
     * Sets the course mode lookup.
     * @param source the lookup
     */
    @Autowired(required = false)
    public void setStudentKeyModes(StudentKeyModeSource source) {
        this.studentKeyModes = source;
    }

    /**
     * Wires the transaction that serializes the budget check and the reservation of a step by attempt. Optional, so
     * isolated tests can build the service without a database.
     * @param transactionManager the transaction manager of the application
     */
    @Autowired(required = false)
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        this.transactions = new TransactionTemplate(transactionManager);
    }

    /**
     * Sets the source of the workspace context.
     * @param source the port that gives the stack the desktop runs the attempt with
     */
    @Autowired(required = false)
    public void setEnvironment(ChallengeEnvironmentPort source) {
        this.environment = source;
    }

    // The ASSISTED and AGENT levels get the structure of the workspace after the platform prompt. SOCRATIC_TUTOR
    // does not: it answers with questions only and the block is guidance for answers that show how to run things.
    // A stack that cannot be built here never fails the step: the prompt goes without the block.
    private String withWorkspaceContext(AiPolicy level, AttemptEntity attempt, String prompt) {
        if (environment == null || level != AiPolicy.ASSISTED && level != AiPolicy.AGENT) {
            return prompt;
        }
        try {
            return WorkspaceContext.of(environment.stackOf(attempt)).map(block -> prompt + "\n\n" + block)
                    .orElse(prompt);
        } catch (RuntimeException unreadable) {
            log.debug("The workspace context of attempt {} could not be built: {}", attempt.getId(),
                    unreadable.getClass().getSimpleName());
            return prompt;
        }
    }

    /**
     * A step admitted by the policy and ready to run.
     *
     * @param principal who asks
     * @param key idempotency key
     * @param turnId turn, or null
     * @param level policy that applies to this step (lowered when the turn reached a cap)
     * @param request parsed request
     * @param call what goes to the llm service
     * @param organizationId owner of the attempt
     * @param attemptId attempt
     * @param replay stored answer to return instead of running, or null
     * @param startedAt the moment the step was prepared, where its turn starts when it is the first step
     * @param budget usage budget of the attempt including this step, or null when the attempt has none
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public record Prepared(SessionPrincipal principal, UUID key, UUID turnId, AiPolicy level,
            AssistantRequest request, AssistantLlmClient.StepCall call, UUID organizationId, String attemptId,
            String replay, Instant startedAt, AiBudget budget) {
    }


    /**
     * Receiver of the events of a streamed step.
     */
    public interface EventSink {

        /**
         * Sends one event to the client.
         * @param event event name
         * @param data event data
         */
        void send(String event, ObjectNode data);
    }

    /**
     * Tells whether a body asks for a stream, without admitting the step.
     * @param body raw request body
     * @return the {@code stream} flag
     */
    public boolean requestedStream(String body) {
        return parser.parse(body).stream();
    }

    /**
     * Runs a step and returns the OpenAI-shaped answer.
     * @param principal who asks
     * @param key idempotency key
     * @param turnId turn, or null
     * @param body raw request body
     * @return the JSON answer, the stored one on a replay
     */
    public String complete(SessionPrincipal principal, UUID key, UUID turnId, String body) {
        Prepared prepared = prepare(principal, key, turnId, body, false);
        if (prepared.replay() != null) {
            return prepared.replay();
        }
        AssistantStepResult result;
        try {
            result = llm.step(prepared.call());
        } catch (AssistantException failure) {
            fail(prepared, failure);
            throw failure;
        } catch (RuntimeException failure) {
            AssistantException wrapped = new AssistantException(BAD_GATEWAY, UPSTREAM_ERROR,
                    "The AI service is not available", null, failure);
            fail(prepared, wrapped);
            throw wrapped;
        }
        Finished finished = finish(prepared, result, result.content(), result.toolCalls(), result.codeFragments());
        ObjectNode answer = answer(prepared, finished, result);
        String text = answer.toString();
        store.finish(prepared.principal().sessionId(), prepared.key(), AssistantStepStore.Status.DONE,
                finished.stepId(), result.stepId(), text);
        return text;
    }

    /**
     * Reads the usage budget of the attempt of a session, for the headers of a step that just finished.
     * @param principal who asked
     * @return the budget including every step so far, or null when the attempt has none
     */
    public AiBudget budgetAfter(SessionPrincipal principal) {
        return attempts.findByIdWithChallenge(principal.attemptId()).map(this::budgetOf).orElse(null);
    }

    /**
     * Admits a step: loads the attempt, applies the policy, reserves the idempotency key, filters the tools and
     * the context and records {@code AI_REQUEST}.
     * @param principal who asks
     * @param key idempotency key
     * @param turnId turn, required for ASSISTED and AGENT (null is a 400 {@code ai-request-invalid})
     * @param body raw request body
     * @param streaming whether the caller serves a stream
     * @return the step ready to run, or a replay
     */
    @SuppressWarnings("PMD.CyclomaticComplexity")
    public Prepared prepare(SessionPrincipal principal, UUID key, UUID turnId, String body, boolean streaming) {
        AttemptEntity attempt = loadAttempt(principal);
        AiPolicy policy = AiPolicy.fromAttempt(attempt);
        Optional<String> denial = policies.admission(policy);
        if (denial.isPresent()) {
            evidence.denied(principal.sessionId(), policy.name(), denial.get(), null);
            throw new AssistantException(FORBIDDEN, POLICY_DENIED, "The AI policy of this attempt does not allow "
                    + "this endpoint");
        }
        if (body.getBytes(StandardCharsets.UTF_8).length > properties.maxRequestBytes(policy)) {
            throw new AssistantException(TOO_LARGE, "ai-request-too-large",
                    "The request is larger than the configured limit");
        }
        AssistantRequest request = parser.parse(body);
        if (turnId == null && TURN_REQUIRED.contains(policy)) {
            // Without a turn the per-turn caps cannot apply, so the policies that run tools need one.
            throw new AssistantException(BAD_REQUEST, OpenAiRequestParser.INVALID, TURN_HEADER
                    + " header is required for the " + policy.name() + " policy");
        }
        if (request.stream() && (!streaming || !properties.streamingEnabled())) {
            throw new AssistantException(BAD_REQUEST, STREAM_NOT_AVAILABLE, "Streaming is not available");
        }
        UUID organizationId = organizationOf(attempt);
        if (TURN_REQUIRED.contains(policy) && store.find(principal.sessionId(), key).isEmpty()) {
            // Before the key is reserved: a retry of a rejected step gets the same answer, not a failed key. A
            // replay of a step that already ran still answers what it stored.
            rejectAtCap(principal, policy, turnId);
        }
        // Before the key is reserved: a 503 must leave the key free so the retry runs the step.
        String keyMode = resolvedMode(attempt, organizationId);
        String hash = ContextSanitizer.sha256(body);
        AssistantStepStore.Step stored = new AssistantStepStore.Step(principal.sessionId(), key, hash,
                AssistantStepStore.Status.PENDING, null, null, null, organizationId, turnId);
        if (!reserve(principal, attempt, stored, !isContinuation(request))) {
            return new Prepared(principal, key, turnId, policy, request, null, organizationId, attempt.getId(),
                    replayOf(principal.sessionId(), key, hash), clock.instant(), budgetOf(attempt));
        }
        try {
            return admit(principal, stored, attempt, policy, request, keyMode);
        } catch (RuntimeException failure) {
            // The reserved step never reaches the model: free it, because a PENDING step counts as a used turn.
            // A terminal state cannot be overwritten, so a step that was already finished stays as it is.
            store.finish(principal.sessionId(), key, AssistantStepStore.Status.FAILED, null, null, null);
            throw failure;
        }
    }

    private Prepared admit(SessionPrincipal principal, AssistantStepStore.Step stored, AttemptEntity attempt,
            AiPolicy policy, AssistantRequest request, String keyMode) {
        UUID key = stored.idempotencyKey();
        UUID turnId = stored.turnId();
        UUID organizationId = stored.organizationId();
        AiPolicy level = levelOf(principal, policy, turnId);
        AssistancePolicy.ToolFilter tools = policies.filterTools(level, request.tools());
        deniedTools(principal, level, tools);
        String expected = expectedSolution(attempt);
        String prompt = withWorkspaceContext(level, attempt, policies.systemPrompt(level));
        ContextSanitizer.Sanitized context = sanitizer.sanitize(level, prompt, request.messages(), expected);
        requestEvidence(principal, key, turnId, attempt, level, request, context);
        AssistantLlmClient.StepCall call = new AssistantLlmClient.StepCall(organizationId, level.name(),
                context.messages(), tools.allowed(), expected, attempt.getId(), attempt.getStudentId(),
                attempt.getCourseCohortId(), AttemptMode.of(attempt.getAttemptMode()).name(), languageOf(attempt),
                key, turnId == null ? null : turnId.toString(), keyMode, tokenCapOf(attempt, level));
        return new Prepared(principal, key, turnId, level, request, call, organizationId, attempt.getId(), null,
                clock.instant(), budgetOf(attempt));
    }

    // Reserves the step. An attempt without a usage budget reserves as it always did. With a budget, the check and
    // the reservation run in one transaction that holds the attempt row lock, so two concurrent steps cannot both
    // take the last slot. A key that already exists is a replay: it is neither counted again nor rejected. A turn is
    // identified by its turn id inside the attempt: the step starts a turn when no counted step of the attempt has
    // that turn id. Without a turn id the role of the last message decides (a user message starts a turn).
    private boolean reserve(SessionPrincipal principal, AttemptEntity attempt, AssistantStepStore.Step stored,
            boolean roleStartsTurn) {
        if (!AssistantBudgetReader.hasBudget(attempt)) {
            // Exactly as before: no turn mark is written for an attempt that has no budget to count.
            return store.reserve(stored, attempt.getId());
        }
        String outcome = transactions.execute(status -> {
            attempts.findByIdForUpdate(attempt.getId());
            if (store.find(stored.sessionId(), stored.idempotencyKey()).isPresent()) {
                return null;
            }
            boolean startsTurn = stored.turnId() == null ? roleStartsTurn
                    : !store.hasCountedStepOfTurn(attempt.getId(), stored.turnId());
            AssistantStepStore.BudgetUsage usage = store.budgetUsage(attempt.getId());
            if (startsTurn && attempt.getAssistantMaxTurns() != null
                    && usage.turns() >= attempt.getAssistantMaxTurns()) {
                return TURN_BUDGET;
            }
            return store.reserve(stored, attempt.getId(), startsTurn) ? "" : null;
        });
        if (outcome == null) {
            return false;
        }
        if (!outcome.isEmpty()) {
            rejectBudget(principal, attempt, outcome);
        }
        return true;
    }

    // The evidence of a budget rejection is written once per attempt and reason, so a client that keeps asking does
    // not add events; the rejection itself is the same 403 every time. Nothing was reserved.
    private void rejectBudget(SessionPrincipal principal, AttemptEntity attempt, String reason) {
        if (budgetDenials.size() >= MAX_REMEMBERED_DENIALS) {
            budgetDenials.clear();
        }
        if (budgetDenials.add(attempt.getId() + "/" + reason)) {
            evidence.denied(principal.sessionId(), AiPolicy.fromAttempt(attempt).name(), reason, null);
        }
        throw AssistantException.withReason(FORBIDDEN, POLICY_DENIED, "The turn budget of this attempt is used up",
                reason);
    }

    // The usage budget after the step, or null when the attempt has none (no header, no field).
    private AiBudget budgetOf(AttemptEntity attempt) {
        return new AssistantBudgetReader(attempts, store).of(attempt).orElse(null);
    }

    private static String languageOf(AttemptEntity attempt) {
        try {
            // The contract of the llm service names the language in lowercase ("java").
            return ChallengeLanguage.of(attempt.getPracticalChallenge()).map(language -> language.name()
                    .toLowerCase(java.util.Locale.ROOT)).orElse(null);
        } catch (RuntimeException unreadable) {
            // The language only helps the model: a catalog that cannot be read here (a lazy association outside a
            // session) sends none instead of failing the step.
            log.debug("The language of attempt {} could not be read: {}", attempt.getId(),
                    unreadable.getClass().getSimpleName());
            return null;
        }
    }

    // The token cap frozen when the attempt opened for the level of this step, or null when none was frozen.
    private static Integer tokenCapOf(AttemptEntity attempt, AiPolicy level) {
        return switch (level) {
            case SOCRATIC_TUTOR -> attempt.getSocraticTutorMaxTokens();
            case ASSISTED -> attempt.getAssistedMaxTokens();
            case AGENT -> attempt.getAgentMaxTokens();
            default -> null;
        };
    }

    // An attempt that opened without a mode (the lookup failed) resolves it on first use and stores it once. While
    // it cannot be resolved the step is a retryable 503: the platform key is never assumed.
    private String resolvedMode(AttemptEntity attempt, UUID organizationId) {
        if (!UNRESOLVED_MODE.equals(attempt.getStudentKeyMode())) {
            return StudentKeyMode.of(attempt.getStudentKeyMode()).name();
        }
        // The student key only exists in practice: a non-practice attempt never waits for the course lookup.
        StudentKeyMode mode = AttemptMode.of(attempt.getAttemptMode()) != AttemptMode.PRACTICE
                ? StudentKeyMode.SYSTEM_ONLY : practiceModeOf(attempt, organizationId);
        if (mode == null || mode == StudentKeyMode.UNRESOLVED) {
            throw unresolved(null);
        }
        if (attempts.resolveStudentKeyMode(attempt.getId(), mode.name()) > 0) {
            return mode.name();
        }
        // Another request stored it first: the stored value wins.
        StudentKeyMode stored = attempts.findByIdWithChallenge(attempt.getId())
                .map(row -> StudentKeyMode.of(row.getStudentKeyMode())).orElse(StudentKeyMode.UNRESOLVED);
        if (stored == StudentKeyMode.UNRESOLVED) {
            throw unresolved(null);
        }
        return stored.name();
    }

    private StudentKeyMode practiceModeOf(AttemptEntity attempt, UUID organizationId) {
        if (studentKeyModes == null) {
            return StudentKeyMode.UNRESOLVED;
        }
        try {
            return studentKeyModes.practiceMode(organizationId, attempt.getCourseCohortId());
        } catch (RuntimeException failure) {
            throw unresolved(failure);
        }
    }

    private static AssistantException unresolved(Throwable cause) {
        return new AssistantException(SERVICE_UNAVAILABLE, "ai-student-key-unresolved",
                "The key mode of the course is not available yet; retry shortly", RETRY_AFTER_SECONDS, cause);
    }

    private AttemptEntity loadAttempt(SessionPrincipal principal) {
        AttemptEntity attempt = attempts.findByIdWithChallenge(principal.attemptId())
                .orElseThrow(() -> new AttemptNotFoundException(principal.attemptId()));
        organizationAccess.requireAttempt(attempt);
        if (!AttemptOwnership.isOwner(attempt, principal.studentId())) {
            throw new AssistantException(FORBIDDEN, "forbidden", "The caller does not own the attempt");
        }
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new AssistantException(CONFLICT, "ai-attempt-not-active", "The attempt is not in progress");
        }
        return attempt;
    }

    private UUID organizationOf(AttemptEntity attempt) {
        if (attempt.getOrganizationId() != null) {
            return attempt.getOrganizationId();
        }
        return organizations.ofAttempt(attempt.getId()).orElseThrow(() -> new AssistantException(BAD_GATEWAY,
                UPSTREAM_ERROR, "The attempt has no organization"));
    }

    private String replayOf(UUID sessionId, UUID key, String hash) {
        AssistantStepStore.Step existing = store.find(sessionId, key).orElseThrow();
        if (!existing.requestHash().equals(hash)) {
            throw new AssistantException(CONFLICT, IDEMPOTENCY_CONFLICT,
                    "The Idempotency-Key was used with a different request");
        }
        if (existing.status() == AssistantStepStore.Status.DONE && existing.response() != null) {
            return existing.response();
        }
        if (existing.status() == AssistantStepStore.Status.ERASED) {
            // The erased answer is never replayed; the existing conflict slug of contract 06 tells the client to
            // use a new key, so no client needs a new error code.
            throw new AssistantException(CONFLICT, IDEMPOTENCY_CONFLICT,
                    "The answer of this step was erased; retry with a new Idempotency-Key");
        }
        if (existing.status() == AssistantStepStore.Status.CANCELLED) {
            // Same answer after an explicit cancel and after a dropped stream: the step will never finish.
            throw new AssistantException(CONFLICT, IDEMPOTENCY_CONFLICT,
                    "The step was cancelled; retry with a new Idempotency-Key");
        }
        if (existing.status() == AssistantStepStore.Status.FAILED) {
            throw new AssistantException(BAD_GATEWAY, UPSTREAM_ERROR,
                    "The step failed; retry with a new Idempotency-Key");
        }
        throw new AssistantException(CONFLICT, IDEMPOTENCY_CONFLICT, "The step is still in progress or has no stored "
                + "answer");
    }

    // Lowers an agent to ASSISTED for a turn that reached the AGENT token or time cap or already ended. The step that
    // discovers the cap is still answered, lowered, and ends the turn with cap; every later step of that turn is
    // rejected by rejectAtCap before it gets here, so the cap really stops the turn.
    private AiPolicy levelOf(SessionPrincipal principal, AiPolicy policy, UUID turnId) {
        if (policy != AiPolicy.AGENT || turnId == null) {
            return policy;
        }
        Optional<AssistantStepStore.Turn> turn = store.turn(principal.sessionId(), turnId);
        if (turn.isEmpty()) {
            return policy;
        }
        AssistantStepStore.Turn state = turn.get();
        Instant now = clock.instant();
        if (state.finishedReason() == null && !reached(state, properties.turnCaps(policy), now)) {
            return policy;
        }
        if (!AssistantEvidence.CAP.equals(state.finishedReason())) {
            // A turn already ended with cap was denied by the step that ended it (only a concurrent step gets here).
            evidence.denied(principal.sessionId(), policy.name(), AssistancePolicy.TURN_CAP, null);
        }
        if (store.finishTurn(principal.sessionId(), turnId, AssistantEvidence.CAP)) {
            evidence.turnFinished(principal.sessionId(), turnId, state, now, AssistantEvidence.CAP);
        }
        return AiPolicy.ASSISTED;
    }

    // Rejects a step whose turn reached its cap; a new question opens a new turn. ASSISTED is rejected as soon as the
    // turn reaches one of the ASSISTED caps. AGENT is rejected once the turn was ended with cap: the step that reached
    // the AGENT cap was still answered, lowered to ASSISTED (levelOf). The evidence (AI_POLICY_DENIED(TURN_CAP) and
    // AI_TURN_FINISHED(cap)) is written once, by the step that ends the turn, so a client retrying in a loop does not
    // add events.
    private void rejectAtCap(SessionPrincipal principal, AiPolicy policy, UUID turnId) {
        Optional<AssistantStepStore.Turn> turn = store.turn(principal.sessionId(), turnId);
        if (turn.isEmpty()) {
            return;
        }
        if (policy == AiPolicy.AGENT) {
            if (AssistantEvidence.CAP.equals(turn.get().finishedReason())) {
                throw turnCapReached();
            }
            return;
        }
        Instant now = clock.instant();
        if (!reached(turn.get(), properties.turnCaps(AiPolicy.ASSISTED), now)) {
            return;
        }
        if (store.finishTurn(principal.sessionId(), turnId, AssistantEvidence.CAP)) {
            evidence.denied(principal.sessionId(), AiPolicy.ASSISTED.name(), AssistancePolicy.TURN_CAP, null);
            evidence.turnFinished(principal.sessionId(), turnId, turn.get(), now, AssistantEvidence.CAP);
        }
        throw turnCapReached();
    }

    private static AssistantException turnCapReached() {
        return AssistantException.withReason(FORBIDDEN, POLICY_DENIED, "This turn reached its limit; ask a new "
                + "question to start a new turn", AssistancePolicy.TURN_CAP);
    }

    // The steps of a turn are not capped (only counted): its tokens and its time are what stop a turn that loops.
    private static boolean reached(AssistantStepStore.Turn state, AssistantProperties.TurnCaps caps, Instant now) {
        return state.tokens() >= caps.maxTokens()
                || Duration.between(state.startedAt(), now).compareTo(caps.maxDuration()) >= 0;
    }

    private void deniedTools(SessionPrincipal principal, AiPolicy level, AssistancePolicy.ToolFilter tools) {
        int written = 0;
        for (String name : tools.deniedNames()) {
            if (written++ >= properties.maxDeniedEventsPerRequest()) {
                break;
            }
            evidence.denied(principal.sessionId(), level.name(), AssistancePolicy.TOOL_NOT_ALLOWED, name);
        }
    }

    private String expectedSolution(AttemptEntity attempt) {
        try {
            return references.resolve(new TutorMessageCommand(attempt.getId(),
                    attempt.getPracticalChallenge().getId(), attempt.getCourseCohortId(), attempt.getStudentId(),
                    "", null)).expectedSolution();
        } catch (RuntimeException failure) {
            throw new AssistantException(BAD_GATEWAY, UPSTREAM_ERROR, "The reference of the exercise is not usable",
                    null, failure);
        }
    }

    // The last user message, as the student wrote it and the editor block the extension put before it.
    private static EditorContextExtractor.Split question(AssistantRequest request) {
        List<AssistantMessage> messages = request.messages();
        for (int index = messages.size() - 1; index >= 0; index--) {
            if (AssistantRequest.USER.equals(messages.get(index).role())) {
                EditorContextExtractor.Split split = EditorContextExtractor.split(messages.get(index).content());
                String text = split.question();
                return new EditorContextExtractor.Split(text.length() > MAX_EVIDENCE_MESSAGE
                        ? text.substring(0, MAX_EVIDENCE_MESSAGE) : text, split.context());
            }
        }
        return new EditorContextExtractor.Split("", null);
    }

    private static boolean isContinuation(AssistantRequest request) {
        List<AssistantMessage> messages = request.messages();
        return !messages.isEmpty() && !AssistantRequest.USER.equals(messages.get(messages.size() - 1).role());
    }

    private void requestEvidence(SessionPrincipal principal, UUID key, UUID turnId, AttemptEntity attempt,
            AiPolicy level, AssistantRequest request, ContextSanitizer.Sanitized context) {
        // A step after the first of a turn answers a tool result: the student text is already in the first step,
        // so it writes no request of its own; its response says it continues the turn.
        if (isContinuation(request)) {
            return;
        }
        EditorContextExtractor.Split split = question(request);
        String question = split.question();
        AiRequestEvidence meta = new AiRequestEvidence(level.name(), AttemptMode.of(attempt.getAttemptMode()).name(),
                null, AiIntentClassifier.classify(question), AiRequestEvidence.CLIENT_ASSISTANT,
                policies.initiator(request), context.contextFiles(), turnId, Boolean.FALSE, split.context());
        try {
            requests.recordRequest(principal.sessionId(), key, null, question, meta);
        } catch (RuntimeException failure) {
            store.finish(principal.sessionId(), key, AssistantStepStore.Status.FAILED, null, null, null);
            throw new AssistantException(BAD_GATEWAY, UPSTREAM_ERROR, "The request could not be recorded", null,
                    failure);
        }
    }

    private void fail(Prepared prepared, AssistantException failure) {
        String failureData = null;
        if (failure.nextTurnSource() != null) {
            failureData = JsonNodeFactory.instance.objectNode().put("reason", failure.reason())
                    .put("next_turn_source", failure.nextTurnSource()).toString();
        }
        store.finish(prepared.principal().sessionId(), prepared.key(), AssistantStepStore.Status.FAILED, null, null,
                failureData);
        requests.recordAssistantRejected(prepared.principal().sessionId(), prepared.key(),
                QUOTA_EXCEEDED.equals(failure.slug()));
        recordBlock(prepared, failure);
        if (prepared.turnId() != null && prepared.level() == AiPolicy.AGENT) {
            endTurn(prepared, AssistantEvidence.ERROR);
        }
    }

    // A step the llm service cut for the token cap or for the unavailable classifier leaves a block in the evidence.
    private void recordBlock(Prepared prepared, AssistantException failure) {
        String assistance = failure.params().get("assistance") instanceof String level && !level.isBlank() ? level
                : prepared.level().name();
        if (TOKEN_CAP_REACHED.equals(failure.slug())) {
            evidence.blocked(prepared.principal().sessionId(), new AssistantEvidence.Block(
                    AssistantEvidence.TOKEN_CAP, assistance, longOf(failure.params().get("used_tokens")),
                    longOf(failure.params().get("cap_tokens")), null));
        } else if (AssistantEvidence.CLASSIFIER_UNAVAILABLE.equals(failure.reason())) {
            evidence.blocked(prepared.principal().sessionId(), new AssistantEvidence.Block(
                    AssistantEvidence.CLASSIFIER_UNAVAILABLE, assistance, null, null,
                    AssistantStepResult.CLASSIFIER_UNAVAILABLE));
        }
    }

    private static Long longOf(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    private void endTurn(Prepared prepared, String reason) {
        UUID sessionId = prepared.principal().sessionId();
        if (store.finishTurn(sessionId, prepared.turnId(), reason)) {
            store.turn(sessionId, prepared.turnId()).ifPresent(turn ->
                    evidence.turnFinished(sessionId, prepared.turnId(), turn, clock.instant(), reason));
        }
    }

    // What the policy let through of a step: the verdict of every requested call, in order, denied ones included.
    private record Finished(String stepId, String text, List<AssistancePolicy.CallVerdict> verdicts,
            String finishReason) {
    }

    // Applies the output rules to an answer, writes its events and updates the turn.
    private Finished finish(Prepared prepared, AssistantStepResult result, String rawText, List<ToolCall> asked,
            List<CodeFragment> fragments) {
        UUID sessionId = prepared.principal().sessionId();
        String stepId = result.stepId() == null || result.stepId().isBlank()
                ? "step_" + prepared.key().toString().replace("-", "").substring(0, STEP_SUFFIX) : result.stepId();
        List<AssistancePolicy.CallVerdict> verdicts = new ArrayList<>();
        int allowedCalls = 0;
        for (ToolCall call : asked) {
            AssistancePolicy.CallVerdict verdict = policies.checkCall(prepared.level(), call);
            evidence.toolCall(sessionId, stepId, prepared.turnId(), toolEvidence(verdict), verdict.allowed());
            verdicts.add(verdict);
            if (verdict.allowed()) {
                allowedCalls++;
            } else {
                evidence.denied(sessionId, prepared.level().name(), verdict.reason(), call.name());
            }
        }
        String text = policies.filterOutput(prepared.level(), rawText);
        boolean keepsCalls = keepsCalls(prepared.level(), verdicts);
        String reason = !keepsCalls ? STOP : result.finishReason() == null ? TOOL_CALLS : result.finishReason();
        requests.recordAssistantResponse(sessionId, prepared.key(), prepared.turnId(),
                new TutorAiEvidenceRecorder.AssistantAnswer(text, result.latencyMs(), stepId,
                        isContinuation(prepared.request()), fragments.stream()
                        .map(fragment -> new TutorAiEvidenceRecorder.CodeFragment(fragment.fingerprint(),
                                fragment.normalizedFingerprint(), fragment.lines())).toList()),
                new TutorAiEvidenceRecorder.TokenUsage(result.promptTokens(), result.completionTokens(),
                        result.cachedTokens()),
                new TutorAiEvidenceRecorder.ResponseLabels(result.intentLabel(), result.guardAction()),
                new TutorAiEvidenceRecorder.Answerer(result.provider(), result.model(), result.credentialScope(),
                        result.skippedKeys().stream().map(key ->
                                new TutorAiEvidenceRecorder.SkippedKey(key.provider(), key.reason())).toList(),
                        result.classifierStatus()));
        if (prepared.turnId() != null) {
            store.addToTurn(sessionId, prepared.turnId(), prepared.attemptId(), prepared.organizationId(),
                    new AssistantStepStore.StepUsage(result.promptTokens(), result.completionTokens(),
                            result.cachedTokens(), allowedCalls),
                    prepared.startedAt(), clock.instant());
            if (STOP.equals(reason) && prepared.level() == AiPolicy.AGENT) {
                endTurn(prepared, AssistantEvidence.END);
            }
        }
        return new Finished(stepId, text, keepsCalls ? List.copyOf(verdicts) : List.of(), reason);
    }

    // A step whose model asked for tools keeps its calls and its finish reason even when the policy denied every
    // call: the client answers each denied call with a refusal and the model can try again, instead of the turn
    // ending with the refusal unsaid. A level that offers no tool at all (SOCRATIC_TUTOR) still drops them and ends
    // with stop: no call could ever pass there, so a retry would only spend a step.
    private boolean keepsCalls(AiPolicy level, List<AssistancePolicy.CallVerdict> verdicts) {
        return verdicts.stream().anyMatch(AssistancePolicy.CallVerdict::allowed)
                || !verdicts.isEmpty() && !policies.allowedTools(level).isEmpty();
    }

    // A tool call of the JSON answer: a denied one carries allowed=false, the policy reason and no arguments.
    private static ObjectNode shownCall(AssistancePolicy.CallVerdict verdict) {
        ToolCall call = verdict.call();
        ObjectNode shown = JsonNodeFactory.instance.objectNode().put("id", call.id()).put("type", "function");
        shown.putObject("function").put("name", call.name())
                .put("arguments", verdict.allowed() ? call.arguments() : "");
        shown.put(ALLOWED, verdict.allowed());
        if (!verdict.allowed()) {
            shown.put(REASON, verdict.reason());
        }
        return shown;
    }

    private AssistantEvidence.ToolEvidence toolEvidence(AssistancePolicy.CallVerdict verdict) {
        String patch = verdict.patchText();
        boolean created = AssistancePolicy.CREATE_FILE.equals(verdict.call().name());
        int added = 0;
        int removed = 0;
        List<String> fingerprints = new ArrayList<>();
        if (patch != null) {
            StringBuilder addedText = new StringBuilder();
            for (String line : patch.split("\\R")) {
                if (created) {
                    added++;
                    addedText.append(line).append('\n');
                } else if (line.startsWith("+") && !line.startsWith("+++")) {
                    added++;
                    addedText.append(line.substring(1)).append('\n');
                } else if (line.startsWith("-") && !line.startsWith("---")) {
                    removed++;
                }
            }
            if (added > 0) {
                fingerprints.add("sha256:" + ContextSanitizer.sha256(addedText.toString()));
            }
        }
        String kept = patch == null ? null : ContextSanitizer.redact(patch, null);
        boolean truncated = kept != null && kept.length() > properties.maxEvidencePatchChars();
        if (truncated) {
            kept = kept.substring(0, properties.maxEvidencePatchChars());
        }
        String command = verdict.command() == null ? null : ContextSanitizer.redact(verdict.command(), null);
        return new AssistantEvidence.ToolEvidence(verdict.call().id(), verdict.call().name(), verdict.path(),
                patch == null ? null : ContextSanitizer.sha256(patch), added, removed, List.copyOf(fingerprints),
                kept, truncated, command);
    }

    private ObjectNode answer(Prepared prepared, Finished finished, AssistantStepResult result) {
        JsonNodeFactory factory = JsonNodeFactory.instance;
        ObjectNode message = factory.objectNode().put("role", "assistant").put("content", finished.text());
        if (!finished.verdicts().isEmpty()) {
            ArrayNode calls = message.putArray(TOOL_CALLS);
            for (AssistancePolicy.CallVerdict verdict : finished.verdicts()) {
                calls.add(shownCall(verdict));
            }
        }
        ObjectNode root = factory.objectNode().put("id", finished.stepId()).put("object", "chat.completion")
                .put("created", clock.instant().getEpochSecond())
                .put("model", prepared.request().model().isBlank() ? properties.model()
                        : prepared.request().model());
        root.putArray("choices").addObject().put("index", 0).set("message", message);
        ((ObjectNode) root.get("choices").get(0)).put(FINISH_REASON, finished.finishReason());
        ObjectNode usage = root.putObject("usage").put("prompt_tokens", result.promptTokens())
                .put("completion_tokens", result.completionTokens())
                .put("total_tokens", result.promptTokens() + result.completionTokens());
        if (result.cachedTokens() > 0) {
            usage.putObject("prompt_tokens_details").put("cached_tokens", result.cachedTokens());
        }
        return root;
    }

    /**
     * Runs a prepared step as a stream and relays its events to the client, applying the same rules as the JSON
     * answer. Text of a SOCRATIC_TUTOR step is held back and sent once, filtered, before {@code end}.
     * @param prepared the step from {@link #prepare}
     * @param sink where the events go
     */
    @SuppressWarnings({"PMD.CognitiveComplexity", "PMD.NPathComplexity"})
    public void stream(Prepared prepared, EventSink sink) {
        AtomicBoolean cancelled = new AtomicBoolean();
        running.put(prepared.key(), cancelled);
        StreamState state = new StreamState();
        Instant started = clock.instant();
        try {
            llm.stream(prepared.call(), event -> {
                if (cancelled.get()) {
                    throw new AssistantLlmClient.StreamCancelled();
                }
                relay(prepared, event, state, sink);
            });
            if (cancelled.get()) {
                return;
            }
            if (!state.ended) {
                throw new AssistantException(BAD_GATEWAY, UPSTREAM_ERROR, "The AI stream was interrupted");
            }
            complete(prepared, state, sink, started);
        } catch (AssistantLlmClient.StreamCancelled stop) {
            if (cancelled.get()) {
                log.debug("Stream of step {} cancelled", prepared.key());
            } else {
                // The client went away: nobody will cancel this step, so it ends here like an explicit cancel.
                log.debug("Client of step {} disconnected", prepared.key());
                store.find(prepared.principal().sessionId(), prepared.key())
                        .ifPresent(step -> abandon(prepared.principal().sessionId(), step));
            }
        } catch (RuntimeException failure) {
            AssistantException wrapped = failure instanceof AssistantException known ? known
                    : new AssistantException(BAD_GATEWAY, UPSTREAM_ERROR, "The AI service is not available", null,
                            failure);
            fail(prepared, wrapped);
            sendError(prepared, wrapped, state, sink);
            sink.send("end", JsonNodeFactory.instance.objectNode().put(STEP_ID, state.stepId(prepared))
                    .put(FINISH_REASON, "error"));
        } finally {
            running.remove(prepared.key());
        }
    }

    private static String text(tools.jackson.databind.JsonNode data, String member, String current) {
        String value = data.path(member).asString("");
        return value.isBlank() ? current : value;
    }

    private void sendError(Prepared prepared, AssistantException failure, StreamState state, EventSink sink) {
        ObjectNode params = JsonNodeFactory.instance.objectNode();
        if (failure.reason() != null) {
            params.put("reason", failure.reason());
        }
        if (failure.nextTurnSource() != null) {
            params.put("next_turn_source", failure.nextTurnSource());
        }
        failure.params().forEach((key, value) -> {
            if (value instanceof Number number) {
                params.put(key, number.longValue());
            } else if (value instanceof String string) {
                params.put(key, string);
            }
        });
        ObjectNode error = JsonNodeFactory.instance.objectNode().put(STEP_ID, state.stepId(prepared))
                .put("status", failure.status()).put("code", failure.slug());
        error.set("params", params);
        sink.send(ERROR_EVENT, error);
    }

    // The status of an error event that carries no status, read from its code.
    private static int statusOfCode(String code) {
        if (STUDENT_KEY_CODE.equals(code)) {
            return AssistantException.FAILED_DEPENDENCY;
        }
        boolean conflict = code.startsWith("LLM_FUNCTION_") || code.startsWith("LLM_ASSISTANT_");
        return conflict ? CONFLICT : BAD_GATEWAY;
    }

    private void relay(Prepared prepared, AssistantLlmClient.StreamEvent event, StreamState state, EventSink sink) {
        var data = event.data();
        if (data.path(STEP_ID).isString() && state.llmStepId == null) {
            state.llmStepId = data.path(STEP_ID).asString();
            store.attachLlmStep(prepared.principal().sessionId(), prepared.key(), state.llmStepId);
        }
        if (ERROR_EVENT.equals(event.event())) {
            String code = data.path("code").asString("");
            int status = data.path("status").asInt(0);
            throw AssistantException.fromUpstream(status == 0 ? statusOfCode(code) : status, data);
        }
        switch (event.event()) {
            case "text_delta" -> {
                String text = data.path("text").asString("");
                state.text.append(text);
                if (prepared.level() != AiPolicy.SOCRATIC_TUTOR) {
                    sink.send("text_delta", JsonNodeFactory.instance.objectNode()
                            .put(STEP_ID, state.stepId(prepared)).put("text", text));
                }
            }
            case TOOL_CALL -> {
                var raw = data.path(TOOL_CALL);
                ToolCall call = new ToolCall(raw.path("id").asString(""), raw.path("name").asString(""),
                        raw.path("arguments").asString("{}"));
                state.calls.add(call);
                AssistancePolicy.CallVerdict verdict = policies.checkCall(prepared.level(), call);
                ObjectNode shown = JsonNodeFactory.instance.objectNode().put("id", call.id())
                        .put("name", call.name()).put("arguments", verdict.allowed() ? call.arguments() : "");
                ObjectNode payload = JsonNodeFactory.instance.objectNode().put(STEP_ID, state.stepId(prepared));
                payload.set(TOOL_CALL, shown);
                payload.put(ALLOWED, verdict.allowed());
                if (!verdict.allowed()) {
                    payload.put(REASON, verdict.reason());
                }
                sink.send(TOOL_CALL, payload);
            }
            case "usage" -> {
                state.provider = text(data, "provider", state.provider);
                state.model = text(data, "model", state.model);
                state.credentialScope = text(data, "credential_scope", state.credentialScope);
                state.classifierStatus = text(data, "classifier_status", state.classifierStatus);
                if (data.has("skipped_keys")) {
                    state.skippedKeys = AssistantStepResult.skippedKeysOf(data.path("skipped_keys"));
                }
                state.promptTokens += data.path("prompt_tokens").asLong(0);
                state.completionTokens += data.path("completion_tokens").asLong(0);
                state.cachedTokens += data.path("cached_tokens").asLong(0);
            }
            case "end" -> {
                state.ended = true;
                if (FINISH_ERROR.equals(data.path(FINISH_REASON).asString(""))) {
                    throw new AssistantException(BAD_GATEWAY, UPSTREAM_ERROR, "The AI stream failed");
                }
                state.finishReason = data.path(FINISH_REASON).asString(STOP);
                state.intentLabel = data.path("intent_label").asString(null);
                state.guardAction = data.path("guard_action").asString(null);
                state.classifierStatus = text(data, "classifier_status", state.classifierStatus);
                for (var fragment : data.path("code_fragments")) {
                    state.fragments.add(new CodeFragment(fragment.path("language").asString(""),
                            fragment.path("lines").asInt(0), fragment.path("fingerprint").asString(""),
                            fragment.path("normalized_fingerprint").asString("")));
                }
            }
            default -> log.debug("Ignored stream event {}", event.event());
        }
    }

    private void complete(Prepared prepared, StreamState state, EventSink sink, Instant started) {
        AssistantStepResult result = new AssistantStepResult(state.llmStepId, state.text.toString(), state.fragments,
                state.calls, state.intentLabel, state.finishReason, state.promptTokens, state.completionTokens,
                state.cachedTokens,
                Math.max(0L, Duration.between(started, clock.instant()).toMillis()), state.guardAction,
                state.provider, state.model, state.credentialScope, state.skippedKeys, state.classifierStatus);
        Finished finished = finish(prepared, result, result.content(), state.calls, state.fragments);
        String stepId = finished.stepId();
        if (prepared.level() == AiPolicy.SOCRATIC_TUTOR) {
            sink.send("text_delta", JsonNodeFactory.instance.objectNode().put(STEP_ID, stepId)
                    .put("text", finished.text()));
        }
        ObjectNode usage = JsonNodeFactory.instance.objectNode().put(STEP_ID, stepId)
                .put("prompt_tokens", state.promptTokens).put("completion_tokens", state.completionTokens);
        if (state.cachedTokens > 0) {
            usage.put("cached_tokens", state.cachedTokens);
        }
        sink.send("usage", usage);
        sink.send("end", JsonNodeFactory.instance.objectNode().put(STEP_ID, stepId)
                .put(FINISH_REASON, finished.finishReason()));
        store.finish(prepared.principal().sessionId(), prepared.key(), AssistantStepStore.Status.DONE, stepId,
                state.llmStepId, null);
    }

    // Mutable accumulation of a streamed step.
    private static final class StreamState {
        /** Whether the upstream sent an end event. */
        private boolean ended;
        /** Text received. */
        private final StringBuilder text = new StringBuilder();
        /** Tool calls received. */
        private final List<ToolCall> calls = new ArrayList<>();
        /** Code fingerprints of the end event. */
        private final List<CodeFragment> fragments = new ArrayList<>();
        /** Step id of the llm service. */
        private String llmStepId;
        /** Intent the llm service classified, from the end event, or null. */
        private String intentLabel;
        /** Cut the output filter made, from the end event, or null. */
        private String guardAction;
        /** Finish reason of the end event. */
        private String finishReason = STOP;
        /** Prompt tokens of the usage events. */
        private long promptTokens;
        /** Completion tokens of the usage events. */
        private long completionTokens;
        /** Cached prompt tokens of the usage events. */
        private long cachedTokens;
        /** Provider named by the last usage event, or null. */
        private String provider;
        /** Model named by the last usage event, or null. */
        private String model;
        /** Credential scope named by the last usage event, or null. */
        private String credentialScope;
        /** Keys skipped, named by the last usage event that carried any. */
        private List<AssistantStepResult.SkippedKey> skippedKeys = List.of();
        /** Classifier status named by the last usage event, or null. */
        private String classifierStatus;

        String stepId(Prepared prepared) {
            return llmStepId != null ? llmStepId
                    : "step_" + prepared.key().toString().replace("-", "").substring(0, STEP_SUFFIX);
        }
    }

    /**
     * Cancels a step of the session: stops the relay that runs it, tells the llm service and ends the turn.
     * @param principal who asks
     * @param stepId the step id the client holds, or its idempotency key
     * @return true when the step existed
     */
    public boolean cancel(SessionPrincipal principal, String stepId) {
        Optional<AssistantStepStore.Step> step = store.findByStepId(principal.sessionId(), stepId);
        if (step.isEmpty()) {
            return false;
        }
        AssistantStepStore.Step found = step.get();
        AtomicBoolean flag = running.get(found.idempotencyKey());
        if (flag != null) {
            flag.set(true);
        }
        abandon(principal.sessionId(), found);
        return true;
    }

    // Ends a step that will not finish: tells the llm service, marks a pending step CANCELLED and ends its turn.
    // Shared by an explicit cancel and by a stream whose client went away.
    private void abandon(UUID sessionId, AssistantStepStore.Step found) {
        if (found.llmStepId() != null) {
            llm.cancel(found.organizationId(), found.llmStepId());
        }
        if (found.status() == AssistantStepStore.Status.PENDING) {
            store.finish(sessionId, found.idempotencyKey(), AssistantStepStore.Status.CANCELLED,
                    found.stepId(), found.llmStepId(), null);
        }
        if (found.turnId() != null && store.finishTurn(sessionId, found.turnId(), AssistantEvidence.CANCELLED)) {
            store.turn(sessionId, found.turnId()).ifPresent(turn -> evidence.turnFinished(
                    sessionId, found.turnId(), turn, clock.instant(), AssistantEvidence.CANCELLED));
        }
    }

    /**
     * Tells which tools of a list the endpoint would keep for a policy; used by tests and diagnostics.
     * @param policy the policy
     * @param tools declared tools
     * @return the names that stay
     */
    public List<String> keptTools(AiPolicy policy, List<AssistantTool> tools) {
        return policies.filterTools(policy, tools).allowed().stream().map(AssistantTool::name).toList();
    }
}
