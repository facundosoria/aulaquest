package ar.edu.utn.frc.tup.p4.sql.git;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * The SQL answer of an attempt as it was in the frozen commit. Every column is write-once: grading and regrading read
 * this row, so a later push to the repository cannot change a grade.
 */
@Entity
@Table(name = "attempt_sql_answer_snapshots")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class AttemptSqlAnswerSnapshotEntity {

    /** Length of an attempt id. */
    private static final int ID_LENGTH = 36;

    /** Length of a Git object id. */
    private static final int SHA_LENGTH = 40;

    /** Longest answer path. */
    private static final int PATH_LENGTH = 120;

    /** Length of the short codes stored as text. */
    private static final int CODE_LENGTH = 32;

    /**
     * The attempt, which has exactly one snapshot.
     */
    @Id
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String attemptId;

    /**
     * Repository path the answer was read from, fixed by the version of the challenge.
     */
    @Column(name = "answer_path", nullable = false, updatable = false, length = PATH_LENGTH)
    private String answerPath;

    /**
     * Frozen commit, null when the attempt closed without a commit.
     */
    @Column(name = "commit_sha", updatable = false, length = SHA_LENGTH)
    private String commitSha;

    /**
     * Git blob id of the answer file, null when no readable file was found.
     */
    @Column(name = "blob_sha", updatable = false, length = SHA_LENGTH)
    private String blobSha;

    /**
     * What was found at the answer path.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, updatable = false, length = CODE_LENGTH)
    private SqlAnswerOutcome outcome;

    /**
     * The script, empty unless the outcome is {@link SqlAnswerOutcome#PRESENT}.
     */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "script", nullable = false, updatable = false)
    private String script;

    /**
     * Where the frozen commit came from when the deadline froze the attempt, null for a manual submit.
     */
    @Column(name = "head_source", updatable = false, length = CODE_LENGTH)
    private String headSource;

    /**
     * Moment the snapshot was taken.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
