package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Execution profile (language + sandbox image) that can be associated with
 * a {@link ChallengeTypeEntity}.
 */
@Entity
@Table(name = "profiles")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ProfileEntity {

    /**
     * Fixed length of the UUID identifiers of this domain.
     */
    private static final int ID_LENGTH = 36;

    /**
     * Maximum length of the profile name.
     */
    private static final int NAME_LENGTH = 30;

    /**
     * Profile identifier.
     */
    @Id
    @Column(name = "profile_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String id;

    /**
     * Descriptive name of the profile.
     */
    @Column(nullable = false, length = NAME_LENGTH)
    private String name;

    /**
     * Identifier of the sandbox image used to run the code. It can be null
     * if no image is configured yet.
     */
    @Column(name = "sandbox_image_id")
    private String sandboxImageId;

    /**
     * Programming language of this profile.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "language_id", nullable = false)
    private LanguageEntity language;

    /**
     * Version number of the profile within the catalog.
     */
    @Column(nullable = false)
    private int version;

    /**
     * Indicates whether this version of the profile is active.
     */
    @Column(name = "is_active", nullable = false)
    private boolean active;
}
