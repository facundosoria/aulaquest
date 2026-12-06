package ar.edu.utn.frc.tup.p4.reporting.services.courseconfig.impl;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.configs.t02.T02ClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.dtos.courseconfig.T02CohortConfigurationDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.courseconfig.T02CohortParameterDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.CohortLivesConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.LivesConfigSource;
import ar.edu.utn.frc.tup.p4.reporting.services.courseconfig.CohortLivesConfigPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

// NOT_SUPPORTED: the HTTP call and the global read never run inside the
// report transaction (see GlobalLivesConfigReader).
/**
 * Effective PAR-12 of a cohort read from course-service (T02) through the
 * Gateway with GET {course-config-path}?organization_id={org}. The Gateway does
 * not forward X-Organization-Id for a service token, so the organization of the
 * request travels as a query parameter; without it T02 cannot scope the cohort
 * and the call is not made. Any failure (no organization, 4xx, 5xx, timeout,
 * unreadable body, PAR-12 missing or invalid) falls back to the global PAR-12.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "reporting.access.t02-course-config-enabled", havingValue = "true")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class T02CohortLivesConfigAdapter implements CohortLivesConfigPort {

    /** Client to T02 with the cohort configuration scope, injected by bean name. */
    private final RestClient t02CourseConfigRestClient;

    /** Settings of the T02 client: path and scope of the configuration read. */
    private final T02ClientProperties properties;

    /** Fallback when T02 gives no usable PAR-12. */
    private final GlobalLivesConfigReader globalLivesConfigReader;

    /**
     * {@inheritDoc}
     */
    @Override
    public CohortLivesConfigDto resolve(String cohortId) {
        return fromT02(cohortId).orElseGet(globalLivesConfigReader::read);
    }

    /**
     * Asks T02 for the effective configuration of the cohort.
     *
     * @param cohortId cohort identifier
     * @return the PAR-12 of the cohort, or empty to fall back to the global
     */
    private Optional<CohortLivesConfigDto> fromT02(String cohortId) {
        if (!isCanonicalUuid(cohortId)) {
            log.warn("Cohort PAR-12 not asked to T02: the cohort id is not a UUID; using the global PAR-12");
            return Optional.empty();
        }
        Optional<UUID> organizationId = currentOrganizationId();
        if (organizationId.isEmpty()) {
            log.warn("Cohort PAR-12 not asked to T02: the request has no organization context; using the global"
                    + " PAR-12 for cohort {}", cohortId);
            return Optional.empty();
        }
        T02CohortConfigurationDto configuration;
        try {
            configuration = t02CourseConfigRestClient.get()
                    .uri(builder -> builder.path(properties.getCourseConfigPath())
                            .queryParam("organization_id", organizationId.get())
                            .build(cohortId))
                    .retrieve()
                    .body(T02CohortConfigurationDto.class);
        } catch (HttpClientErrorException rejected) {
            log.warn("T02 rejected the configuration of cohort {} with {}: check the scope {} and the path {}{};"
                    + " using the global PAR-12", cohortId, rejected.getStatusCode().value(),
                    properties.getCourseConfigScope(), properties.getBasePath(), properties.getCourseConfigPath());
            return Optional.empty();
        } catch (RestClientException unavailable) {
            log.warn("T02 is unavailable for the configuration of cohort {}, using the global PAR-12: {}",
                    cohortId, unavailable.getMessage());
            return Optional.empty();
        } catch (ServiceTokenException noToken) {
            log.warn("No service token for T02 ({}), using the global PAR-12 for cohort {}",
                    noToken.getMessage(), cohortId);
            return Optional.empty();
        }
        Optional<CohortLivesConfigDto> lives = livesOf(configuration);
        if (lives.isEmpty()) {
            log.warn("T02 answered cohort {} without a valid {}, using the global PAR-12", cohortId,
                    LivesConfigValues.LIVES_PARAMETER_KEY);
        }
        return lives;
    }

    /**
     * Organization of the current request, as the Gateway verified it.
     *
     * @return the organization, or empty when there is none or it is invalid
     */
    private static Optional<UUID> currentOrganizationId() {
        try {
            return OrganizationContext.currentOrganizationId();
        } catch (ResponseStatusException invalidOrganization) {
            return Optional.empty();
        }
    }

    /**
     * Extracts the PAR-12 from the configuration of a cohort.
     *
     * @param configuration answer of T02, null when it came without a body
     * @return the capacity, or empty when PAR-12 is missing or invalid
     */
    private static Optional<CohortLivesConfigDto> livesOf(T02CohortConfigurationDto configuration) {
        if (configuration == null || configuration.getParameters() == null) {
            return Optional.empty();
        }
        T02CohortParameterDto lives = configuration.getParameters().get(LivesConfigValues.LIVES_PARAMETER_KEY);
        if (lives == null) {
            return Optional.empty();
        }
        return LivesConfigValues.parse(lives.getValue(), LivesConfigSource.COHORT);
    }

    /**
     * Tells whether the text is a canonical UUID, so nothing else reaches the
     * URL of T02. UUID.fromString alone accepts shortened forms.
     *
     * @param value cohort identifier
     * @return true for the canonical 36 character form, in any letter case
     */
    private static boolean isCanonicalUuid(String value) {
        if (value == null) {
            return false;
        }
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException notAUuid) {
            return false;
        }
    }
}
