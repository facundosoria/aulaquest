package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One rubric row of the experience breakdown of a closed attempt.
 * The awarded experience is frozen at closure, so a later rule change cannot rewrite it.
 */
@Entity
@Table(
        name = "attempt_experience_row",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_attempt_experience_row",
                        columnNames = {"attempt_id", "row_id"}),
                @UniqueConstraint(
                        name = "uq_attempt_experience_row_position",
                        columnNames = {"attempt_id", "position"})
        })
@Data
@Builder
@SuppressWarnings("PMD.CommentSize")
@NoArgsConstructor
@AllArgsConstructor
public class AttemptExperienceRowEntity {

    /** Maximum length of the published row identifier. */
    private static final int ROW_ID_LENGTH = 120;

    /** Exact numeric column definition. */
    private static final String NUMERIC_COLUMN = "NUMERIC(10,2)";

    /** Experience row identifier. */
    @Id
    private UUID id;

    /** Attempt the breakdown belongs to. */
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    /** Published row identifier, either {@code criterion-<criterion id>} or {@code base}. */
    @Column(name = "row_id", nullable = false, length = ROW_ID_LENGTH)
    private String rowId;

    /** Experience this row contributed, in whole experience points with two decimals. */
    @Column(name = "xp_awarded", nullable = false, columnDefinition = NUMERIC_COLUMN)
    private BigDecimal xpAwarded;

    /** Display order of the row inside the breakdown. */
    @Column(name = "position", nullable = false)
    private Integer position;
}
