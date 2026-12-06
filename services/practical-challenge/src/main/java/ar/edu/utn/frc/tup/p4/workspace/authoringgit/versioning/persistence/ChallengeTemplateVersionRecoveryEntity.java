package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence;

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

import java.time.Instant;
import java.util.UUID;

/**
 * Operator evidence that a pending write was reconciled only after the previous
 * writer and the upstream repository were proven quiescent.
 */
@Entity
@Table(name = "challenge_template_version_recovery")
@Immutable
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ChallengeTemplateVersionRecoveryEntity {

    /** Operator id storage width. */
    private static final int OPERATOR_LENGTH = 255;

    /** Reason storage width. */
    private static final int REASON_LENGTH = 1000;

    /** Pending operation that was reconciled. */
    @Id
    @Column(name = "version_id", nullable = false, updatable = false)
    private UUID versionId;

    /** Operator that invoked the privileged reconciliation. */
    @Column(name = "operator_id", nullable = false, updatable = false, length = OPERATOR_LENGTH)
    private String operatorId;

    /** Why quiescence was considered proven. */
    @Column(nullable = false, updatable = false, length = REASON_LENGTH)
    private String reason;

    /** Instant the evidence was recorded. */
    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;
}
