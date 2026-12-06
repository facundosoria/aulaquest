package ar.edu.utn.frc.tup.p4.reporting.dtos.organization;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Identity of an organization answered by users-service (T01), read in
 * snake_case: GET /api/users/organizations/{organizationId}. Only these
 * fields are agreed (tpi-users#259); there is no personal data.
 */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class T01OrganizationDto {

    /** Organization identifier. */
    private String id;

    /** Public slug of the organization. */
    private String slug;

    /** Name of the organization. */
    private String name;

    /** Name shown to the users; null when the organization has none. */
    @JsonProperty("display_name")
    private String displayName;

    /** ACTIVE or SUSPENDED: any of them is answered. */
    private String status;

    /** Optional logo URL or data URL published by Tema 01. */
    @JsonProperty("logo_url")
    private String logoUrl;
}
