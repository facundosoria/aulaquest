package ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.CourseCohortPort;
import ar.edu.utn.frc.tup.p4.config.CohortOwnershipPort;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.CourseCohortUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.CourseHttpConfiguration;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.CohortOrganizationResolver;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Map;
import java.util.UUID;

/**
 * Reads the state of a cohort from the course service with a service token. The cohort is closed
 * when its status is {@code ARCHIVED} or when the course service answers 404, which it does for a
 * missing or deactivated cohort. Any other failure is reported as unavailable and is never read as
 * an open course.
 */
@Component
@EnableConfigurationProperties(CourseCohortProperties.class)
@SuppressWarnings("PMD.CommentSize")
public class HttpCourseCohortAdapter implements CourseCohortPort, CohortOwnershipPort {

    /** Status of an archived cohort. */
    private static final String ARCHIVED = "ARCHIVED";

    /** Client pointed at the gateway, shared with the teaching-membership check. */
    private final RestClient http;

    /** Client-credentials token provider. */
    private final ServiceTokenClient tokens;

    /** Endpoint configuration. */
    private final CourseCohortProperties properties;

    /** Organization of the cohort, sent as {@code organization_id} for the service principal. */
    private final CohortOrganizationResolver organizations;

    /**
     * Creates the adapter without an organization source.
     * @param courseRestClient timeout-aware gateway client
     * @param serviceTokenClient service token provider
     * @param cohortProperties endpoint configuration
     */
    public HttpCourseCohortAdapter(RestClient courseRestClient, ServiceTokenClient serviceTokenClient,
            CourseCohortProperties cohortProperties) {
        this(courseRestClient, serviceTokenClient, cohortProperties, CohortOrganizationResolver.NONE);
    }

    /**
     * Creates the adapter.
     * @param courseRestClient timeout-aware gateway client
     * @param serviceTokenClient service token provider
     * @param cohortProperties endpoint configuration
     * @param cohortOrganizations organization of the cohort for the service-token read
     */
    @Autowired
    public HttpCourseCohortAdapter(@Qualifier(CourseHttpConfiguration.CLIENT_BEAN) RestClient courseRestClient,
            ServiceTokenClient serviceTokenClient, CourseCohortProperties cohortProperties,
            CohortOrganizationResolver cohortOrganizations) {
        this.http = courseRestClient;
        this.tokens = serviceTokenClient;
        this.properties = cohortProperties;
        this.organizations = cohortOrganizations;
    }

    /** {@inheritDoc} */
    @Override
    public boolean isClosed(String courseCohortId) {
        try {
            return read(courseCohortId);
        } catch (HttpClientErrorException.Unauthorized unauthorized) {
            tokens.invalidate(properties.audience(), properties.scope(), organizationOf(courseCohortId));
            return retry(courseCohortId);
        } catch (HttpClientErrorException.NotFound notFound) {
            return true;
        } catch (RestClientException failure) {
            throw new CourseCohortUnavailableException(failure);
        }
    }

    /** {@inheritDoc} */
    @Override
    public void requireOwnedBy(String courseCohortId, UUID organizationId) {
        if (courseCohortId == null || courseCohortId.isBlank() || organizationId == null) {
            throw new ResourceNotFoundException();
        }
        OwnedRead read = tryReadOwned(courseCohortId, organizationId);
        if (read.kind() == ReadKind.UNAUTHORIZED) {
            tokens.invalidate(properties.audience(), properties.scope(), organizationId);
            read = tryReadOwned(courseCohortId, organizationId);
        }
        if (read.kind() == ReadKind.OWNED) {
            return;
        }
        if (read.kind() == ReadKind.MISSING) {
            ResourceNotFoundException missing = new ResourceNotFoundException();
            missing.addSuppressed(read.cause());
            throw missing;
        }
        throw new ProviderTransientException("Courses could not confirm the cohort", read.cause());
    }

    private OwnedRead tryReadOwned(String courseCohortId, UUID organizationId) {
        try {
            readOwned(courseCohortId, organizationId);
            return new OwnedRead(ReadKind.OWNED, null);
        } catch (HttpClientErrorException.Unauthorized unauthorized) {
            return new OwnedRead(ReadKind.UNAUTHORIZED, unauthorized);
        } catch (HttpClientErrorException.NotFound notFound) {
            return new OwnedRead(ReadKind.MISSING, notFound);
        } catch (RestClientException failure) {
            return new OwnedRead(ReadKind.FAILED, failure);
        }
    }

    private void readOwned(String courseCohortId, UUID organizationId) {
        CohortResponse response = http.get()
                .uri(CohortOrganizationResolver.withOrganization(properties.cohortPath(), organizationId),
                        Map.of("courseCohortId", courseCohortId))
                .header("Authorization", "Bearer " + tokens.token(properties.audience(), properties.scope(),
                        organizationId))
                .retrieve()
                .body(CohortResponse.class);
        if (response == null) {
            throw new ProviderTransientException("Courses returned no cohort",
                    new IllegalStateException("empty cohort answer"));
        }
    }

    private boolean retry(String courseCohortId) {
        try {
            return read(courseCohortId);
        } catch (HttpClientErrorException.NotFound notFound) {
            return true;
        } catch (RestClientException failure) {
            throw new CourseCohortUnavailableException(failure);
        }
    }

    private boolean read(String courseCohortId) {
        UUID organizationId = organizationOf(courseCohortId);
        CohortResponse response = http.get()
                .uri(CohortOrganizationResolver.withOrganization(properties.cohortPath(), organizationId),
                        Map.of("courseCohortId", courseCohortId))
                .header("Authorization", "Bearer " + tokens.token(properties.audience(), properties.scope(),
                        organizationId))
                .retrieve()
                .body(CohortResponse.class);
        if (response == null || response.status() == null) {
            throw new CourseCohortUnavailableException(new IllegalStateException("The cohort has no status"));
        }
        return ARCHIVED.equalsIgnoreCase(response.status());
    }

    private UUID organizationOf(String courseCohortId) {
        try {
            return organizations.organizationOf(courseCohortId);
        } catch (DataAccessException failure) {
            throw new CourseCohortUnavailableException(failure);
        }
    }

    /** How one ownership read ended. */
    private enum ReadKind {
        /** The cohort exists inside the organization. */
        OWNED,
        /** The service token was rejected. */
        UNAUTHORIZED,
        /** Courses answered 404 for this organization. */
        MISSING,
        /** Any other failure. */
        FAILED
    }

    /**
     * Result of one ownership read.
     * @param kind how the read ended
     * @param cause the failure behind it, null when owned
     */
    private record OwnedRead(ReadKind kind, RestClientException cause) {
    }

    /**
     * Wire response of the cohort read; only the status matters.
     * @param status the cohort status: DRAFT, ACTIVE or ARCHIVED
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record CohortResponse(String status) {
    }
}
