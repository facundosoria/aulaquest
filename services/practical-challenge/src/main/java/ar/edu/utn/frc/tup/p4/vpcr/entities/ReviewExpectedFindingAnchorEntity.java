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
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/** Private immutable identity of one expected-finding anchor. */
@Entity
@Table(name = "vpcr_expected_finding_anchor", uniqueConstraints = @UniqueConstraint(
        columnNames = {"finding_id", "side", "start_line", "end_line"}))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReviewExpectedFindingAnchorEntity {
    /** Side column length. */
    private static final int SIDE_LENGTH = 8;
    /** Hash and fingerprint column length. */
    private static final int IDENTITY_LENGTH = 100;
    /** Database identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Finding owning the anchor. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "finding_id", nullable = false, updatable = false)
    private ReviewExpectedFindingEntity finding;

    /** Stable request position. */
    @Column(nullable = false)
    private Integer position;

    /** Diff side. */
    @Column(nullable = false, length = SIDE_LENGTH)
    private String side;

    /** Inclusive first line. */
    @Column(name = "start_line", nullable = false)
    private Integer startLine;

    /** Inclusive last line. */
    @Column(name = "end_line", nullable = false)
    private Integer endLine;

    /** Diff identity used by this anchor. */
    @Column(name = "diff_hash", nullable = false, length = IDENTITY_LENGTH)
    private String diffHash;

    /** D36 content fingerprint. */
    @Column(nullable = false, length = IDENTITY_LENGTH)
    private String fingerprint;

    /** Whether the anchor needs teacher intervention. */
    @Column(nullable = false)
    private boolean stale;

    /** Updates the anchor position while preserving READY immutability.
     * @param value new position
     */
    public void setPosition(Integer value) {
        ensureMutable();
        position = value;
    }

    /** Updates the owning finding while preserving READY immutability.
     * @param value new finding
     */
    public void setFinding(ReviewExpectedFindingEntity value) {
        ensureMutable();
        finding = value;
    }

    /** Updates the side while preserving READY immutability.
     * @param value new side
     */
    public void setSide(String value) {
        ensureMutable();
        side = value;
    }

    /** Updates the start line while preserving READY immutability.
     * @param value new start line
     */
    public void setStartLine(Integer value) {
        ensureMutable();
        startLine = value;
    }

    /** Updates the end line while preserving READY immutability.
     * @param value new end line
     */
    public void setEndLine(Integer value) {
        ensureMutable();
        endLine = value;
    }

    /** Updates the diff hash while preserving READY immutability.
     * @param value new diff hash
     */
    public void setDiffHash(String value) {
        ensureMutable();
        diffHash = value;
    }

    /** Updates the fingerprint while preserving READY immutability.
     * @param value new fingerprint
     */
    public void setFingerprint(String value) {
        ensureMutable();
        fingerprint = value;
    }

    /** Updates stale status while preserving READY immutability.
     * @param value new stale status
     */
    public void setStale(boolean value) {
        ensureMutable();
        stale = value;
    }

    private void ensureMutable() {
        if (finding != null && finding.getVersion() != null && finding.getVersion().isReady()) {
            throw new IllegalStateException("A READY VPCR anchor is immutable");
        }
    }
}
