package ar.edu.utn.frc.tup.p4.assistant.infrastructure;

import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepStore;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * JDBC implementation of {@link AssistantStepStore} over {@code assistant_steps} and {@code assistant_turns}
 * (V188). The SQL is portable: no vendor type is used.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class JdbcAssistantStepStore implements AssistantStepStore {

    /** Columns of a step. */
    private static final String STEP_COLUMNS = "session_id, idempotency_key, request_hash, status, step_id, "
            + "llm_step_id, response, organization_id, turn_id";

    /** Maps a step row. */
    private static final RowMapper<Step> STEP = (row, index) -> new Step(row.getObject("session_id", UUID.class),
            row.getObject("idempotency_key", UUID.class), row.getString("request_hash"),
            Status.valueOf(row.getString("status")), row.getString("step_id"), row.getString("llm_step_id"),
            row.getString("response"), row.getObject("organization_id", UUID.class),
            row.getObject("turn_id", UUID.class));

    /** JDBC access. */
    private final JdbcTemplate jdbc;

    /** Time source. */
    private final Clock clock;

    /**
     * Creates the store.
     * @param jdbcTemplate JDBC operations of the application datasource
     * @param timeSource time source
     */
    public JdbcAssistantStepStore(JdbcTemplate jdbcTemplate, Clock timeSource) {
        this.jdbc = jdbcTemplate;
        this.clock = timeSource;
    }

    @Override
    public boolean reserve(Step step, String attemptId) {
        try {
            jdbc.update("INSERT INTO assistant_steps (session_id, idempotency_key, organization_id, attempt_id, "
                    + "turn_id, request_hash, status, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    step.sessionId(), step.idempotencyKey(), step.organizationId(), attemptId, step.turnId(),
                    step.requestHash(), Status.PENDING.name(), Timestamp.from(clock.instant()));
            return true;
        } catch (DuplicateKeyException exists) {
            return false;
        }
    }

    @Override
    public boolean reserve(Step step, String attemptId, boolean startsTurn) {
        try {
            jdbc.update("INSERT INTO assistant_steps (session_id, idempotency_key, organization_id, attempt_id, "
                    + "turn_id, request_hash, status, created_at, starts_turn) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    step.sessionId(), step.idempotencyKey(), step.organizationId(), attemptId, step.turnId(),
                    step.requestHash(), Status.PENDING.name(), Timestamp.from(clock.instant()), startsTurn);
            return true;
        } catch (DuplicateKeyException exists) {
            return false;
        }
    }

    @Override
    public boolean hasCountedStepOfTurn(String attemptId, UUID turnId) {
        Integer found = jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT 1 FROM assistant_steps WHERE attempt_id = ? "
                + "AND turn_id = ? AND status IN ('PENDING', 'DONE', 'ERASED') LIMIT 1) counted", Integer.class,
                attemptId, turnId);
        return found != null && found > 0;
    }

    @Override
    public BudgetUsage budgetUsage(String attemptId) {
        return jdbc.queryForObject("SELECT COUNT(*) AS counted_steps, "
                + "COUNT(CASE WHEN starts_turn = TRUE THEN 1 END) AS counted_turns, "
                + "COUNT(CASE WHEN starts_turn IS NULL THEN 1 END) AS unmarked_steps FROM assistant_steps "
                + "WHERE attempt_id = ? AND status IN ('PENDING', 'DONE', 'ERASED')",
                (row, index) -> new BudgetUsage(row.getInt("counted_steps"), row.getInt("counted_turns"),
                        row.getInt("unmarked_steps")), attemptId);
    }

    @Override
    public Optional<Step> find(UUID sessionId, UUID idempotencyKey) {
        return jdbc.query("SELECT " + STEP_COLUMNS + " FROM assistant_steps WHERE session_id = ? "
                + "AND idempotency_key = ?", STEP, sessionId, idempotencyKey).stream().findFirst();
    }

    @Override
    public Optional<Step> findByStepId(UUID sessionId, String stepId) {
        return jdbc.query("SELECT " + STEP_COLUMNS + " FROM assistant_steps WHERE session_id = ? "
                + "AND (step_id = ? OR llm_step_id = ? OR CAST(idempotency_key AS varchar(36)) = ?)",
                STEP, sessionId, stepId, stepId, stepId).stream().findFirst();
    }

    @Override
    public void finish(UUID sessionId, UUID idempotencyKey, Status status, String stepId, String llmStepId,
            String response) {
        jdbc.update("UPDATE assistant_steps SET status = ?, step_id = ?, llm_step_id = COALESCE(?, llm_step_id), "
                + "response = ?, completed_at = ? WHERE session_id = ? AND idempotency_key = ? AND status = 'PENDING'",
                status.name(), stepId, llmStepId, response, Timestamp.from(clock.instant()), sessionId,
                idempotencyKey);
    }

    @Override
    public void attachLlmStep(UUID sessionId, UUID idempotencyKey, String llmStepId) {
        jdbc.update("UPDATE assistant_steps SET llm_step_id = ? WHERE session_id = ? AND idempotency_key = ?",
                llmStepId, sessionId, idempotencyKey);
    }

    @Override
    public Optional<Turn> turn(UUID sessionId, UUID turnId) {
        return jdbc.query("SELECT steps, tokens, tool_calls, started_at, finished_reason, prompt_tokens, "
                + "completion_tokens, cached_tokens FROM assistant_turns WHERE session_id = ? AND turn_id = ?",
                (row, index) -> new Turn(row.getInt("steps"), row.getLong("tokens"), row.getInt("tool_calls"),
                        row.getTimestamp("started_at").toInstant(), row.getString("finished_reason"),
                        row.getLong("prompt_tokens"), row.getLong("completion_tokens"), row.getLong("cached_tokens")),
                sessionId, turnId).stream().findFirst();
    }

    @Override
    public void addToTurn(UUID sessionId, UUID turnId, String attemptId, UUID organizationId, StepUsage usage,
            Instant stepStartedAt, Instant now) {
        long promptTokens = usage.promptTokens();
        long completionTokens = usage.completionTokens();
        long cachedTokens = usage.cachedTokens();
        int toolCalls = usage.toolCalls();
        long tokens = promptTokens + completionTokens;
        int updated = jdbc.update("UPDATE assistant_turns SET steps = steps + 1, tokens = tokens + ?, "
                + "prompt_tokens = prompt_tokens + ?, completion_tokens = completion_tokens + ?, "
                + "cached_tokens = cached_tokens + ?, tool_calls = tool_calls + ? "
                + "WHERE session_id = ? AND turn_id = ?", tokens, promptTokens, completionTokens, cachedTokens,
                toolCalls, sessionId, turnId);
        if (updated == 0) {
            try {
                jdbc.update("INSERT INTO assistant_turns (session_id, turn_id, organization_id, attempt_id, steps, "
                        + "tokens, prompt_tokens, completion_tokens, cached_tokens, tool_calls, started_at) "
                        + "VALUES (?, ?, ?, ?, 1, ?, ?, ?, ?, ?, ?)", sessionId, turnId, organizationId, attemptId,
                        tokens, promptTokens, completionTokens, cachedTokens, toolCalls, Timestamp.from(stepStartedAt));
            } catch (DuplicateKeyException raced) {
                addToTurn(sessionId, turnId, attemptId, organizationId, usage, stepStartedAt, now);
            }
        }
    }

    @Override
    public boolean finishTurn(UUID sessionId, UUID turnId, String reason) {
        return jdbc.update("UPDATE assistant_turns SET finished_reason = ? WHERE session_id = ? AND turn_id = ? "
                + "AND finished_reason IS NULL", reason, sessionId, turnId) == 1;
    }
}
