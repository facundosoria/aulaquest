package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CalibrationStatusException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * The active calibration is read through the gateway with the LLM audience and
 * scope. A 404 means "no calibration"; any other failure is unverifiable.
 */
class GatewayActiveCalibrationClientTest {

    private static final String GATEWAY = "http://gateway";

    private static final String TOKEN_PATH = GATEWAY + "/api/users/public/auth/token";

    private static final UUID COHORT_ID = UUID.fromString("7c9e6679-7425-40de-944b-e07fc1f90ae7");

    private static final String ACTIVE_PATH = GATEWAY + "/api/llm/courses/"
            + COHORT_ID + "/active-calibration?organization_id=" + TestOrganization.ID;

    private MockRestServiceServer server;

    private GatewayActiveCalibrationClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient http = builder.build();
        client = new GatewayActiveCalibrationClient(
                http, ServiceTokenProviderFixtures.http(http, TOKEN_PATH),
                "llm-service", "llm.calibration.read");
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    private void expectTokenRequest() {
        server.expect(once(), requestTo(TOKEN_PATH))
                .andExpect(jsonPath("$.client_id").value("course-service"))
                .andExpect(jsonPath("$.grant_type").value("client_credentials"))
                .andExpect(jsonPath("$.scope").value("llm.calibration.read"))
                .andExpect(jsonPath("$.audience").value("llm-service"))
                .andExpect(jsonPath("$.organization_id").value(TestOrganization.ID.toString()))
                .andRespond(withSuccess(
                        "{\"access_token\":\"" + ServiceTokenProviderFixtures.ACCESS_TOKEN
                                + "\",\"token_type\":\"Bearer\",\"expires_in\":300}",
                        MediaType.APPLICATION_JSON));
    }

    @Test
    void returnsTheActiveCalibrationReportedByLlm() {
        expectTokenRequest();
        server.expect(once(), requestTo(ACTIVE_PATH))
                .andExpect(header("Authorization", "Bearer " + ServiceTokenProviderFixtures.ACCESS_TOKEN))
                .andRespond(withSuccess("""
                        {"course_id":"%s","calibration_run_id":"%s",
                         "activated_at":"2026-10-20T18:01:48Z"}
                        """.formatted(COHORT_ID, UUID.randomUUID()), MediaType.APPLICATION_JSON));

        ActiveCalibration calibration = client.findActive(COHORT_ID, TestOrganization.ID).orElseThrow();

        assertEquals(COHORT_ID, calibration.courseId());
        assertEquals(Instant.parse("2026-10-20T18:01:48Z"), calibration.activatedAt());
    }

    @Test
    void rejectsMissingOrganizationBeforeCallingTheEvaluator() {
        org.springframework.web.server.ResponseStatusException exception = assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> client.findActive(COHORT_ID, null));
        assertEquals(org.springframework.http.HttpStatus.NOT_FOUND, exception.getStatusCode());
    }

    @Test
    void a404MeansNoActiveCalibration() {
        expectTokenRequest();
        server.expect(once(), requestTo(ACTIVE_PATH)).andRespond(withStatus(org.springframework.http.HttpStatus.NOT_FOUND));

        assertTrue(client.findActive(COHORT_ID, TestOrganization.ID).isEmpty());
    }

    @Test
    void aGatewayRouteNotFoundIsUnverifiable() {
        expectTokenRequest();
        server.expect(once(), requestTo(ACTIVE_PATH))
                .andRespond(withStatus(org.springframework.http.HttpStatus.NOT_FOUND)
                        .contentType(org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON)
                        .body("{\"title\":\"route-not-found\",\"status\":404}"));

        CalibrationStatusException exception = assertThrows(
                CalibrationStatusException.class, () -> client.findActive(COHORT_ID, TestOrganization.ID));
        assertEquals(CalibrationStatusException.CALIBRATION_UNVERIFIABLE, exception.getCode());
    }

    @Test
    void aServerErrorIsUnverifiable() {
        expectTokenRequest();
        server.expect(once(), requestTo(ACTIVE_PATH)).andRespond(withServerError());

        CalibrationStatusException exception = assertThrows(
                CalibrationStatusException.class, () -> client.findActive(COHORT_ID, TestOrganization.ID));
        assertEquals(CalibrationStatusException.CALIBRATION_UNVERIFIABLE, exception.getCode());
    }

    @Test
    void anUnreachableLlmIsUnverifiable() {
        expectTokenRequest();
        server.expect(once(), requestTo(ACTIVE_PATH))
                .andRespond(withException(new IOException("connection refused")));

        CalibrationStatusException exception = assertThrows(
                CalibrationStatusException.class, () -> client.findActive(COHORT_ID, TestOrganization.ID));
        assertEquals(CalibrationStatusException.CALIBRATION_UNVERIFIABLE, exception.getCode());
    }

    @Test
    void anIncompleteBodyIsUnverifiable() {
        expectTokenRequest();
        server.expect(once(), requestTo(ACTIVE_PATH))
                .andRespond(withSuccess("{\"course_id\":\"" + COHORT_ID + "\"}", MediaType.APPLICATION_JSON));

        assertThrows(CalibrationStatusException.class,
                () -> client.findActive(COHORT_ID, TestOrganization.ID));
    }

    @Test
    void aRejectedTokenIsUnverifiable() {
        server.expect(once(), requestTo(TOKEN_PATH))
                .andRespond(withStatus(org.springframework.http.HttpStatus.UNAUTHORIZED));

        CalibrationStatusException exception = assertThrows(
                CalibrationStatusException.class, () -> client.findActive(COHORT_ID, TestOrganization.ID));
        assertEquals(CalibrationStatusException.CALIBRATION_UNVERIFIABLE, exception.getCode());
    }

    @Test
    void aMalformedCourseIdIsUnverifiable() {
        expectTokenRequest();
        server.expect(once(), requestTo(ACTIVE_PATH))
                .andRespond(withSuccess("""
                        {"course_id":"no-es-uuid","calibration_run_id":"%s",
                         "activated_at":"2026-10-20T18:01:48Z"}
                        """.formatted(UUID.randomUUID()), MediaType.APPLICATION_JSON));

        CalibrationStatusException exception = assertThrows(
                CalibrationStatusException.class, () -> client.findActive(COHORT_ID, TestOrganization.ID));
        assertEquals(CalibrationStatusException.CALIBRATION_UNVERIFIABLE, exception.getCode());
    }

    @Test
    void aForbiddenCalibrationReadIsUnverifiable() {
        expectTokenRequest();
        server.expect(once(), requestTo(ACTIVE_PATH))
                .andRespond(withStatus(org.springframework.http.HttpStatus.FORBIDDEN));

        CalibrationStatusException exception = assertThrows(
                CalibrationStatusException.class, () -> client.findActive(COHORT_ID, TestOrganization.ID));
        assertEquals(CalibrationStatusException.CALIBRATION_UNVERIFIABLE, exception.getCode());
    }

    @Test
    void aFailedTokenRequestIsUnverifiable() {
        server.expect(once(), requestTo(TOKEN_PATH)).andRespond(withServerError());

        assertThrows(CalibrationStatusException.class,
                () -> client.findActive(COHORT_ID, TestOrganization.ID));
    }
}
