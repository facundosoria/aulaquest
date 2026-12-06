package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketServiceScopes;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Shared plumbing of the US-7362 T06 market availability acceptance classes: identity headers for each kind of
 * caller, a request helper that never throws on a 4xx/5xx, and the assertions of the two rejections every course
 * endpoint must give: {@code 403 course-market-disabled} with {@code error = COURSE_MARKET_DISABLED} and
 * {@code 503 course-service-unavailable}, both as {@code application/problem+json}.
 */
final class MarketAvailabilityHttp {

    /**
     * Problem type a disabled market answers with.
     */
    static final String MARKET_DISABLED_TYPE_SUFFIX = "/course-market-disabled";

    /**
     * Problem type a Cursos outage answers with.
     */
    static final String COURSES_UNAVAILABLE_TYPE_SUFFIX = "/course-service-unavailable";

    /**
     * Parser of the response bodies.
     */
    private static final ObjectMapper JSON = new ObjectMapper();

    private MarketAvailabilityHttp() {
    }

    /**
     * Headers of a Gateway-authenticated user.
     *
     * @param userId value of {@code X-User-Id}
     * @param roles  value of {@code X-User-Roles}
     * @return the header customizer
     */
    static Consumer<HttpHeaders> user(String userId, String roles) {
        return headers -> {
            headers.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
            headers.set(IdentityHeaders.USER_ID, userId);
            headers.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
            headers.set(IdentityHeaders.USER_ROLES, roles);
        };
    }

    /**
     * Headers of a service principal with {@code MS} acting for a user.
     *
     * @param userId value of {@code X-User-Id}, possibly blank
     * @return the header customizer
     */
    static Consumer<HttpHeaders> msService(String userId) {
        return headers -> {
            headers.set(IdentityHeaders.PRINCIPAL_TYPE, "service");
            headers.set(IdentityHeaders.SERVICE_ID, "svc-us7362-t06");
            headers.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
            headers.set(IdentityHeaders.SERVICE_SCOPES, "MS," + MarketServiceScopes.CATALOG_READ);
            headers.set(IdentityHeaders.USER_ID, userId);
            headers.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
        };
    }

    /**
     * Sends a request and returns the raw response, whatever its status.
     *
     * @param client  client pointed at the running server
     * @param method  HTTP method
     * @param uri     request URI
     * @param headers identity headers
     * @param body    JSON body, or {@code null} for none
     * @return the raw response
     */
    static ResponseEntity<String> send(RestClient client, HttpMethod method, String uri,
                                       Consumer<HttpHeaders> headers, Object body) {
        RestClient.RequestBodySpec spec = client.method(method).uri(uri).headers(headers);
        if (body != null) {
            spec.contentType(MediaType.APPLICATION_JSON).body(body);
        }
        return spec.retrieve().onStatus(status -> true, (request, response) -> { }).toEntity(String.class);
    }

    /**
     * Asserts the {@code 403 COURSE_MARKET_DISABLED} problem.
     *
     * @param response the raw response
     */
    static void assertMarketDisabled(ResponseEntity<String> response) {
        assertThat(response.getStatusCode()).as("status, body %s", response.getBody()).isEqualTo(HttpStatus.FORBIDDEN);
        assertProblemJson(response);
        JsonNode problem = parse(response);
        assertThat(problem.path("type").asText()).endsWith(MARKET_DISABLED_TYPE_SUFFIX);
        assertThat(problem.path("error").asText()).isEqualTo(CourseMarketDisabledException.CODE);
        assertThat(problem.path("status").asInt()).isEqualTo(HttpStatus.FORBIDDEN.value());
    }

    /**
     * Asserts the {@code 503 course-service-unavailable} problem.
     *
     * @param response the raw response
     */
    static void assertCoursesUnavailable(ResponseEntity<String> response) {
        assertThat(response.getStatusCode()).as("status, body %s", response.getBody())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertProblemJson(response);
        assertThat(parse(response).path("type").asText()).endsWith(COURSES_UNAVAILABLE_TYPE_SUFFIX);
    }

    /**
     * Asserts a problem of the given status whose type ends with the given slug.
     *
     * @param response the raw response
     * @param status   expected status
     * @param slug     expected type slug
     */
    static void assertProblem(ResponseEntity<String> response, HttpStatus status, String slug) {
        assertThat(response.getStatusCode()).as("status, body %s", response.getBody()).isEqualTo(status);
        assertThat(parse(response).path("type").asText()).endsWith("/" + slug);
    }

    /**
     * Counts the outbox events written since an instant whose payload mentions a value, so a rejection can prove
     * it wrote nothing without depending on what other classes left in the shared database.
     *
     * @param outbox  outbox repository
     * @param since   instant the scenario started
     * @param mention value the payload must contain
     * @return the matching events
     */
    static long outboxEventsSince(OutboxEventRepository outbox, Instant since, String mention) {
        return outbox.findAll().stream()
                .filter(event -> !event.getCreatedAt().isBefore(since))
                .filter(event -> event.getPayload() != null && event.getPayload().contains(mention))
                .count();
    }

    /**
     * Parses a JSON body.
     *
     * @param response the raw response
     * @return the parsed body
     */
    static JsonNode parse(ResponseEntity<String> response) {
        try {
            return JSON.readTree(response.getBody());
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static void assertProblemJson(ResponseEntity<String> response) {
        MediaType contentType = response.getHeaders().getContentType();
        assertThat(contentType).as("Content-Type").isNotNull();
        assertThat(contentType.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .as("Content-Type %s", contentType).isTrue();
    }
}
