package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * External provider integration associated with a Course Cohort.
 */
@Entity
@Table(name = "course_integration")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CourseIntegration {

    /** Maximum allowed characters for the provider type column. */
    public static final int MAX_PROVIDER_TYPE_LENGTH = 50;

    /** Maximum allowed characters for the organization name column. */
    public static final int MAX_ORGANIZATION_NAME_LENGTH = 200;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Cohort associated with this integration. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_cohort_id", nullable = false)
    private CourseCohort courseCohort;

    /** Provider type identifier (e.g. GITHUB). */
    @Column(name = "provider_type", nullable = false, length = MAX_PROVIDER_TYPE_LENGTH)
    private String providerType;

    /** External organization name (e.g. GitHub organization). */
    @Column(name = "organization_name", nullable = false, length = MAX_ORGANIZATION_NAME_LENGTH)
    private String organizationName;

    /** Internal installation identifier (not exposed to clients). */
    @Column(name = "installation_id")
    private String installationId;

    /** Reference to stored credentials/secrets (not exposed to clients). */
    @Column(name = "credential_ref")
    private String credentialRef;

    /** Creation timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** Identifier of the user who created this integration. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** Last update timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private LocalDateTime lastUpdatedDatetime;

    /** Identifier of the user who last updated this integration. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /** Whether the integration is currently active. */
    @Column(name = "is_active", nullable = false)
    private boolean active;

    /**
     * Creates an active integration configuration for a cohort.
     *
     * @param cohort assigned cohort
     * @param assignedProviderType external provider type
     * @param assignedOrganizationName external organization name
     * @param actingUser identifier of the creating user
     */
    public CourseIntegration(CourseCohort cohort, String assignedProviderType,
                             String assignedOrganizationName, UUID actingUser) {
        this.courseCohort = cohort;
        this.providerType = assignedProviderType;
        this.organizationName = assignedOrganizationName;
        this.createdUser = actingUser;
        this.lastUpdatedUser = actingUser;
        this.active = true;
        this.createdDatetime = LocalDateTime.now();
        this.lastUpdatedDatetime = this.createdDatetime;
    }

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
}
