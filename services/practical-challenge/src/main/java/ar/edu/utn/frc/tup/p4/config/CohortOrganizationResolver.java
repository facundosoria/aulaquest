package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.UUID;

/**
 * Resolves cohort ownership for service-token calls to Courses.
 * Service calls send the {@code organization_id} query parameter;
 * the gateway asserts person organization through a trusted header.
 * An unresolved cohort is rejected with the generic 404; nothing is assumed.
 */
@FunctionalInterface
public interface CohortOrganizationResolver {

    /** Query parameter Courses reads the organization of a service principal from. */
    String ORGANIZATION_PARAM = "organization_id";

    /** Unknown organization; callers fail closed before calling Courses. */
    CohortOrganizationResolver NONE = courseCohortId -> {
        throw new ResourceNotFoundException();
    };

    /**
     * Resolves the organization of the cohort.
     * @param courseCohortId the cohort the call is about
     * @return the owning organization
     * @throws ResourceNotFoundException when it cannot be resolved
     */
    UUID organizationOf(String courseCohortId);

    /**
     * Appends the {@code organization_id} query parameter to a gateway path template.
     * @param pathTemplate relative path, possibly with URI template placeholders
     * @param organizationId owner to send
     * @return the path template with the required organization parameter
     * @throws ResourceNotFoundException when the organization cannot be resolved
     */
    static String withOrganization(String pathTemplate, UUID organizationId) {
        if (organizationId == null) {
            throw new ResourceNotFoundException();
        }
        return UriComponentsBuilder.fromUriString(pathTemplate)
                .queryParam(ORGANIZATION_PARAM, organizationId)
                .build()
                .toUriString();
    }
}
