package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefChangeKind;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
 * One ref change journaled before the operation reaches upstream.
 */
@Entity
@Table(name = "challenge_template_version_change")
@Immutable
@IdClass(TemplateVersionRefKey.class)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ChallengeTemplateVersionChangeEntity {

    /** SHA-256 digest storage width. */
    private static final int KEY_LENGTH = 64;

    /** Kind storage width. */
    private static final int KIND_LENGTH = 16;

    /** Operation that intends the change. */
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

    /** Observed old commit, null or zero when the branch was absent. */
    @Column(name = "expected_old_sha", updatable = false, length = KEY_LENGTH)
    private String expectedOldSha;

    /** Requested new commit; null for a delete or an unknown web content commit. */
    @Column(name = "new_sha", updatable = false, length = KEY_LENGTH)
    private String newSha;

    /** Kind of change. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = KIND_LENGTH)
    private TemplateRefChangeKind kind;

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
