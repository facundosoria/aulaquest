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
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostUpdate;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Immutable technical content version used by VPCR attempts. */
@Entity
@Table(name = "vpcr_content_version")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReviewContentVersionEntity {
    /** Text column definition shared by long content fields. */
    private static final String TEXT_COLUMN_DEFINITION = "TEXT";
    /** SHA-256 hash length. */
    private static final int HASH_LENGTH = 64;
    /** Status column length. */
    private static final int STATUS_LENGTH = 16;
    /** Programming language column length. */
    private static final int LANGUAGE_LENGTH = 32;
    /** Database identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Parent challenge aggregate. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "content_id", nullable = false, updatable = false)
    private ReviewChallengeEntity content;

    /** Monotonic immutable version number. */
    @Column(name = "version_number", nullable = false, updatable = false)
    private Integer versionNumber;

    /** Version lifecycle status. */
    @Column(nullable = false, length = STATUS_LENGTH)
    private String status;

    /** Version title. */
    @Column(nullable = false)
    private String title;

    /** Version statement. */
    @Column(nullable = false, columnDefinition = TEXT_COLUMN_DEFINITION)
    private String statement;

    /** Programming language. */
    @Column(length = LANGUAGE_LENGTH)
    private String language;

    /** Pull-request number. */
    @Column(name = "pr_number")
    private Integer prNumber;

    /** Pull-request title. */
    @Column(name = "pr_title")
    private String prTitle;

    /** Pull-request description. */
    @Column(name = "pr_description", columnDefinition = TEXT_COLUMN_DEFINITION)
    private String prDescription;

    /** Pull-request author. */
    @Column(name = "pr_author")
    private String prAuthor;

    /** Pull-request state. */
    @Column(name = "pr_state", length = STATUS_LENGTH)
    private String prState;

    /** Head branch. */
    @Column(name = "pr_head_branch")
    private String prHeadBranch;

    /** Base branch. */
    @Column(name = "pr_base_branch")
    private String prBaseBranch;

    /** Review conventions. */
    @Column(columnDefinition = TEXT_COLUMN_DEFINITION)
    private String conventions;

    /** Content hash. */
    @Column(name = "content_hash", length = HASH_LENGTH)
    private String contentHash;

    /** Structured diff snapshot. */
    @Column(columnDefinition = TEXT_COLUMN_DEFINITION)
    private String diff;

    /** Publication timestamp. */
    @Column(name = "ready_at")
    private Instant readyAt;

    /** Publisher identifier. */
    @Column(name = "ready_by")
    private String readyBy;

    /** Immutable file snapshots. */
    @OneToMany(mappedBy = "version", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<ReviewContentFileEntity> files = new ArrayList<>();

    /** Private expected findings authored for this version. */
    @OneToMany(mappedBy = "version", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<ReviewExpectedFindingEntity> expectedFindings = new ArrayList<>();

    /** Snapshot used to reject updates to a READY version. */
    @Transient
    private String readySnapshot;

    /** Returns findings while preventing READY collection mutation.
     * @return draft findings or an immutable READY view
     */
    public List<ReviewExpectedFindingEntity> getExpectedFindings() {
        return isReady() ? Collections.unmodifiableList(expectedFindings) : expectedFindings;
    }

    /** Replaces draft findings while preserving READY immutability.
     * @param replacementFindings replacement finding collection
     */
    public void setExpectedFindings(List<ReviewExpectedFindingEntity> replacementFindings) {
        if (isReady()) {
            throw new IllegalStateException("A READY VPCR content version is immutable");
        }
        if (expectedFindings == null) {
            expectedFindings = new ArrayList<>();
        } else {
            try {
                expectedFindings.clear();
            } catch (UnsupportedOperationException immutable) {
                expectedFindings = new ArrayList<>();
            }
        }
        if (replacementFindings != null) {
            expectedFindings.addAll(replacementFindings);
        }
    }

    /** Returns whether this version is published and selectable.
     * @return whether the status is READY
     */
    public boolean isReady() {
        return "READY".equals(status);
    }

    /** Returns files while preventing collection mutation on a READY version.
     * @return mutable draft files or an immutable READY view
     */
    public List<ReviewContentFileEntity> getFiles() {
        return isReady() ? Collections.unmodifiableList(files) : files;
    }

    /** Replaces draft files while preserving READY immutability.
     * @param replacementFiles replacement file collection
     */
    public void setFiles(List<ReviewContentFileEntity> replacementFiles) {
        if (isReady()) {
            throw new IllegalStateException("A READY VPCR content version is immutable");
        }
        if (files == null) {
            files = new ArrayList<>();
        } else {
            try {
                files.clear();
            } catch (UnsupportedOperationException immutable) {
                files = new ArrayList<>();
            }
        }
        if (replacementFiles != null) {
            files.addAll(replacementFiles);
        }
    }

    /** Captures the state of a loaded READY version.
     */
    @PostLoad
    @PostUpdate
    void captureReadySnapshot() {
        if (isReady()) {
            readySnapshot = immutableState();
        }
    }

    /** Rejects scalar changes to a READY version before persistence.
     */
    @PreUpdate
    void rejectReadyMutation() {
        if (readySnapshot != null && !Objects.equals(readySnapshot, immutableState())) {
            throw new IllegalStateException("A READY VPCR content version is immutable");
        }
    }

    private String immutableState() {
        String fileState = files.stream()
                .map(file -> String.join("\u0000", Objects.toString(file.getPath(), ""),
                        Objects.toString(file.getOriginalContent(), ""),
                        Objects.toString(file.getModifiedContent(), "")))
                .sorted()
                .reduce("", (left, right) -> left + "\u0001" + right);
        return String.join("\u0000", Objects.toString(versionNumber, ""), Objects.toString(status, ""),
                Objects.toString(title, ""), Objects.toString(statement, ""), Objects.toString(language, ""),
                Objects.toString(prNumber, ""), Objects.toString(prTitle, ""), Objects.toString(prDescription, ""),
                Objects.toString(prAuthor, ""), Objects.toString(prState, ""), Objects.toString(prHeadBranch, ""),
                Objects.toString(prBaseBranch, ""), Objects.toString(conventions, ""),
                Objects.toString(contentHash, ""), Objects.toString(diff, ""), Objects.toString(readyAt, ""),
                Objects.toString(readyBy, ""), fileState, expectedFindingState());
    }

    private String expectedFindingState() {
        return expectedFindings.stream()
                .map(finding -> finding.getTitle() + "\u0000" + finding.getSeverity() + "\u0000"
                        + finding.getFilePath() + "\u0000" + finding.getExplanation() + "\u0000"
                        + finding.getAnchors().stream().map(anchor -> anchor.getSide() + "\u0000"
                                + anchor.getStartLine() + "\u0000" + anchor.getEndLine() + "\u0000"
                                + anchor.getDiffHash() + "\u0000" + anchor.getFingerprint() + "\u0000"
                                + anchor.isStale()).sorted().reduce("", (left, right) -> left + right))
                .sorted().reduce("", (left, right) -> left + "\u0001" + right);
    }
}
