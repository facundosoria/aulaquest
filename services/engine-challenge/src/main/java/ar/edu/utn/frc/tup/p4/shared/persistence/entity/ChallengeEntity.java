package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * Persistence scaffold for the stable identity and lifecycle of a challenge.
 */
@Entity
@Table(name = "challenge")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChallengeEntity {

    /** Challenge identifier. */
    @Id
    private UUID id;

    /** Organization that owns the challenge; it never changes. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Authoring teacher identifier. */
    private UUID authorId;

    /** Course cohort that owns the challenge; null when only its author owns it.
     * Set at creation and never updated, so it has no setter. */
    @Setter(AccessLevel.NONE)
    @Column(name = "course_cohort_id", updatable = false)
    private String courseCohortId;

    /** Challenge type. */
    @Enumerated(EnumType.STRING)
    private ChallengeType type;

    /** Challenge status. */
    @Enumerated(EnumType.STRING)
    private ChallengeStatus status;

    /** Current version number. */
    private Integer currentVersion;
    /** User who created the challenge; today always the author. */
    private UUID createdBy;
    /** Creation time. */
    private LocalDateTime createdAt;
    /** Last update time. */
    private LocalDateTime updatedAt;
    /** Logical deletion time, when applicable. */
    private LocalDateTime archivedAt;
    /** Instant from which attempts may be opened; null means "when published". */
    private LocalDateTime opensAt;
    /** Next instant the opening sweep may retry a draft that was not ready. */
    private LocalDateTime openingRetryAt;
    /** Whether content confirmation and the opening sweep may publish this draft. */
    @Builder.Default
    @Column(name = "auto_publish", nullable = false)
    private boolean autoPublish = true;

    /** IDE tutorial: no rewards, always approved; set at creation. */
    @Column(name = "ide_tutorial", nullable = false, updatable = false)
    private boolean ideTutorial;

    /** Origin challenge of a cohort copy; null for authored challenges. */
    @Column(name = "source_challenge_id", updatable = false)
    private UUID sourceChallengeId;

    /** Origin academic version copied; null for authored challenges. */
    @Column(name = "source_version", updatable = false)
    private Integer sourceVersion;

    /** Origin author; provenance only, never an access rule. */
    @Column(name = "source_author_id", updatable = false)
    private UUID sourceAuthorId;

    /** Whether an organization owns this challenge.
     * @param organization caller organization
     * @return true when it is the owning organization
     */
    public boolean belongsTo(UUID organization) {
        return organizationId != null && organizationId.equals(organization);
    }

    /**
     * Whether this row still has the ownership observed before it was locked.
     *
     * @param organization observed organization
     * @param author observed author
     * @param cohort observed course cohort
     * @return true when none of them changed
     */
    public boolean hasOwnership(UUID organization, UUID author, String cohort) {
        return Objects.equals(organizationId, organization) && Objects.equals(authorId, author)
                && Objects.equals(courseCohortId, cohort);
    }
}
