package ar.edu.utn.frc.tup.p4.vpcr.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostUpdate;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;
import java.util.Objects;

/** Original and modified source snapshot for one VPCR version. */
@Entity
@Table(name = "vpcr_content_file", uniqueConstraints = @UniqueConstraint(columnNames = {"version_id", "path"}))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReviewContentFileEntity {
    /** Maximum path length. */
    private static final int PATH_LENGTH = 512;
    /** Maximum stored file content length. */
    private static final int CONTENT_LENGTH = 131072;
    /** Database identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Owning immutable version. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "version_id", nullable = false, updatable = false)
    private ReviewContentVersionEntity version;

    /** Relative file path. */
    @Column(nullable = false, length = PATH_LENGTH)
    private String path;

    /** Stable ordering position. */
    @Column(nullable = false)
    private Integer position;

    /** Original file content. */
    @Column(name = "original_content", length = CONTENT_LENGTH)
    private String originalContent;

    /** Modified file content. */
    @Column(name = "modified_content", length = CONTENT_LENGTH)
    private String modifiedContent;

    /** Snapshot used to reject updates to files owned by a READY version. */
    @Transient
    private String readySnapshot;

    /** Captures the state of a loaded file in a READY version.
     */
    @PostLoad
    @PostUpdate
    void captureReadySnapshot() {
        if (version != null && version.isReady()) {
            readySnapshot = immutableState();
        }
    }

    /** Rejects direct file changes after the parent version is READY.
     */
    @PreUpdate
    void rejectReadyMutation() {
        if (readySnapshot != null && !Objects.equals(readySnapshot, immutableState())) {
            throw new IllegalStateException("A READY VPCR content file is immutable");
        }
    }

    private String immutableState() {
        return String.join("\u0000", Objects.toString(path, ""), Objects.toString(position, ""),
                Objects.toString(originalContent, ""), Objects.toString(modifiedContent, ""));
    }
}
