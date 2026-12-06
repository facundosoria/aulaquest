package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Verdict of one item of a graded inline attempt: the whole set of bug
 * ranges of a bug hunting challenge, or one blank of a code completion
 * challenge. Written once, when the attempt is frozen.
 */
@Entity
@Table(name = "inline_item_verdicts", uniqueConstraints = @UniqueConstraint(
        name = "uq_inline_item_verdict", columnNames = {"attempt_id", "item_id"}))
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class InlineItemVerdictEntity {

    /**
     * Item id of the verdict that covers every bug range.
     */
    public static final String BUGS_ITEM = "bugs";

    /**
     * Source of a verdict decided by a rule in this service.
     */
    public static final String RULE = "RULE";

    /**
     * Fixed length of the UUID identifiers of this domain.
     */
    private static final int ID_LENGTH = 36;

    /**
     * Length of the item id and the short codes.
     */
    private static final int CODE_LENGTH = 64;

    /**
     * Identifier of the verdict.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "inline_item_verdict_id", nullable = false, updatable = false)
    private UUID id;

    /**
     * The attempt the verdict belongs to.
     */
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String attemptId;

    /**
     * The graded item: {@link #BUGS_ITEM} or a blank id.
     */
    @Column(name = "item_id", nullable = false, updatable = false, length = CODE_LENGTH)
    private String itemId;

    /**
     * Whether the item was answered correctly.
     */
    @Column(name = "correct", nullable = false, updatable = false)
    private boolean correct;

    /**
     * Who decided the verdict: {@link #RULE} in the MVP.
     */
    @Column(name = "source", nullable = false, updatable = false, length = CODE_LENGTH)
    private String source;

    /**
     * Instant the verdict was recorded.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * The feedback of the item as JSON, null when the item has none. An SQL attempt keeps here the
     * explanation of the verdict of each dataset.
     */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "detail", updatable = false)
    private String detail;
}
