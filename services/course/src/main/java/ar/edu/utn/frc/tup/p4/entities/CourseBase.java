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
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Reusable academic definition used to create cohorts.
 */
@Entity
@Table(name = "course_base")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class CourseBase {

    /** Maximum Course Base short name length. */
    public static final int MAX_SHORT_NAME_LENGTH = 50;

    /** Maximum Course Base name length. */
    public static final int MAX_NAME_LENGTH = 200;

    /** Maximum Course Base short description length. */
    private static final int MAX_SHORT_DESCRIPTION_LENGTH = 255;

    /** Maximum Course Base long description length. */
    private static final int MAX_LONG_DESCRIPTION_LENGTH = 4000;

    /** Course Base identifier. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Institution that owns the Course Base. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "institution_id", nullable = false)
    private Institution institution;

    /** Organization that owns this academic definition and all its cohorts. */
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    /** Course Base short name (code/acronym). */
    @Column(name = "short_name", length = MAX_SHORT_NAME_LENGTH)
    private String shortName;

    /** Course Base name / full name. */
    @Column(nullable = false, length = MAX_NAME_LENGTH)
    private String name;

    /** Optional short description for course previews and cards. */
    @Column(name = "short_description", length = MAX_SHORT_DESCRIPTION_LENGTH)
    private String shortDescription;

    /** Optional long comprehensive description. */
    @Column(name = "long_description", length = MAX_LONG_DESCRIPTION_LENGTH)
    private String longDescription;

    /** Creation timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** Last state change timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private LocalDateTime lastUpdatedDatetime;

    /** User that created the Course Base. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** User that last updated the Course Base. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /** Whether the Course Base is active. */
    @Column(name = "is_active", nullable = false)
    private boolean active;

    /** Creates a Course Base for an explicit, gateway-validated organization.
     * @param ownerInstitution institution of the definition
     * @param courseShortName optional short name
     * @param courseName full name
     * @param shortDesc optional short description
     * @param longDesc optional long description
     * @param userId creating user
     * @param owningOrganizationId gateway organization
     */
    public CourseBase(Institution ownerInstitution, String courseShortName,
                      String courseName, String shortDesc, String longDesc, UUID userId,
                      UUID owningOrganizationId) {
        this.institution = ownerInstitution;
        this.organizationId = java.util.Objects.requireNonNull(owningOrganizationId);
        this.shortName = courseShortName;
        this.name = courseName;
        this.shortDescription = shortDesc;
        this.longDescription = longDesc;
        this.createdDatetime = LocalDateTime.now();
        this.lastUpdatedDatetime = this.createdDatetime;
        this.createdUser = userId;
        this.lastUpdatedUser = userId;
        this.active = true;
    }

    /** Prevents a web request from persisting a resource of another tenant. */
    @PrePersist
    @PreUpdate
    public void validateOrganization() {
        if (organizationId != null) {
            OrganizationScope.requireVisible(organizationId);
        }
    }

    /**
     * Replaces names and descriptions and records the updating user.
     * @param courseShortName new short name, or null
     * @param courseName new name
     * @param shortDesc new short description, or null
     * @param longDesc new long description, or null
     * @param userId authenticated user updating the Course Base
     */
    public void update(String courseShortName, String courseName, String shortDesc, String longDesc, UUID userId) {
        this.shortName = courseShortName;
        this.name = courseName;
        this.shortDescription = shortDesc;
        this.longDescription = longDesc;
        this.lastUpdatedDatetime = LocalDateTime.now();
        this.lastUpdatedUser = userId;
    }

    /**
     * Marks this Course Base as inactive.
     */
    public void deactivate() {
        deactivate(null);
    }

    /**
     * Marks this Course Base as inactive and records the updating user.
     *
     * @param userId authenticated user updating the Course Base
     */
    public void deactivate(UUID userId) {
        this.active = false;
        this.lastUpdatedDatetime = LocalDateTime.now();
        this.lastUpdatedUser = userId;
    }

    /**
     * Marks this Course Base as active.
     */
    public void activate() {
        activate(null);
    }

    /**
     * Marks this Course Base as active and records the updating user.
     *
     * @param userId authenticated user updating the Course Base
     */
    public void activate(UUID userId) {
        this.active = true;
        this.lastUpdatedDatetime = LocalDateTime.now();
        this.lastUpdatedUser = userId;
    }
}
