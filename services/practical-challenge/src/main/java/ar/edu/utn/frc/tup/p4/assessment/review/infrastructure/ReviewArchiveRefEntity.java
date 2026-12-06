package ar.edu.utn.frc.tup.p4.assessment.review.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Reference from a review session to the verified ZIP stored for an earlier session. The bytes live
 * once per frozen submission; this row only points at them.
 */
@Entity
@Table(name = "assessment_review_archive_refs")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class ReviewArchiveRefEntity {

    /** Review session that reuses the archive. */
    @Id
    @Column(name = "review_id", nullable = false, updatable = false)
    private UUID reviewId;

    /** Session that owns the stored ZIP. */
    @Column(name = "source_review_id", nullable = false, updatable = false)
    private UUID sourceReviewId;

    /**
     * Builds the reference.
     * @param reviewId reusing session
     * @param sourceReviewId session that owns the ZIP
     * @return the row
     */
    public static ReviewArchiveRefEntity of(UUID reviewId, UUID sourceReviewId) {
        return ReviewArchiveRefEntity.builder()
                .reviewId(reviewId)
                .sourceReviewId(sourceReviewId)
                .build();
    }
}
