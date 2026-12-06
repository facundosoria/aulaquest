package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/** Immutable challenge-owned configuration; stored JSON is internal, never a student response. */
@Entity
@Table(name = "llm_grading_versions", uniqueConstraints = {
        @UniqueConstraint(name = "uq_llm_rubric_version", columnNames = {"practical_challenge_id", "version"}),
        @UniqueConstraint(name = "uq_llm_rubric_identity_owner", columnNames = {"llm_grading_version_id", "practical_challenge_id"})})
@Immutable
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class LlmGradingVersionEntity {

    /** Length of platform identifiers. */
    private static final int ID_LENGTH = 36;

    /** Maximum length of a platform prompt template identity. */
    private static final int TEMPLATE_LENGTH = 128;

    /** Exact immutable version identity, generated before persistence. */
    @Id
    @Column(name = "llm_grading_version_id", nullable = false, updatable = false)
    private UUID id;

    /** Owning repository challenge. */
    @Column(name = "practical_challenge_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String practicalChallengeId;

    /** Monotonically allocated challenge-local version. */
    @Column(name = "version", nullable = false, updatable = false)
    private int version;

    /** Platform prompt template fixed with this content. */
    @Column(name = "prompt_template_version", nullable = false, updatable = false, length = TEMPLATE_LENGTH)
    private String promptTemplateVersion;

    /** Internal JSON of validated criteria and private instructions. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "rubric_content", nullable = false, updatable = false)
    private String rubricContent;

    /** Creation time of this immutable configuration. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
