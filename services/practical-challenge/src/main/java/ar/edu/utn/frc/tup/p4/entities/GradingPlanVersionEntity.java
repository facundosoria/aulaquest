package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/** Append-only canonical content; academic publication is not owned by an inference. */
@Entity
@Table(name = "grading_plan_versions", uniqueConstraints = {
        @UniqueConstraint(name = "uq_grading_plan_number", columnNames = {"challenge_id", "version"}),
        @UniqueConstraint(name = "uq_grading_plan_owner", columnNames = {"plan_version_id", "challenge_id"})})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanVersionEntity {
    /** Immutable version identity. */
    @Id @Column(name = "plan_version_id", updatable = false) private UUID id;
    /** Challenge owner. */
    @Column(name = "challenge_id", nullable = false, updatable = false, length = GradingPlanLimits.RESOURCE_ID_LENGTH)
    private String challengeId;
    /** Challenge-local version number. */
    @Column(nullable = false, updatable = false) private int version;
    /** Exact normalized source, including private teacher sections. */
    @Column(name = "document_content", nullable = false, updatable = false, columnDefinition = "text") private String documentContent;
    /** Digest of normalized bytes, not a prompt approval. */
    @Column(name = "content_hash", nullable = false, updatable = false, length = GradingPlanLimits.HASH_LENGTH) private String contentHash;
    /** Captured adapter policy, independent of future defaults. */
    @Column(name = "adapter_policy_version", nullable = false, updatable = false, length = GradingPlanLimits.POLICY_VERSION_LENGTH)
    private String adapterPolicyVersion;
    /** Authenticated creator at allocation. */
    @Column(name = "created_by", nullable = false, updatable = false, length = GradingPlanLimits.ACTOR_ID_LENGTH) private String createdBy;
    /** Allocation instant. */
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;

    /**
     * Creates a new insert-only version; persistence must use INSERT, not assigned-ID merge.
     * @param identity server-generated identity
     * @param owner challenge owner
     * @param number next serialized sequence
     * @param content normalized private document
     * @param hash digest of exact content
     * @param creator authenticated creator
     * @param policy captured adapter policy
     */
    public GradingPlanVersionEntity(UUID identity, String owner, int number, String content, String hash, String creator, String policy) {
        id = identity;
        challengeId = owner;
        version = number;
        documentContent = content;
        contentHash = hash;
        adapterPolicyVersion = policy;
        createdBy = creator;
        createdAt = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    }
}
