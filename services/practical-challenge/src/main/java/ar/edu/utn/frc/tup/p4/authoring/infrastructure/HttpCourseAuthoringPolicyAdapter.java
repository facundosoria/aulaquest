package ar.edu.utn.frc.tup.p4.authoring.infrastructure;

import ar.edu.utn.frc.tup.p4.authoring.application.port.out.CourseAuthoringPolicyPort;
import ar.edu.utn.frc.tup.p4.authoring.domain.exception.AuthoringException;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.CohortOrganizationResolver;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Reads the persisted cohort from Cursos and authorizes only a matching UUID
 * with literal {@code ai_enabled} and {@code authoring_enabled} true. Every
 * other answer or boundary failure fails closed with the existing 503 problem;
 * positive answers are never cached.
 */
@Component
public class HttpCourseAuthoringPolicyAdapter implements CourseAuthoringPolicyPort {

    /** Destination service id of the course API. */
    private static final String AUDIENCE = "course-service";

    /** Registered M2M scope granted to this service client. */
    private static final String SCOPE = "course.cohorts.read";

    /** Relative Gateway path of the persisted cohort. */
    private static final String COHORT_PATH = "/api/course/course-cohorts/{courseCohortId}";

    /** Safe detail of the fail-closed answer. */
    private static final String UNAVAILABLE_DETAIL = "The course authoring policy cannot be confirmed";

    /** Wire member that must carry the requested UUID. */
    private static final String ID = "id";

    /** Wire member that says whether AI is enabled for the cohort. */
    private static final String AI_ENABLED = "ai_enabled";

    /** Wire member that says whether authoring is enabled for the cohort. */
    private static final String AUTHORING_ENABLED = "authoring_enabled";

    /** Canonical 8-4-4-4-12 UUID; shortened groups are not the published contract. */
    private static final Pattern CANONICAL_UUID = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    /** Strict tree reader: duplicate members and trailing tokens fail. */
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,
                    DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    /** Observed Gateway client with bounded timeouts and request-id propagation. */
    private final RestClient http;

    /** Cached client-credentials token provider, keyed by audience and scope. */
    private final ServiceTokenClient tokens;

    /** Cohort organization sent as {@code organization_id} for service calls. */
    private final CohortOrganizationResolver organizations;

    /**
     * Creates the authenticated Gateway adapter without an organization source.
     * @param gatewayRestClient client pointed exclusively at the Gateway
     * @param tokenClient service token provider
     */
    public HttpCourseAuthoringPolicyAdapter(RestClient gatewayRestClient, ServiceTokenClient tokenClient) {
        this(gatewayRestClient, tokenClient, CohortOrganizationResolver.NONE);
    }

    /**
     * Creates the authenticated Gateway adapter.
     * @param gatewayRestClient client pointed exclusively at the Gateway
     * @param tokenClient service token provider
     * @param cohortOrganizations organization of the cohort for the service-token read
     */
    @Autowired
    public HttpCourseAuthoringPolicyAdapter(@Qualifier("gatewayRestClient") RestClient gatewayRestClient,
            ServiceTokenClient tokenClient, CohortOrganizationResolver cohortOrganizations) {
        this.http = gatewayRestClient;
        this.tokens = tokenClient;
        this.organizations = cohortOrganizations;
    }

    /** {@inheritDoc} */
    @Override
    public void requireAuthoringEnabled(String courseCohortId) {
        UUID cohortId = uuidOf(courseCohortId);
        if (cohortId == null) {
            throw unavailable();
        }
        UUID organizationId = organizationOf(cohortId);
        String path = CohortOrganizationResolver.withOrganization(COHORT_PATH, organizationId);
        Answer answer = read(path, cohortId, organizationId);
        if (answer == Answer.UNAUTHORIZED) {
            if (!invalidateToken(organizationId)) {
                throw unavailable();
            }
            answer = read(path, cohortId, organizationId);
        }
        if (answer != Answer.AUTHORIZED) {
            throw unavailable();
        }
    }

    private boolean invalidateToken(UUID organizationId) {
        try {
            tokens.invalidate(AUDIENCE, SCOPE, organizationId);
            return true;
        } catch (RuntimeException failure) {
            return false;
        }
    }

    // A missing organization is a 404, not a service outage.
    @SuppressWarnings("PMD.AvoidRethrowingException")
    private UUID organizationOf(UUID cohortId) {
        try {
            return organizations.organizationOf(cohortId.toString());
        } catch (ResourceNotFoundException missingOrganization) {
            throw missingOrganization;
        } catch (RuntimeException failure) {
            throw new AuthoringException(HttpStatus.SERVICE_UNAVAILABLE,
                    PracticalErrorCode.PRACTICAL_AUTHORING_POLICY_UNAVAILABLE, UNAVAILABLE_DETAIL, failure);
        }
    }

    private Answer read(String path, UUID cohortId, UUID organizationId) {
        try {
            String token = tokens.token(AUDIENCE, SCOPE, organizationId);
            if (token == null || token.isBlank()) {
                return Answer.DENIED;
            }
            return http.get()
                    .uri(path, cohortId)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(token))
                    .exchange((request, response) -> classify(response, cohortId));
        } catch (RestClientException | IllegalStateException | IllegalArgumentException
                | JacksonException failure) {
            return Answer.DENIED;
        }
    }

    private static Answer classify(ClientHttpResponse response, UUID cohortId) throws IOException {
        int status = response.getStatusCode().value();
        if (status == HttpStatus.UNAUTHORIZED.value()) {
            return Answer.UNAUTHORIZED;
        }
        if (status != HttpStatus.OK.value()) {
            return Answer.DENIED;
        }
        MediaType contentType;
        try {
            contentType = response.getHeaders().getContentType();
        } catch (IllegalArgumentException malformed) {
            return Answer.DENIED;
        }
        if (contentType == null || !MediaType.APPLICATION_JSON.equalsTypeAndSubtype(contentType)
                || response.getBody() == null) {
            return Answer.DENIED;
        }
        JsonNode root = JSON.readTree(response.getBody());
        if (root == null || !root.isObject()) {
            return Answer.DENIED;
        }
        JsonNode id = root.get(ID);
        JsonNode aiEnabled = root.get(AI_ENABLED);
        JsonNode authoringEnabled = root.get(AUTHORING_ENABLED);
        if (id == null || !id.isTextual() || !cohortId.equals(uuidOf(id.asText()))) {
            return Answer.DENIED;
        }
        if (aiEnabled == null || !aiEnabled.isBoolean()
                || authoringEnabled == null || !authoringEnabled.isBoolean()) {
            return Answer.DENIED;
        }
        return aiEnabled.booleanValue() && authoringEnabled.booleanValue()
                ? Answer.AUTHORIZED : Answer.DENIED;
    }

    private static UUID uuidOf(String value) {
        if (value == null || !CANONICAL_UUID.matcher(value).matches()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static AuthoringException unavailable() {
        return new AuthoringException(HttpStatus.SERVICE_UNAVAILABLE,
                PracticalErrorCode.PRACTICAL_AUTHORING_POLICY_UNAVAILABLE, UNAVAILABLE_DETAIL);
    }

    /** Result of one GET, distinguishing only the states the adapter reacts to. */
    private enum Answer {
        /** Both flags are literal true and the cohort UUID matches. */
        AUTHORIZED,
        /** The answer is not a valid authorization. */
        DENIED,
        /** The token was rejected; one refresh is still allowed. */
        UNAUTHORIZED
    }
}
