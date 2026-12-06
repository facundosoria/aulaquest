package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.GatewayCourseParametersClient;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Exercises the Courses parameter HTTP contract through a simulated Gateway. */
class GatewayCourseParametersHttpTest {

    private static final String GATEWAY = "http://gateway.test";
    private static final String GLOBAL_PATH = "/api/course/parameters";
    private static final String COHORT_PATH =
            "/api/course/course-cohorts/{courseCohortId}/configuration";
    private static final String COHORT_PATH_PREFIX = "/api/course/course-cohorts/";
    private static final UUID COHORT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ORGANIZATION_ID = TestOrganizations.TEST_ORGANIZATION;
    private static final String ORGANIZATION_QUERY = "?organization_id=" + ORGANIZATION_ID;
    private static final String TOKEN_PATH = "/api/users/public/auth/token";
    private static final String GLOBAL_CATALOG = """
            [
              {"key":"PAR-01","value":{"easy":100,"medium":250,"hard":500},"version":1},
              {"key":"PAR-02","value":{"low":10,"medium":20,"high":30},"version":1},
              {"key":"PAR-03","value":{"mandatory":100,"optional":50},"version":1},
              {"key":"PAR-04","value":15,"version":1},
              {"key":"PAR-05","value":20,"version":1},
              {"key":"PAR-13","value":3,"version":1}
            ]
            """;

    private MockRestServiceServer server;
    private GatewayCourseParametersClient client;
    private RestClient http;
    private GatewayServiceTokenProvider tokens;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        server = MockRestServiceServer.bindTo(builder).build();
        http = builder.build();
        tokens = new GatewayServiceTokenProvider(
                http, "engine-challenge-service", "fixture-secret", TOKEN_PATH, Duration.ofSeconds(5));
        client = new GatewayCourseParametersClient(
                http, tokens, GLOBAL_PATH, COHORT_PATH, "course-service", "course.parameters.read");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/parameters", "/configuration", "/parameters/{key}"})
    void incompleteCohortPathFailsBeforeRequestingCredentials(String path) {
        client = new GatewayCourseParametersClient(
                http, tokens, GLOBAL_PATH, path, "course-service", "course.parameters.read");

        assertThatThrownBy(() -> client.fetchForCourse(COHORT_ID, ORGANIZATION_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void unknownUriVariableReturnsDependencyUnavailableInsteadOfAnInternalError() {
        client = new GatewayCourseParametersClient(
                http, tokens, GLOBAL_PATH, COHORT_PATH + "/{unknown}", "course-service", "course.parameters.read");
        expectToken();

        assertThatThrownBy(() -> client.fetchForCourse(COHORT_ID, ORGANIZATION_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void cohortReadSendsTheOrganizationBecauseAServiceTokenCarriesNone() {
        expectToken();
        server.expect(requestTo(GATEWAY + COHORT_PATH_PREFIX + COHORT_ID + "/configuration"
                        + "?organization_id=" + ORGANIZATION_ID))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("organization_id", ORGANIZATION_ID.toString()))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer fixture-token"))
                .andRespond(withSuccess(configurationJson(COHORT_ID, 0, 3, "DEFAULT", 1), MediaType.APPLICATION_JSON));

        assertThat(client.fetchForCourse(COHORT_ID, ORGANIZATION_ID).maxRetries()).isEqualTo(3);
        server.verify();
    }

    @Test
    void cohortReadWithoutOrganizationFailsBeforeRequestingCredentials() {
        assertThatThrownBy(() -> client.fetchForCourse(COHORT_ID, null))
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void globalCatalogUsesCoursesServiceCredentials() {
        expectToken();
        server.expect(requestTo(GATEWAY + GLOBAL_PATH))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer fixture-token"))
                .andRespond(withSuccess(GLOBAL_CATALOG, MediaType.APPLICATION_JSON));

        CourseParameters parameters = client.fetch();

        assertThat(parameters.maxRetries()).isEqualTo(3);
        assertThat(parameters.coinsByRequirement()).containsEntry("optional", 50);
        assertThat(parameters.configurationRevision()).isNull();
        server.verify();
    }

    @Test
    void effectiveCatalogReadsOneConfigurationAndAcceptsRevisionZero() {
        expectToken();
        expectConfiguration(configurationJson(COHORT_ID, 0, 3, "DEFAULT", 1));

        CourseParameters parameters = client.fetchForCourse(COHORT_ID, ORGANIZATION_ID);

        assertThat(parameters.configurationRevision()).isZero();
        assertThat(parameters.xpByDifficulty()).containsEntry("hard", 500);
        assertThat(parameters.coinsByRequirement()).containsEntry("mandatory", 100);
        assertThat(parameters.versions()).hasSize(6);
        server.verify();
    }

    @Test
    void overrideAndRestoreAreVisibleWithoutEventsOrCohortCache() {
        expectToken();
        expectConfiguration(configurationJson(COHORT_ID, 1, 1, "OVERRIDDEN", 1));
        expectConfiguration(configurationJson(COHORT_ID, 2, 5, "DEFAULT", 2));

        CourseParameters overridden = client.fetchForCourse(COHORT_ID, ORGANIZATION_ID);
        CourseParameters restored = client.fetchForCourse(COHORT_ID, ORGANIZATION_ID);

        assertThat(overridden.maxRetries()).isEqualTo(1);
        assertThat(overridden.configurationRevision()).isEqualTo(1);
        assertThat(restored.maxRetries()).isEqualTo(5);
        assertThat(restored.configurationRevision()).isEqualTo(2);
        assertThat(restored.versions()).containsEntry("PAR-13", 2);
        server.verify();
    }

    @Test
    void cohortReadsKeepProviderOverridesSeparateFromUpdatedDefaults() {
        UUID overriddenCohort = UUID.randomUUID();
        expectToken();
        expectConfiguration(configurationJson(COHORT_ID, 0, 3, "DEFAULT", 1));
        expectConfiguration(overriddenCohort, configurationJson(overriddenCohort, 1, 1, "OVERRIDDEN", 1));
        expectConfiguration(configurationJson(COHORT_ID, 0, 5, "DEFAULT", 2));
        expectConfiguration(overriddenCohort, configurationJson(overriddenCohort, 1, 1, "OVERRIDDEN", 2));

        assertThat(client.fetchForCourse(COHORT_ID, ORGANIZATION_ID).maxRetries()).isEqualTo(3);
        assertThat(client.fetchForCourse(overriddenCohort, ORGANIZATION_ID).maxRetries()).isEqualTo(1);
        CourseParameters changedDefault = client.fetchForCourse(COHORT_ID, ORGANIZATION_ID);
        CourseParameters unchangedOverride = client.fetchForCourse(overriddenCohort, ORGANIZATION_ID);

        assertThat(changedDefault.maxRetries()).isEqualTo(5);
        assertThat(changedDefault.configurationRevision()).isZero();
        assertThat(unchangedOverride.maxRetries()).isEqualTo(1);
        assertThat(unchangedOverride.versions()).containsEntry("PAR-13", 2);
        server.verify();
    }

    @Test
    void effectiveIdentityMismatchFailsClosed() {
        expectToken();
        expectConfiguration(configurationJson(UUID.randomUUID(), 2, 3, "DEFAULT", 1));

        assertThatThrownBy(() -> client.fetchForCourse(COHORT_ID, ORGANIZATION_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void missingEffectiveBodyFailsClosed() {
        expectToken();
        server.expect(requestTo(GATEWAY + COHORT_PATH_PREFIX + COHORT_ID + "/configuration" + ORGANIZATION_QUERY))
                .andRespond(withSuccess());

        assertThatThrownBy(() -> client.fetchForCourse(COHORT_ID, ORGANIZATION_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 503})
    void cohortRejectionFailsClosedWithoutRetryOrGlobalFallback(int status) {
        expectToken();
        server.expect(requestTo(GATEWAY + COHORT_PATH_PREFIX + COHORT_ID + "/configuration" + ORGANIZATION_QUERY))
                .andRespond(withStatus(HttpStatus.valueOf(status)));

        assertThatThrownBy(() -> client.fetchForCourse(COHORT_ID, ORGANIZATION_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void httpRejectionFailsClosed() {
        expectToken();
        server.expect(requestTo(GATEWAY + GLOBAL_PATH))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(client::fetch)
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void incompleteGlobalCatalogFailsClosed() {
        expectToken();
        server.expect(requestTo(GATEWAY + GLOBAL_PATH))
                .andRespond(withSuccess(
                        "[{\"key\":\"PAR-13\",\"value\":3,\"version\":1}]",
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(client::fetch)
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void tokenFailureStopsBeforeTheParameterRequest() {
        server.expect(requestTo(GATEWAY + TOKEN_PATH))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(client::fetch)
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    private void expectConfiguration(String json) {
        expectConfiguration(COHORT_ID, json);
    }

    private void expectConfiguration(UUID cohortId, String json) {
        server.expect(requestTo(GATEWAY + COHORT_PATH_PREFIX + cohortId + "/configuration" + ORGANIZATION_QUERY))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer fixture-token"))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    private void expectToken() {
        server.expect(requestTo(GATEWAY + TOKEN_PATH))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {"client_id":"engine-challenge-service","client_secret":"fixture-secret",
                         "grant_type":"client_credentials","audience":"course-service",
                         "scope":"course.parameters.read"}
                        """))
                .andRespond(withSuccess(
                        "{\"access_token\":\"fixture-token\",\"expires_in\":120}",
                        MediaType.APPLICATION_JSON));
    }

    private static String configurationJson(UUID cohortId, long revision, int retries, String mode, int version) {
        StringBuilder parameters = new StringBuilder();
        for (String key : CourseParameters.EFFECTIVE_KEYS) {
            if (!parameters.isEmpty()) {
                parameters.append(',');
            }
            String value = CourseParameters.PAR_13.equals(key) ? String.valueOf(retries) : valueJson(key);
            parameters.append('"').append(key).append("\":{\"value\":").append(value)
                    .append(",\"global_version\":").append(version)
                    .append(",\"mode\":\"").append(mode).append("\"}");
        }
        return "{\"course_cohort_id\":\"" + cohortId + "\",\"revision\":" + revision
                + ",\"parameters\":{" + parameters + "}}";
    }

    private static String valueJson(String key) {
        return switch (key) {
            case CourseParameters.PAR_01 -> "{\"easy\":100,\"medium\":250,\"hard\":500}";
            case CourseParameters.PAR_02 -> "{\"low\":10,\"medium\":20,\"high\":30}";
            case CourseParameters.PAR_03 -> "{\"mandatory\":100,\"optional\":50}";
            case CourseParameters.PAR_04 -> "15";
            case CourseParameters.PAR_05 -> "20";
            case CourseParameters.PAR_13 -> "3";
            default -> throw new IllegalArgumentException("Unexpected parameter key " + key);
        };
    }
}
