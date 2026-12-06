package ar.edu.utn.frc.tup.p4.reporting.configs.t01;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Scope, route and cache of the organization name lookup in users-service
 * (app.integration.t01-organization); the rest is shared, in
 * {@link T01UsersClientProperties}. Agreed in tpi-users#259.
 */
@Getter
@Setter
@NoArgsConstructor
@Validated
@ConfigurationProperties(prefix = "app.integration.t01-organization")
public class T01OrganizationClientProperties {

    /** Default time a name is kept: it changes very little. */
    private static final Duration DEFAULT_CACHE_TTL = Duration.ofMinutes(10);

    /** Default time a failed lookup is not asked again. */
    private static final Duration DEFAULT_FAILURE_TTL = Duration.ofMinutes(1);

    /** Scope that users-service checks on the organization lookup. */
    @NotBlank
    private String scope = "users.organizations.read";

    /** Lookup route, relative to the base path; {organizationId} is the id. */
    @NotBlank
    private String organizationPath = "/organizations/{organizationId}";

    /** How long a name read from T01 is kept. */
    @NotNull
    private Duration cacheTtl = DEFAULT_CACHE_TTL;

    /** How long a failed lookup is remembered, so a report does not wait. */
    @NotNull
    private Duration failureTtl = DEFAULT_FAILURE_TTL;
}
