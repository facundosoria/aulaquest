package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.access.domain.exception.TeachingMembershipUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.config.CohortOrganizationResolver;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Confirms teaching assignments through the course service (T02) with a service
 * token (issue #76). An answer that is not a fully validated active teaching
 * membership denies: the uniform 404, a rejected scope, malformed or mismatched
 * identifiers, inactive assignments and unknown roles all return empty. A 4xx
 * answer is a denial; a 5xx answer, a timeout or a transport failure is an
 * outage and is reported as unavailable, never as a denial and never as a
 * permission. No result is cached, so a revoked assignment stops granting
 * access on the next read.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class HttpTeachingMembershipAdapter implements TeachingMembershipPort {

    /** Timeout-aware client pointed at the Gateway. */
    private final RestClient http;

    /** Client-credentials token provider. */
    private final ServiceTokenClient tokens;

    /** Endpoint and contract configuration. */
    private final TeachingMembershipProperties properties;

    /** Organization of the cohort, sent as {@code organization_id} for the service principal. */
    private final CohortOrganizationResolver organizations;

    /**
     * Creates the adapter without an organization source.
     * @param courseRestClient timeout-aware Gateway client
     * @param serviceTokenClient service token provider
     * @param courseProperties endpoint contract configuration
     */
    public HttpTeachingMembershipAdapter(RestClient courseRestClient, ServiceTokenClient serviceTokenClient,
            TeachingMembershipProperties courseProperties) {
        this(courseRestClient, serviceTokenClient, courseProperties, CohortOrganizationResolver.NONE);
    }

    /**
     * Creates the adapter.
     * @param courseRestClient timeout-aware Gateway client
     * @param serviceTokenClient service token provider
     * @param courseProperties endpoint contract configuration
     * @param cohortOrganizations organization of the cohort for the service-token read
     */
    @Autowired
    public HttpTeachingMembershipAdapter(
            @Qualifier(CourseHttpConfiguration.CLIENT_BEAN) RestClient courseRestClient,
            ServiceTokenClient serviceTokenClient,
            TeachingMembershipProperties courseProperties,
            CohortOrganizationResolver cohortOrganizations) {
        this.http = courseRestClient;
        this.tokens = serviceTokenClient;
        this.properties = courseProperties;
        this.organizations = cohortOrganizations;
    }

    /** {@inheritDoc} */
    @Override
    public Optional<TeachingMembership> teachingMembershipOf(String courseCohortId, String userId) {
        if (blank(courseCohortId) || blank(userId)) {
            return Optional.empty();
        }
        UUID organizationId = organizationOf(courseCohortId);
        try {
            return verify(courseCohortId, userId, token(organizationId));
        } catch (HttpClientErrorException.Unauthorized unauthorized) {
            log.warn("Course teaching-membership call was unauthorized, retrying with a fresh token");
            tokens.invalidate(properties.audience(), properties.scope(), organizationId);
            return retry(courseCohortId, userId, organizationId);
        } catch (RestClientException failure) {
            return classify(courseCohortId, failure);
        }
    }

    private Optional<TeachingMembership> retry(String courseCohortId, String userId, UUID organizationId) {
        try {
            return verify(courseCohortId, userId, token(organizationId));
        } catch (RestClientException retryFailure) {
            return classify(courseCohortId, retryFailure);
        }
    }

    /**
     * Classifies a failed call: a 4xx answer is a denial, anything else (a 5xx
     * answer, a timeout or a transport failure) is an outage and never a
     * permission, so it is reported as unavailable.
     * @param courseCohortId the cohort whose membership was being confirmed
     * @param failure the client failure
     * @return empty only when the failure is a denial
     */
    private Optional<TeachingMembership> classify(String courseCohortId, RestClientException failure) {
        if (failure instanceof HttpClientErrorException clientError && clientError.getStatusCode().is4xxClientError()) {
            return deny(courseCohortId, failure);
        }
        log.warn("Teaching membership of cohort {} could not be confirmed ({}); answering unavailable",
                courseCohortId, failure.getClass().getSimpleName());
        throw new TeachingMembershipUnavailableException(failure);
    }

    private String token(UUID organizationId) {
        return tokens.token(properties.audience(), properties.scope(), organizationId);
    }

    private Optional<TeachingMembership> verify(String courseCohortId, String userId, String token) {
        MembershipResponse response = http.get()
                .uri(CohortOrganizationResolver.withOrganization(properties.membershipsPath(),
                                organizationOf(courseCohortId)),
                        Map.of("courseCohortId", courseCohortId, "userId", userId))
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(MembershipResponse.class);
        return validate(courseCohortId, userId, response);
    }

    private UUID organizationOf(String courseCohortId) {
        try {
            return organizations.organizationOf(courseCohortId);
        } catch (DataAccessException failure) {
            throw new TeachingMembershipUnavailableException(failure);
        }
    }

    private Optional<TeachingMembership> validate(String courseCohortId, String userId,
            MembershipResponse response) {
        if (response == null || !response.active() || response.role() == null
                || !courseCohortId.equals(response.courseCohortId()) || !userId.equals(response.userId())) {
            return Optional.empty();
        }
        TeachingRole role = roleOf(response.role());
        return role == null ? Optional.empty()
                : Optional.of(new TeachingMembership(courseCohortId, userId, role));
    }

    private TeachingRole roleOf(String value) {
        try {
            return TeachingRole.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    private Optional<TeachingMembership> deny(String courseCohortId, RuntimeException failure) {
        log.warn("Teaching membership of cohort {} could not be confirmed ({}); access denied",
                courseCohortId, failure.getClass().getSimpleName());
        return Optional.empty();
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * Wire response of the course teaching-membership operation (issue #76).
     *
     * @param courseCohortId the cohort the source confirmed
     * @param userId the user the source confirmed
     * @param active whether the teaching assignment is active
     * @param role the teaching role
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record MembershipResponse(@JsonProperty("course_cohort_id") String courseCohortId,
                                      @JsonProperty("user_id") String userId,
                                      boolean active,
                                      String role) {
    }
}
