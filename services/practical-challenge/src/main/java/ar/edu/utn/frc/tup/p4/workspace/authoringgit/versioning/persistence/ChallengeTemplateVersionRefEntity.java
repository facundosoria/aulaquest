package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRef;

import org.hibernate.annotations.Immutable;

import java.util.UUID;

/**
 * One branch of the complete immutable ref map of a finalized version.
 */
@Entity
@Table(name = "challenge_template_version_ref")
@Immutable
@IdClass(TemplateVersionRefKey.class)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ChallengeTemplateVersionRefEntity {

    /** SHA-256 digest storage width. */
    private static final int KEY_LENGTH = 64;

    /** Version that owns the branch. */
    @Id
    @Column(name = "version_id", nullable = false, updatable = false)
    private UUID versionId;

    /** Stable SHA-256 key of the full ref name, bounded for the primary key. */
    @Id
    @Column(name = "ref_key", nullable = false, updatable = false, length = KEY_LENGTH)
    private String refKey;

    /** Full branch ref name, stored as text so every Git-valid name fits. */
    @Column(name = "ref_name", nullable = false, updatable = false, columnDefinition = "text")
    private String refName;

    /** Commit the branch pointed at. */
    @Column(name = "commit_sha", nullable = false, updatable = false, length = KEY_LENGTH)
    private String commitSha;

    /**
     * Derives the bounded key from the full ref name when it is missing.
     */
    @PrePersist
    void deriveKey() {
        if (refKey == null) {
            refKey = TemplateRef.digest(refName);
        }
    }

}
