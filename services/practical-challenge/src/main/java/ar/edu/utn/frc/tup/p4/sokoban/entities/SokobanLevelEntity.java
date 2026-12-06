package ar.edu.utn.frc.tup.p4.sokoban.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * The Sokoban level of a challenge: grid, walls and the starting positions. One per challenge.
 */
@Entity
@Table(name = "sokoban_levels")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class SokobanLevelEntity {

    /** Fixed length of the challenge identifiers of this domain. */
    private static final int CHALLENGE_ID_LENGTH = 36;

    /** Primary key. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** The challenge this level belongs to. */
    @Column(name = "challenge_id", nullable = false, unique = true, length = CHALLENGE_ID_LENGTH)
    private String challengeId;

    /** Number of columns. */
    @Column(name = "grid_width", nullable = false)
    private short gridWidth;

    /** Number of rows. */
    @Column(name = "grid_height", nullable = false)
    private short gridHeight;

    /** JSON array of {@code {row, col}} wall cells. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "walls", nullable = false)
    private String walls;

    /** Initial player row. */
    @Column(name = "player_start_row", nullable = false)
    private short playerStartRow;

    /** Initial player column. */
    @Column(name = "player_start_col", nullable = false)
    private short playerStartCol;

    /** Initial box row. */
    @Column(name = "box_start_row", nullable = false)
    private short boxStartRow;

    /** Initial box column. */
    @Column(name = "box_start_col", nullable = false)
    private short boxStartCol;

    /** Goal row. */
    @Column(name = "goal_row", nullable = false)
    private short goalRow;

    /** Goal column. */
    @Column(name = "goal_col", nullable = false)
    private short goalCol;

    /** Creation instant. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Last replacement instant. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Creates a level for a challenge.
     * @param challengeId the owning challenge
     * @return the new, still unfilled level
     */
    public static SokobanLevelEntity forChallenge(String challengeId) {
        SokobanLevelEntity level = new SokobanLevelEntity();
        level.challengeId = challengeId;
        return level;
    }
}
