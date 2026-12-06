package ar.edu.utn.frc.tup.p4.publication.infrastructure;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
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
import java.util.List;
import java.util.UUID;

/**
 * Append-only row of a frozen publication. Every column is non-updatable: a published definition is never
 * rewritten. A challenge has one row per revision (1, 2, ...) and one per operation.
 */
@Entity
@Table(name = "practical_publications", uniqueConstraints = {
        @UniqueConstraint(name = "uk_practical_publication_revision", columnNames = {"challenge_id",
                "revision_number"}),
        @UniqueConstraint(name = "uk_practical_publication_operation", columnNames = {"challenge_id",
                "operation_id"})})
@SuppressWarnings("PMD.CommentSize")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class PublicationEntity {

    /** Width of ids and opaque revisions. */
    private static final int ID_LENGTH = 128;

    /** Width of a full commit sha. */
    private static final int COMMIT_LENGTH = 40;

    /** Width of a SHA-256 in hex. */
    private static final int HASH_LENGTH = 64;

    /** Surrogate key. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Published challenge. */
    @Column(name = "challenge_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String challengeId;

    /** Idempotency key of the operation that froze it. */
    @Column(name = "operation_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String operationId;

    /** Fingerprint of the request that froze it. */
    @Column(name = "request_fingerprint", nullable = false, updatable = false, length = HASH_LENGTH)
    private String fingerprint;

    /** Opaque revision of the academic definition. */
    @Column(name = "draft_revision", nullable = false, updatable = false, length = ID_LENGTH)
    private String draftRevision;

    /** Frozen commit of main. */
    @Column(name = "main_sha", nullable = false, updatable = false, length = COMMIT_LENGTH)
    private String mainSha;

    /** Frozen commit of tests. */
    @Column(name = "tests_sha", nullable = false, updatable = false, length = COMMIT_LENGTH)
    private String testsSha;

    /** Finalized ledger version. */
    @Column(name = "ledger_version_id", nullable = false, updatable = false)
    private UUID ledgerVersionId;

    /** Raw composition hash. */
    @Column(name = "composition_sha256", nullable = false, updatable = false, length = HASH_LENGTH)
    private String compositionSha256;

    /** Canonical composition hash. */
    @Column(name = "composition_canonical_sha256", nullable = false, updatable = false, length = HASH_LENGTH)
    private String compositionCanonicalSha256;

    /** Grading source hash. */
    @Column(name = "evaluation_sha256", nullable = false, updatable = false, length = HASH_LENGTH)
    private String evaluationSha256;

    /** Revision of the whole snapshot. */
    @Column(name = "revision", nullable = false, updatable = false, length = HASH_LENGTH)
    private String revision;

    /** The exact frozen composition text, null for a publication stored before it was kept. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "composition_json", updatable = false, columnDefinition = "text")
    private String compositionJson;

    /** The component ids the evaluation declared, stored as a JSON array; null when it was not frozen. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "declared_components", updatable = false)
    private List<String> declaredComponents;

    /** Storage instant. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Position of this revision among the publications of the challenge, starting at 1. */
    @Column(name = "revision_number", nullable = false, updatable = false)
    private Integer revisionNumber;

    /** Frozen components in snapshot order. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "practical_publication_components", joinColumns = @JoinColumn(name = "publication_id"))
    @OrderColumn(name = "position")
    private List<FrozenComponentRow> components;
}
