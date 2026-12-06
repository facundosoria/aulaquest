package ar.edu.utn.frc.tup.p4.sokoban.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * The state of one student playing one Sokoban challenge. The server is the only authority over it.
 */
@Entity
@Table(name = "sokoban_attempt_state",
        uniqueConstraints = @UniqueConstraint(columnNames = {"challenge_id", "student_id"}))
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class SokobanAttemptStateEntity {

    /** Fixed length of the challenge identifiers of this domain. */
    private static final int CHALLENGE_ID_LENGTH = 36;

    /** Length of the stored facing direction. */
    private static final int DIRECTION_LENGTH = 10;

    /** Primary key. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** The challenge being played. */
    @Column(name = "challenge_id", nullable = false, length = CHALLENGE_ID_LENGTH)
    private String challengeId;

    /** The student, as identified by the gateway. */
    @Column(name = "student_id", nullable = false)
    private String studentId;

    /** Current player row. */
    @Column(name = "player_row", nullable = false)
    private short playerRow;

    /** Current player column. */
    @Column(name = "player_col", nullable = false)
    private short playerCol;

    /** Direction the player is facing. */
    @Column(name = "player_dir", nullable = false, length = DIRECTION_LENGTH)
    private String playerDir;

    /** Current box row. */
    @Column(name = "box_row", nullable = false)
    private short boxRow;

    /** Current box column. */
    @Column(name = "box_col", nullable = false)
    private short boxCol;

    /** JSON array of the identifiers of the gates already solved. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "unlocked_gate_ids", nullable = false)
    private String unlockedGateIds;

    /** Telemetry: JSON object from gate identifier to failed attempts. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "gate_attempt_counts", nullable = false)
    private String gateAttemptCounts;

    /** Whether the box reached the goal. */
    @Column(name = "solved", nullable = false)
    private boolean solved;

    /** When the student started. */
    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    /** When the box reached the goal, {@code null} while unsolved. */
    @Column(name = "completed_at")
    private Instant completedAt;

    /**
     * Creates the state of a student for a challenge.
     * @param challengeId the challenge being played
     * @param studentId the student
     * @return the new, still unfilled state
     */
    public static SokobanAttemptStateEntity of(String challengeId, String studentId) {
        SokobanAttemptStateEntity state = new SokobanAttemptStateEntity();
        state.challengeId = challengeId;
        state.studentId = studentId;
        return state;
    }
}
