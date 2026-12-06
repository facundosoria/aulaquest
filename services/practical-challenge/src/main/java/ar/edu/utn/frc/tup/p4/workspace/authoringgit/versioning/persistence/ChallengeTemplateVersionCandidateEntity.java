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

import java.time.Instant;
import java.util.UUID;

/**
 * A commit object a web authoring stage prepared, recorded before its ref is
 * updated so recovery can prove the effect belongs to the operation.
 */
@Entity
@Table(name = "challenge_template_version_candidate")
@Immutable
@IdClass(TemplateVersionRefKey.class)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ChallengeTemplateVersionCandidateEntity {

    /** SHA-256 digest storage width. */
    private static final int KEY_LENGTH = 64;

    /** Operation that prepared the commit. */
    @Id
    @Column(name = "version_id", nullable = false, updatable = false)
    private UUID versionId;

    /** Stable SHA-256 key of the full ref name. */
    @Id
    @Column(name = "ref_key", nullable = false, updatable = false, length = KEY_LENGTH)
    private String refKey;

    /** Full branch ref name, stored as text so every Git-valid name fits. */
    @Column(name = "ref_name", nullable = false, updatable = false, columnDefinition = "text")
    private String refName;

    /** Prepared immutable commit sha. */
    @Column(name = "candidate_sha", nullable = false, updatable = false, length = KEY_LENGTH)
    private String candidateSha;

    /** Instant the candidate was recorded. */
    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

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
