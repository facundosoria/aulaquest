package ar.edu.utn.frc.tup.p4.reporting.dtos.organization;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

/**
 * Organization metadata from Tema 01 for exported report covers.
 */
@Getter
@EqualsAndHashCode
@ToString
public final class OrganizationReportProfile {

    /** Human-readable organization display name. */
    @JsonProperty("display_name")
    private final String displayName;

    /** URL-friendly organization slug. */
    private final String slug;

    /** Lifecycle status reported by Tema 01. */
    private final String status;

    /**
     * Builds an immutable report profile with organization metadata.
     *
     * @param profileDisplayName name shown on cover and watermark
     * @param profileSlug        URL-friendly organization slug
     * @param profileStatus      lifecycle status from Tema 01
     */
    public OrganizationReportProfile(
            final String profileDisplayName,
            final String profileSlug,
            final String profileStatus) {
        this.displayName = profileDisplayName;
        this.slug = profileSlug;
        this.status = profileStatus;
    }

    /**
     * Wraps a standalone display name when slug and status metadata are unavailable.
     *
     * @param profileDisplayName human-readable organization name.
     * @return profile containing only the display name.
     */
    public static OrganizationReportProfile ofName(final String profileDisplayName) {
        return new OrganizationReportProfile(profileDisplayName, null, null);
    }
}
