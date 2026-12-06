package ar.edu.utn.frc.tup.p4.vpcr.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import java.util.UUID;

/** Persisted comment belonging to a VPCR submission. */
@Entity
@Immutable
@Table(name = "vpcr_submission_comment")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReviewCommentEntity {
    /** Maximum file path length. */
    private static final int FILE_PATH_LENGTH = 512;
    /** Maximum comment body length. */
    private static final int BODY_LENGTH = 2000;
    /** Short enum column length. */
    private static final int ENUM_LENGTH = 16;
    /** Medium enum column length. */
    private static final int SEVERITY_LENGTH = 50;
    /** Diff side column length. */
    private static final int SIDE_LENGTH = 10;
    /** Pull-request part column length. */
    private static final int PR_PART_LENGTH = 32;
    /** Database identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Owning submission. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "review_submission_id", nullable = false)
    private ReviewSubmissionEntity reviewSubmission;

    /** Stable request order. */
    @Column(nullable = false)
    private Integer position;

    /** File path. */
    @Column(name = "file_path", length = FILE_PATH_LENGTH)
    private String filePath;

    /** Target type. */
    @Column(name = "target_type", nullable = false, length = ENUM_LENGTH)
    private String targetType;

    /** First affected line. */
    @Column(name = "start_line")
    private Integer startLine;

    /** Last affected line. */
    @Column(name = "end_line")
    private Integer endLine;

    /** Diff side. */
    @Column(length = SIDE_LENGTH)
    private String side;

    /** Pull-request part. */
    @Column(name = "pr_part", length = PR_PART_LENGTH)
    private String prPart;

    /** Branch role. */
    @Column(name = "branch_role", length = ENUM_LENGTH)
    private String branchRole;

    /** Severity. */
    @Column(nullable = false, length = SEVERITY_LENGTH)
    private String severity;

    /** Comment body. */
    @Column(nullable = false, length = BODY_LENGTH)
    private String body;

    /** Optional suggested replacement. */
    @Column(name = "suggested_fix", length = BODY_LENGTH)
    private String suggestedFix;
}
