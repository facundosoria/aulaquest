package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Active association between an enrollment and a cohort group.
 */
@Entity
@Table(name = "cohort_group_member")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CohortGroupMember {

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Cohort group containing the enrollment. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cohort_group_id", nullable = false)
    private CohortGroup cohortGroup;

    /** Student enrollment assigned to the group. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "enrollment_id", nullable = false)
    private Enrollment enrollment;

    /** Creation timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** Identifier of the user who created this membership. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** Last update timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private LocalDateTime lastUpdatedDatetime;

    /** Identifier of the user who last updated this membership. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /** Logical delete flag. */
    @Column(name = "is_active", nullable = false)
    private boolean active;

    /**
     * JPA lifecycle callback executed before entity is persisted.
     */
    @PrePersist
    public void prePersist() {
        if (this.createdDatetime == null) {
            this.createdDatetime = LocalDateTime.now();
        }
        if (this.lastUpdatedDatetime == null) {
            this.lastUpdatedDatetime = this.createdDatetime;
        }
    }

    /**
     * JPA lifecycle callback executed before entity is updated.
     */
    @PreUpdate
    public void preUpdate() {
        this.lastUpdatedDatetime = LocalDateTime.now();
    }
}
