package ar.edu.utn.frc.tup.p4.assessment.review.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.AttemptReviewMark;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of the review marks. A mark is read and written only here, and its
 * transitions are appended to a table protected by a mutation-rejecting trigger.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class AttemptReviewMarkRepository {

    /** Insert of one mark. */
    private static final String INSERT_SQL = """
            INSERT INTO attempt_review_marks (mark_id, attempt_id, motive, severity, state, rationale,
                evidence_event_ids, created_by, created_at, confirmed_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    /** Columns read by every query. */
    private static final String COLUMNS = """
            mark_id, attempt_id, motive, severity, state, rationale, evidence_event_ids,
            created_by, created_at, confirmed_at, updated_at
            """;

    /** JDBC access through the application datasource. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates the repository.
     * @param reviewJdbcTemplate shared datasource JDBC operations
     */
    public AttemptReviewMarkRepository(JdbcTemplate reviewJdbcTemplate) {
        this.jdbcTemplate = reviewJdbcTemplate;
    }

    /**
     * Inserts one mark.
     * @param mark the mark to store
     */
    public void insert(AttemptReviewMark mark) {
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(INSERT_SQL);
            int index = 1;
            statement.setObject(index++, mark.markId());
            statement.setString(index++, mark.attemptId());
            statement.setString(index++, mark.motive().name());
            statement.setString(index++, mark.severity().name());
            statement.setString(index++, mark.state().name());
            statement.setString(index++, mark.rationale());
            statement.setArray(index++, connection.createArrayOf("uuid", mark.evidenceEventIds().toArray()));
            statement.setString(index++, mark.createdBy());
            statement.setTimestamp(index++, Timestamp.from(mark.createdAt()));
            statement.setTimestamp(index++, mark.confirmedAt() == null ? null : Timestamp.from(mark.confirmedAt()));
            statement.setTimestamp(index, Timestamp.from(mark.updatedAt()));
            return statement;
        });
    }

    /**
     * Appends one transition to the immutable trail.
     * @param markId the mark
     * @param from the previous state, or null on creation
     * @param to the new state
     * @param actorId the professor
     * @param note an optional explanation
     * @param at the instant
     */
    public void appendEvent(UUID markId, AttemptReviewMark.State from, AttemptReviewMark.State to, String actorId,
            String note, Instant at) {
        jdbcTemplate.update("""
                INSERT INTO attempt_review_mark_events (mark_id, from_state, to_state, actor_id, note, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, markId, from == null ? null : from.name(), to.name(), actorId, note, Timestamp.from(at));
    }

    /**
     * Reads one mark of an attempt.
     * @param attemptId the attempt
     * @param markId the mark
     * @return the mark, or empty when it belongs to another attempt
     */
    public Optional<AttemptReviewMark> find(String attemptId, UUID markId) {
        return jdbcTemplate.query("SELECT " + COLUMNS + " FROM attempt_review_marks"
                + " WHERE attempt_id = ? AND mark_id = ?", mapper(), attemptId, markId).stream().findFirst();
    }

    /**
     * Lists the marks of an attempt, newest first.
     * @param attemptId the attempt
     * @return the marks
     */
    public List<AttemptReviewMark> findByAttempt(String attemptId) {
        return jdbcTemplate.query("SELECT " + COLUMNS + " FROM attempt_review_marks"
                + " WHERE attempt_id = ? ORDER BY created_at DESC", mapper(), attemptId);
    }

    /**
     * Verifies every cited event through its session, without reading captured payloads.
     * @param attemptId the reviewed attempt
     * @param eventIds distinct cited event identifiers
     * @return whether every event belongs to the attempt
     */
    public boolean evidenceBelongsToAttempt(String attemptId, List<UUID> eventIds) {
        if (eventIds.isEmpty()) {
            return true;
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(eventIds.size(), "?"));
        List<Object> parameters = new java.util.ArrayList<>();
        parameters.add(attemptId);
        parameters.addAll(eventIds);
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM assessment_events e"
                + " JOIN assessment_sessions s ON s.session_id = e.session_id"
                + " WHERE s.attempt_id = ? AND e.event_id IN (" + placeholders + ")",
                Long.class, parameters.toArray());
        return count != null && count == eventIds.size();
    }

    /**
     * Reads the mark a student may see: the newest affirmed one.
     * @param attemptId the attempt
     * @return the visible mark, or empty
     */
    public Optional<AttemptReviewMark> findVisibleToStudent(String attemptId) {
        return jdbcTemplate.query("SELECT " + COLUMNS + " FROM attempt_review_marks"
                + " WHERE attempt_id = ? AND state IN ('CONFIRMED', 'APPEALED')"
                + " ORDER BY created_at DESC LIMIT 1", mapper(), attemptId).stream().findFirst();
    }

    /**
     * Moves one mark to a new state.
     * @param markId the mark
     * @param expectedState the state observed by the caller
     * @param state the new state
     * @param confirmedAt when it becomes affirmed, or null to leave it untouched
     * @param updatedAt the change instant
     * @return whether the expected state was found and updated
     */
    public boolean updateState(UUID markId, AttemptReviewMark.State expectedState, AttemptReviewMark.State state,
            Instant confirmedAt, Instant updatedAt) {
        return jdbcTemplate.update("""
                UPDATE attempt_review_marks
                SET state = ?, confirmed_at = COALESCE(confirmed_at, ?), updated_at = ?
                WHERE mark_id = ? AND state = ?
                """, state.name(), confirmedAt == null ? null : Timestamp.from(confirmedAt),
                Timestamp.from(updatedAt), markId, expectedState.name()) == 1;
    }

    private RowMapper<AttemptReviewMark> mapper() {
        return (resultSet, rowNumber) -> toMark(resultSet);
    }

    private AttemptReviewMark toMark(ResultSet resultSet) throws SQLException {
        return new AttemptReviewMark(
                resultSet.getObject("mark_id", UUID.class),
                resultSet.getString("attempt_id"),
                AttemptReviewMark.Motive.valueOf(resultSet.getString("motive")),
                AttemptReviewMark.Severity.valueOf(resultSet.getString("severity")),
                AttemptReviewMark.State.valueOf(resultSet.getString("state")),
                resultSet.getString("rationale"),
                evidenceOf(resultSet),
                resultSet.getString("created_by"),
                instant(resultSet, "created_at"),
                instant(resultSet, "confirmed_at"),
                instant(resultSet, "updated_at"));
    }

    private List<UUID> evidenceOf(ResultSet resultSet) throws SQLException {
        Array array = resultSet.getArray("evidence_event_ids");
        if (array == null) {
            return List.of();
        }
        Object[] values = (Object[]) array.getArray();
        return java.util.Arrays.stream(values).map(value -> (UUID) value).toList();
    }

    private Instant instant(ResultSet resultSet, String column) throws SQLException {
        Timestamp value = resultSet.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
