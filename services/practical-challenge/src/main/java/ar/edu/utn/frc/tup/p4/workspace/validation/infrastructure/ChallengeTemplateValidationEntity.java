package ar.edu.utn.frc.tup.p4.workspace.validation.infrastructure;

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

import java.time.Instant;
import java.util.UUID;

/**
 * Stored report of the validation of one template version. It is a child of its challenge and owns no organization:
 * it inherits the one of the challenge through the foreign key. The report is kept as JSON text, portable between
 * H2 and PostgreSQL.
 */
@Entity
@Table(name = "challenge_template_validations", uniqueConstraints = @UniqueConstraint(
        name = "uq_challenge_template_validation",
        columnNames = {"challenge_id", "main_sha", "tests_sha", "validator_version"}))
@Immutable
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class ChallengeTemplateValidationEntity {

    /** Width of a challenge id. */
    private static final int ID_LENGTH = 36;

    /** Width of a commit sha. */
    private static final int SHA_LENGTH = 40;

    /** Width of the rule set version. */
    private static final int VERSION_LENGTH = 16;

    /** Width of the status name. */
    private static final int STATUS_LENGTH = 24;

    /** Identity of the stored report. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** The challenge the report belongs to, and from which it inherits the organization. */
    @Column(name = "challenge_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String challengeId;

    /** The template version the commits belong to, when known. */
    @Column(name = "version_id", updatable = false)
    private UUID versionId;

    /** The validated main commit. */
    @Column(name = "main_sha", nullable = false, updatable = false, length = SHA_LENGTH)
    private String mainSha;

    /** The validated tests commit, empty when the branch does not exist. */
    @Column(name = "tests_sha", nullable = false, updatable = false, length = SHA_LENGTH)
    private String testsSha;

    /** Version of the rule set that produced the report. */
    @Column(name = "validator_version", nullable = false, updatable = false, length = VERSION_LENGTH)
    private String validatorVersion;

    /** Outcome of the validation. */
    @Column(name = "status", nullable = false, updatable = false, length = STATUS_LENGTH)
    private String status;

    /** The report as JSON. */
    @Column(name = "report", nullable = false, updatable = false, columnDefinition = "text")
    private String report;

    /** When the report was stored. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
