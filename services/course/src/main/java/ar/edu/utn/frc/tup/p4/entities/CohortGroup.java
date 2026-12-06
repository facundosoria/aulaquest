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
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/** Cohort-scoped group that can be referenced by a GROUP restriction. */
@Entity
@Table(name = "cohort_group")
@Getter
@Setter
@NoArgsConstructor
public class CohortGroup {

    /** Maximum length of a cohort-group name. */
    public static final int MAX_NAME_LENGTH = 100;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Cohort that owns the group. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_cohort_id", nullable = false)
    private CourseCohort courseCohort;

    /** Human-readable group name. */
    @Column(name = "name", nullable = false, length = MAX_NAME_LENGTH)
    private String name;

    /** Creation timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** Identifier of the user who created the group. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** Last update timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private LocalDateTime lastUpdatedDatetime;

    /** Identifier of the user who last updated the group. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /** Logical delete flag. */
    @Column(name = "is_active", nullable = false)
    private boolean active;

    /** Initializes audit timestamps before insertion. */
    @PrePersist
    public void prePersist() {
        if (createdDatetime == null) {
            createdDatetime = LocalDateTime.now();
        }
        if (lastUpdatedDatetime == null) {
            lastUpdatedDatetime = createdDatetime;
        }
    }

    /** Updates the modification timestamp before persistence. */
    @PreUpdate
    public void preUpdate() {
        lastUpdatedDatetime = LocalDateTime.now();
    }
}
