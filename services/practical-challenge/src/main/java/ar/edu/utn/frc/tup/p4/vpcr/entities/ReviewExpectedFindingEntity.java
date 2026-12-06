package ar.edu.utn.frc.tup.p4.vpcr.entities;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Private expected finding authored for one immutable content version. */
@Entity
@Table(name = "vpcr_expected_finding")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReviewExpectedFindingEntity {
    /** Title column length. */
    private static final int TITLE_LENGTH = 255;
    /** Severity column length. */
    private static final int SEVERITY_LENGTH = 32;
    /** Path column length. */
    private static final int PATH_LENGTH = 512;
    /** Database identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Version owning the finding. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "version_id", nullable = false, updatable = false)
    private ReviewContentVersionEntity version;

    /** Finding title. */
    @Column(nullable = false, length = TITLE_LENGTH)
    private String title;

    /** Contract severity. */
    @Column(nullable = false, length = SEVERITY_LENGTH)
    private String severity;

    /** File referenced by the finding. */
    @Column(name = "file_path", nullable = false, length = PATH_LENGTH)
    private String filePath;

    /** Optional teacher explanation. */
    @Column(columnDefinition = "TEXT")
    private String explanation;

    /** Anchors in their request order. */
    @OneToMany(mappedBy = "finding", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position ASC")
    @Builder.Default
    private List<ReviewExpectedFindingAnchorEntity> anchors = new ArrayList<>();

    /** Returns anchors while preventing READY mutation.
     * @return mutable draft anchors or an immutable READY view
     */
    public List<ReviewExpectedFindingAnchorEntity> getAnchors() {
        return version != null && version.isReady() ? java.util.Collections.unmodifiableList(anchors) : anchors;
    }

    /** Replaces draft anchors only.
     * @param replacementAnchors replacement anchor collection
     */
    public void setAnchors(List<ReviewExpectedFindingAnchorEntity> replacementAnchors) {
        ensureMutable();
        if (anchors == null) {
            anchors = new ArrayList<>();
        } else {
            try {
                anchors.clear();
            } catch (UnsupportedOperationException immutable) {
                anchors = new ArrayList<>();
            }
        }
        if (replacementAnchors != null) {
            anchors.addAll(replacementAnchors);
        }
    }

    /** Updates the finding title while preserving READY immutability.
     * @param value new title
     */
    public void setTitle(String value) {
        ensureMutable();
        title = value;
    }

    /** Updates the finding severity while preserving READY immutability.
     * @param value new severity
     */
    public void setSeverity(String value) {
        ensureMutable();
        severity = value;
    }

    /** Updates the finding path while preserving READY immutability.
     * @param value new path
     */
    public void setFilePath(String value) {
        ensureMutable();
        filePath = value;
    }

    /** Updates the finding explanation while preserving READY immutability.
     * @param value new explanation
     */
    public void setExplanation(String value) {
        ensureMutable();
        explanation = value;
    }

    /** Updates the owning version while preserving READY immutability.
     * @param value new version
     */
    public void setVersion(ReviewContentVersionEntity value) {
        ensureMutable();
        version = value;
    }

    private void ensureMutable() {
        if (version != null && version.isReady()) {
            throw new IllegalStateException("A READY VPCR finding is immutable");
        }
    }
}
