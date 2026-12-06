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

import java.time.Instant;
import java.util.UUID;

/** Append-only acknowledgement, separate from the immutable rubric content. */
@Entity
@Table(name = "llm_grading_prompt_approvals")
@Immutable
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class LlmGradingPromptApprovalEntity {

    /** Hexadecimal SHA-256 length. */
    private static final int HASH_LENGTH = 64;

    /** Maximum authenticated creator identity length. */
    private static final int CREATOR_LENGTH = 255;

    /** Exact reviewed rubric identity, also the idempotency key. */
    @Id
    @Column(name = "llm_grading_version_id", nullable = false, updatable = false)
    private UUID id;

    /** Fingerprint of version, platform instructions and rubric preview. */
    @Column(name = "preview_sha256", nullable = false, updatable = false, length = HASH_LENGTH)
    private String previewSha256;

    /** Authenticated creator identity, never accepted from request data. */
    @Column(name = "approved_by", nullable = false, updatable = false, length = CREATOR_LENGTH)
    private String approvedBy;

    /** First successful acknowledgement time, retained on retries. */
    @Column(name = "approved_at", nullable = false, updatable = false)
    private Instant approvedAt;

    /** Source rubric of an inherited approval; null when given directly. */
    @Column(name = "inherited_from_llm_grading_version_id", updatable = false)
    private UUID inheritedFromLlmGradingVersionId;
}
