package ar.edu.utn.frc.tup.p4.vpcr.entities;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import java.time.Instant;
import java.util.Collections;
import java.util.UUID;
import java.util.List;

/** Persisted one-shot VPCR submission. */
@Entity
@Immutable
@Table(name = "vpcr_submission")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReviewSubmissionEntity {
    /** Maximum content hash length. */
    private static final int HASH_LENGTH = 64;
    /** Attempt identifier length. */
    private static final int ATTEMPT_ID_LENGTH = 36;
    /** Summary length. */
    private static final int SUMMARY_LENGTH = 1000;
    /** Decision length. */
    private static final int DECISION_LENGTH = 50;
    /** Idempotency key length. */
    private static final int IDEMPOTENCY_KEY_LENGTH = 200;
    /** Submission status length. */
    private static final int STATUS_LENGTH = 16;
    /** Database identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Attempt identifier. */
    @Column(name = "attempt_id", nullable = false, unique = true, length = ATTEMPT_ID_LENGTH)
    private String attemptId;

    /** Review summary. */
    @Column(length = SUMMARY_LENGTH)
    private String summary;

    /** Review decision. */
    @Column(name = "decision", nullable = false, length = DECISION_LENGTH)
    private String decision;

    /** Submission lifecycle status. */
    @Column(nullable = false, length = STATUS_LENGTH)
    @Builder.Default
    private String status = "SUBMITTED";

    /** Hash of the submitted payload. */
    @Column(name = "content_hash", nullable = false, updatable = false, length = HASH_LENGTH)
    private String contentHash;

    /** Immutable VPCR content version selected at submission time. */
    @Column(name = "content_version_id", updatable = false)
    private UUID contentVersionId;

    /** Monotonic VPCR content version selected at submission time. */
    @Column(name = "content_version_number", updatable = false)
    private Integer contentVersionNumber;

    /** Immutable content snapshot used by the one-shot review. */
    @Column(name = "content_snapshot", columnDefinition = "TEXT", updatable = false)
    private String contentSnapshot;

    /** Client idempotency key. */
    @Column(name = "idempotency_key", updatable = false, length = IDEMPOTENCY_KEY_LENGTH)
    private String idempotencyKey;

    /** Submission timestamp. */
    @Column(name = "submitted_at", nullable = false)
    private Instant submittedAt;

    /** Submitted comments in request order. */
    @OneToMany(mappedBy = "reviewSubmission", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position ASC")
    private List<ReviewCommentEntity> comments;

    /** Returns an immutable view of the submitted comments.
     * @return immutable submitted comments
     */
    public List<ReviewCommentEntity> getComments() {
        return comments == null ? List.of() : Collections.unmodifiableList(comments);
    }

    /** Attaches the comments persisted for this submission.
     * The comments are saved separately; this keeps the in-memory aggregate
     * complete for grading and for the submission response without a reload.
     * @param submittedComments persisted comments
     */
    public void attachComments(List<ReviewCommentEntity> submittedComments) {
        this.comments = submittedComments == null ? List.of() : submittedComments;
    }
}
