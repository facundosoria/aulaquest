package ar.edu.utn.frc.tup.p4.assistant.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AiPolicy;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Configuration of the assistant endpoint ({@code .../ai/completions}) and of its LLM client.
 *
 * @param allowSocratic whether a {@code SOCRATIC_TUTOR} attempt may use the endpoint; false until the tutor is unified
 * @param streamingEnabled whether {@code stream=true} is served (phase 3); otherwise it answers 400
 * @param model model name of the assistant; any other model marks an auxiliary call
 * @param maxRequestBytes largest accepted request body (shared value; see {@code levels})
 * @param maxMessages most messages in one request
 * @param maxMessageChars longest message kept; the rest is cut
 * @param maxContextChars most characters of all messages together; older ones are dropped first
 * @param assistedTools tool names an {@code ASSISTED} attempt may use
 * @param agentTools tool names an {@code AGENT} attempt may use
 * @param maxTokensPerTurn most tokens of one turn (shared value; see {@code levels})
 * @param maxTurnDuration longest turn (shared value; see {@code levels})
 * @param maxDeniedEventsPerRequest most {@code AI_POLICY_DENIED} events one request writes
 * @param http LLM client settings
 * @param levels own caps of {@code ASSISTED} and {@code AGENT}; a value a level does not set is the shared one
 * @param maxEvidencePatchChars most characters of a patch or a created file kept in the {@code AI_TOOL_CALL} evidence
 */
@ConfigurationProperties(prefix = "app.assistant")
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record AssistantProperties(@DefaultValue("false") boolean allowSocratic,
        @DefaultValue("false") boolean streamingEnabled, @DefaultValue("tpi-assistant") String model,
        @DefaultValue("524288") int maxRequestBytes, @DefaultValue("200") int maxMessages,
        @DefaultValue("60000") int maxMessageChars, @DefaultValue("200000") int maxContextChars,
        @DefaultValue({"read_file", "list_dir", "search"}) List<String> assistedTools,
        @DefaultValue({"read_file", "list_dir", "search", "apply_patch", "create_file", "run_in_terminal"})
        List<String> agentTools,
        @DefaultValue("60000") long maxTokensPerTurn,
        @DefaultValue("5m") Duration maxTurnDuration, @DefaultValue("5") int maxDeniedEventsPerRequest,
        Http http, Levels levels, @DefaultValue("20000") int maxEvidencePatchChars) {

    /** Validates and completes the values. */
    public AssistantProperties {
        if (maxRequestBytes < 1 || maxMessages < 1 || maxMessageChars < 1 || maxContextChars < 1
                || maxTokensPerTurn < 1 || maxEvidencePatchChars < 1) {
            throw new IllegalArgumentException("app.assistant limits must be positive");
        }
        if (maxTurnDuration == null || maxTurnDuration.isZero() || maxTurnDuration.isNegative()) {
            throw new IllegalArgumentException("app.assistant.max-turn-duration must be positive");
        }
        assistedTools = List.copyOf(assistedTools);
        agentTools = List.copyOf(agentTools);
        http = http == null ? new Http(null, null, null, null, null, null, null) : http;
        levels = levels == null ? new Levels(null, null) : levels;
    }

    /**
     * Caps of one turn at a level. The steps of a turn are counted but never capped: its tokens and its time stop
     * a turn that loops.
     *
     * @param maxTokens most tokens of the turn
     * @param maxDuration longest turn
     */
    public record TurnCaps(long maxTokens, Duration maxDuration) {
    }

    /**
     * Gives the turn caps of a level: its own values, the shared ones where it sets none.
     *
     * @param policy level of the step
     * @return the caps of one turn at that level
     */
    public TurnCaps turnCaps(AiPolicy policy) {
        Level own = levels.of(policy);
        return new TurnCaps(own.maxTokensPerTurn() == null ? maxTokensPerTurn : own.maxTokensPerTurn(),
                own.maxTurnDuration() == null ? maxTurnDuration : own.maxTurnDuration());
    }

    /**
     * Gives the largest request body of a level: its own value, the shared one when it sets none.
     *
     * @param policy level of the step
     * @return the largest accepted body in bytes
     */
    public int maxRequestBytes(AiPolicy policy) {
        Integer own = levels.of(policy).maxRequestBytes();
        return own == null ? maxRequestBytes : own;
    }

    /**
     * Gives the largest body any level accepts, the limit while the level is not known yet.
     *
     * @return the largest accepted body in bytes over every level
     */
    public int largestRequestBytes() {
        return Math.max(maxRequestBytes, Math.max(maxRequestBytes(AiPolicy.ASSISTED),
                maxRequestBytes(AiPolicy.AGENT)));
    }

    /**
     * Own caps of the levels that run turns.
     *
     * @param assisted caps of {@code ASSISTED}
     * @param agent caps of {@code AGENT}
     */
    public record Levels(Level assisted, Level agent) {

        /** Leaves every value of a level that was not configured unset. */
        public Levels {
            assisted = assisted == null ? new Level(null, null, null) : assisted;
            agent = agent == null ? new Level(null, null, null) : agent;
        }

        /**
         * Gives the caps a level sets for itself.
         *
         * @param policy level
         * @return its own caps; none for a level without own caps
         */
        Level of(AiPolicy policy) {
            if (policy == AiPolicy.ASSISTED) {
                return assisted;
            }
            return policy == AiPolicy.AGENT ? agent : new Level(null, null, null);
        }
    }

    /**
     * Caps one level sets for itself; {@code null} keeps the shared value.
     *
     * @param maxTokensPerTurn most tokens of one turn
     * @param maxTurnDuration longest turn
     * @param maxRequestBytes largest accepted request body
     */
    public record Level(Long maxTokensPerTurn, Duration maxTurnDuration, Integer maxRequestBytes) {

        /** Rejects a value that is set but not positive. */
        public Level {
            if (maxTokensPerTurn != null && maxTokensPerTurn < 1
                    || maxRequestBytes != null && maxRequestBytes < 1
                    || maxTurnDuration != null && (maxTurnDuration.isZero() || maxTurnDuration.isNegative())) {
                throw new IllegalArgumentException("app.assistant.levels limits must be positive");
            }
        }
    }

    /**
     * LLM client settings.
     *
     * @param stepsPath gateway path of {@code POST /assistant/steps}
     * @param audience service-token audience
     * @param scope service-token scope
     * @param connectTimeout TCP connection timeout
     * @param readTimeout longest wait for a response or for the next stream chunk
     * @param studentKeyModePath gateway path of {@code GET /assistant/student-key-mode}
     * @param studentKeyModeTimeout longest wait for the course student-key mode when an attempt opens
     */
    public record Http(@DefaultValue("/api/llm/assistant/steps") String stepsPath,
            @DefaultValue("llm-service") String audience, @DefaultValue("llm.assistant.step") String scope,
            @DefaultValue("3s") Duration connectTimeout, @DefaultValue("300s") Duration readTimeout,
            @DefaultValue("/api/llm/assistant/student-key-mode") String studentKeyModePath,
            @DefaultValue("2s") Duration studentKeyModeTimeout) {

        /** Default connect timeout in seconds. */
        private static final int CONNECT_SECONDS = 3;

        /** Default read timeout in seconds. */
        private static final int READ_SECONDS = 300;

        /** Default wait for the student-key mode in seconds. */
        private static final int STUDENT_KEY_MODE_SECONDS = 2;

        /** Fills the defaults of a section that was not configured. */
        public Http {
            stepsPath = stepsPath == null ? "/api/llm/assistant/steps" : stepsPath;
            audience = audience == null ? "llm-service" : audience;
            scope = scope == null ? "llm.assistant.step" : scope;
            connectTimeout = connectTimeout == null ? Duration.ofSeconds(CONNECT_SECONDS) : connectTimeout;
            readTimeout = readTimeout == null ? Duration.ofSeconds(READ_SECONDS) : readTimeout;
            studentKeyModePath = studentKeyModePath == null ? "/api/llm/assistant/student-key-mode"
                    : studentKeyModePath;
            studentKeyModeTimeout = studentKeyModeTimeout == null ? Duration.ofSeconds(STUDENT_KEY_MODE_SECONDS)
                    : studentKeyModeTimeout;
        }
    }
}
