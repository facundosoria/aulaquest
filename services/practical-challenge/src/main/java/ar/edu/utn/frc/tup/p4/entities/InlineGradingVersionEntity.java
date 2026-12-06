package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Immutable grading configuration of an inline challenge at one template
 * version: the source the student reads and the answer key it is graded
 * with. Attempts pin it when they start, so editing the template never
 * changes the grade of a running attempt.
 */
@Entity
@Table(name = "inline_grading_versions", uniqueConstraints = @UniqueConstraint(
        name = "uq_inline_grading_version",
        columnNames = {"practical_challenge_id", "template_commit_sha", "tests_commit_sha"}))
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class InlineGradingVersionEntity {

    /**
     * Fixed length of the UUID identifiers of this domain.
     */
    private static final int ID_LENGTH = 36;

    /**
     * Fixed length of a Git commit sha.
     */
    private static final int SHA_LENGTH = 40;

    /**
     * Identifier of the version.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "inline_grading_version_id", nullable = false, updatable = false)
    private UUID id;

    /**
     * The challenge the version belongs to.
     */
    @Column(name = "practical_challenge_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String practicalChallengeId;

    /**
     * The main branch commit the source was read at.
     */
    @Column(name = "template_commit_sha", nullable = false, updatable = false, length = SHA_LENGTH)
    private String templateCommitSha;

    /**
     * The tests branch commit the key was read at: part of the identity of the
     * version, so a key edited without touching main gets its own version.
     * Null for the versions created before the key was part of the identity.
     */
    @Column(name = "tests_commit_sha", updatable = false, length = SHA_LENGTH)
    private String testsCommitSha;

    /**
     * The source the student reads, with its blank markers.
     */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "source", nullable = false, updatable = false)
    private String source;

    /**
     * The parsed answer key, as JSON. Never sent to a student.
     */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "answer_key", nullable = false, updatable = false)
    private String answerKey;

    /**
     * Instant the version was created.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
