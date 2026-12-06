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

import java.util.UUID;

/**
 * A code gate placed on a cell of a level. The student can only step on it after solving its snippet.
 */
@Entity
@Table(name = "sokoban_gates",
        uniqueConstraints = @UniqueConstraint(columnNames = {"level_id", "row_index", "col_index"}))
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class SokobanGateEntity {

    /** Maximum length of the topic, shared with the migration. */
    public static final int TOPIC_LENGTH = 120;

    /** Primary key. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** The level this gate belongs to. */
    @Column(name = "level_id", nullable = false)
    private UUID levelId;

    /** Row of the gate cell. */
    @Column(name = "row_index", nullable = false)
    private short rowIndex;

    /** Column of the gate cell. */
    @Column(name = "col_index", nullable = false)
    private short colIndex;

    /** Short subject shown to the student. */
    @Column(name = "topic", nullable = false, length = TOPIC_LENGTH)
    private String topic;

    /** Statement of the snippet. */
    @Column(name = "description", nullable = false, columnDefinition = "text")
    private String description;

    /** JSON array of {@code {pattern, missingMessage}} checks, all of which must match. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "checks", nullable = false)
    private String checks;

    /**
     * Creates a gate of a level.
     * @param levelId the owning level
     * @return the new, still unfilled gate
     */
    public static SokobanGateEntity forLevel(UUID levelId) {
        SokobanGateEntity gate = new SokobanGateEntity();
        gate.levelId = levelId;
        return gate;
    }
}
