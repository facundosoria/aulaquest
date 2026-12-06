package ar.edu.utn.frc.tup.p4.community.moderation.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * JPA entity mapped to the content_reports table.
 */
@Entity
@Table(name = "content_reports")
@Getter
@Setter
@NoArgsConstructor
public class ContentReportEntity {

    /** Status of a freshly created, still unreviewed report. */
    public static final String STATUS_PENDING = "PENDING";

    /** Unique identifier of the report. */
    @Id
    private UUID id;

    /** Cohort the reported content belongs to. */
    @Column(name = "cohort_id", nullable = false)
    private UUID cohortId;

    /** Reported content kind ('POST', 'ANSWER' or 'COMMENT'). */
    @Column(name = "target_type", nullable = false)
    private String targetType;

    /** Identifier of the reported content. */
    @Column(name = "target_id", nullable = false)
    private UUID targetId;

    /** User who filed the report. */
    @Column(name = "reporter_user_id", nullable = false)
    private UUID reporterUserId;

    /** Reason of the report. */
    @Column(name = "reason", nullable = false)
    private String reason;

    /** Free text detail, mandatory when the reason is 'OTHER'. */
    @Column(name = "description")
    private String description;

    /** Report status ('PENDING', 'RESOLVED' or 'DISMISSED'). */
    @Column(name = "status", nullable = false)
    private String status;

    /** Moderator who resolved the report, or null while pending. */
    @Column(name = "reviewed_by_user_id")
    private UUID reviewedByUserId;

    /** Instant the report was resolved, or null while pending. */
    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    /** Resolution notes left by the moderator, or null. */
    @Column(name = "resolution_notes")
    private String resolutionNotes;

    /** Creation timestamp. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
