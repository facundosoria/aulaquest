package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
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

/** Immutable private authoring snapshot, never serialized as a public entity. */
@Entity
@Table(name = "reference_solution_revisions")
@Immutable
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ReferenceSolutionEntity {
    /** UUID text storage width. */
    private static final int ID_LENGTH = 36;
    /** SHA-256 hexadecimal width. */
    private static final int HASH_LENGTH = 64;
    /** Git commit storage width. */
    private static final int COMMIT_LENGTH = 40;
    /** Private revision identifier. */
    @Id
    @Column(name = "revision_id", nullable = false, updatable = false)
    private UUID id;
    /** Owning challenge, deliberately without a navigable entity association. */
    @Column(name = "challenge_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String challengeId;
    /** Sequence assigned under the challenge row lock. */
    @Column(name = "revision_number", nullable = false, updatable = false)
    private int revisionNumber;
    /** Private content, omitted from diagnostic representations. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(nullable = false, updatable = false, columnDefinition = "text")
    private String content;
    /** Hash of the exact UTF-8 reference. */
    @Column(name = "content_hash", nullable = false, updatable = false, length = HASH_LENGTH)
    private String contentHash;
    /** Teacher-confirmed template version. */
    @Column(name = "template_commit_sha", nullable = false, updatable = false, length = COMMIT_LENGTH)
    private String templateCommitSha;
    /** Hash of the confirmed statement. */
    @Column(name = "statement_hash", nullable = false, updatable = false, length = HASH_LENGTH)
    private String statementHash;
    /** Authenticated challenge creator. */
    @Column(name = "created_by", nullable = false, updatable = false)
    private String createdBy;
    /** Confirmation timestamp assigned by the server. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Builder diagnostics also redact content before a revision is persisted. */
    public static final class ReferenceSolutionEntityBuilder {
        /** Creates a private snapshot builder. */
        private ReferenceSolutionEntityBuilder() {
            // Constructed only through the entity's generated builder factory.
        }

        /** {@inheritDoc} */
        @Override
        public String toString() {
            return "ReferenceSolutionEntityBuilder[content=[REDACTED]]";
        }
    }
}
