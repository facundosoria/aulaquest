package ar.edu.utn.frc.tup.p4.engine.motor;

import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Keeps the first graded correction of each attempt that was announced to Motor as
 * {@code CHALLENGE_CORRECTED}. Motor closes the attempt with that grade and checks the
 * {@code previous_quality} of revision 2 against it, so a grade adjustment starts from it. The
 * first announcement wins: a later one of the same attempt does not replace it (V85).
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class PublishedGradeStore {

    /** JDBC access through the application datasource, inside the caller's transaction. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates the store.
     * @param gradeJdbcTemplate datasource JDBC operations
     */
    public PublishedGradeStore(JdbcTemplate gradeJdbcTemplate) {
        this.jdbcTemplate = gradeJdbcTemplate;
    }

    /**
     * Records the announced grade of an attempt unless one was already recorded.
     * @param attemptId the attempt
     * @param status the announced status, {@code COMPLETED} or {@code NO_COMPILE}
     * @param quality the grade Motor takes from the announcement, 0.00 for {@code NO_COMPILE}
     * @param correctionId the announced correction, or {@code null} when the grade has no correction row
     * @param requiredMinimumsMet the announced global plan fact, or {@code null} when none was announced
     */
    public void recordFirst(String attemptId, EngineCorrectionStatus status, BigDecimal quality, UUID correctionId,
            Boolean requiredMinimumsMet) {
        // Serializes two announcements of one attempt, so the second sees the first and inserts nothing.
        jdbcTemplate.queryForList("SELECT attempt_id FROM attempts WHERE attempt_id = ? FOR UPDATE", attemptId);
        jdbcTemplate.update("INSERT INTO attempt_published_grades (attempt_id, status, quality, correction_id,"
                + " published_at, required_minimums_met) SELECT ?, ?, ?, ?, CURRENT_TIMESTAMP, ? WHERE NOT EXISTS"
                + " (SELECT 1 FROM attempt_published_grades WHERE attempt_id = ?)", attemptId, status.name(), quality,
                correctionId, requiredMinimumsMet, attemptId);
    }

    /**
     * Whether a graded closure of the attempt was already announced, so a replay must not repeat it.
     * @param attemptId owning attempt
     * @return true when the first graded announcement was recorded
     */
    public boolean announced(String attemptId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM attempt_published_grades WHERE attempt_id=?)", Boolean.class, attemptId));
    }

    /**
     * Prevents legacy component announcements from closing a plan attempt.
     * @param attemptId owning attempt
     * @return true only for an original plan pin
     */
    public boolean planPinned(String attemptId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM grading_plan_attempt_pins WHERE attempt_id=?)", Boolean.class, attemptId));
    }

    /**
     * Requires the actual committed-in-transaction global owner and grade.
     * @param attemptId owning attempt
     * @param correctionId exact global publication
     * @param grade original global grade
     * @return whether the initial publication row matches
     */
    public boolean globalPlanRegistered(String attemptId, UUID correctionId, BigDecimal grade) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("SELECT EXISTS (SELECT 1 FROM grading_plan_publications "
                + "WHERE attempt_id=? AND run_id=? AND automatic_grade=?)", Boolean.class, attemptId, correctionId, grade));
    }
}
