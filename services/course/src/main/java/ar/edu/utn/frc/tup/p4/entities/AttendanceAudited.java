package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/** Identifier and audit columns shared by the attendance tables. */
@MappedSuperclass
@SuppressWarnings("PMD.AbstractClassWithoutAbstractMethod")
@Getter
@Setter
@NoArgsConstructor
public abstract class AttendanceAudited {

    /** Length of the columns that hold an enum literal. */
    public static final int ENUM_LENGTH = 10;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Creation timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** Identifier of the user who created the row. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** Last update timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private LocalDateTime lastUpdatedDatetime;

    /** Identifier of the user who last changed the row. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /** Logical flag; for attendance statuses it is the "active" attribute. */
    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    /** Initializes the audit timestamps before insertion. */
    @PrePersist
    public void prePersist() {
        if (createdDatetime == null) {
            createdDatetime = LocalDateTime.now();
        }
        if (lastUpdatedDatetime == null) {
            lastUpdatedDatetime = createdDatetime;
        }
    }

    /** Refreshes the modification timestamp before an update. */
    @PreUpdate
    public void preUpdate() {
        lastUpdatedDatetime = LocalDateTime.now();
    }

    /**
     * Stamps who creates the row; the same user is the last one to change it.
     *
     * @param userId identifier of the authenticated user
     */
    public void markCreatedBy(UUID userId) {
        createdUser = userId;
        lastUpdatedUser = userId;
    }

    /**
     * Stamps who changes the row.
     *
     * @param userId identifier of the authenticated user
     */
    public void markUpdatedBy(UUID userId) {
        lastUpdatedUser = userId;
    }
}
