package ar.edu.utn.frc.tup.p4.motor;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Real token acquisition and authoring GET share the Gateway wire contract. */
class HttpMotorAuthoringContextClientTest {

    private static final String GATEWAY = "http://gateway.test";
    private static final String CHALLENGE_ID = "challenge-1";
    private static final String SCOPE = "challenges.catalog.read";
    private static final UUID ORGANIZATION_ID = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final String CONTEXT_URL = GATEWAY + "/api/engine-challenge/challenges/" + CHALLENGE_ID
            + "/practical-authoring-context?organization_id=" + ORGANIZATION_ID;
    private static final String CONTEXT = "{\"author_id\":\"teacher-1\",\"course_cohort_id\":\"cohort-1\",\"type\":\"PRACTICAL\","
            + "\"title\":\"Add two numbers\",\"difficulty\":\"BASIC\"}";

    private MockRestServiceServer server;
    private HttpMotorAuthoringContextClient client;
    private RestClient gateway;
    private String providedToken = "motor-service-token";

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        server = MockRestServiceServer.bindTo(builder).build();
        gateway = builder.build();
        client = new HttpMotorAuthoringContextClient(gateway,
                new ServiceTokenClient((audience, scopes, actor, organizationId) -> providedToken), SCOPE);
    }

    @AfterEach
    void verifyRequests() {
        server.verify();
    }

    @Test
    void authenticatesTheContextReadWithABearerTokenInsteadOfIdentityHeaders() {
        expectToken("motor-service-token");
        expectContext("motor-service-token");

        var context = client.fetch(CHALLENGE_ID, ORGANIZATION_ID).orElseThrow();

        assertEquals("teacher-1", context.getAuthorId());
        assertEquals("cohort-1", context.getCourseCohortId());
        assertEquals("PRACTICAL", context.getType());
        assertEquals("Add two numbers", context.getTitle());
        assertEquals(Difficulty.BASIC, context.getDifficulty());
    }

    @Test
    void sendsTheOrganizationOfTheCallerAsAQueryParameter() {
        expectToken("motor-service-token");
        expectContext("motor-service-token");

        assertTrue(client.fetch(CHALLENGE_ID, ORGANIZATION_ID).isPresent());
    }

    @Test
    void readsTheIdeTutorialMarkThroughTheRealClientAndLeavesItAbsentOtherwise() {
        expectToken("motor-service-token");
        expectContext("motor-service-token");
        assertNull(client.fetch(CHALLENGE_ID, ORGANIZATION_ID).orElseThrow().getIdeTutorial());

        server.reset();
        expectToken("motor-service-token");
        server.expect(requestTo(CONTEXT_URL)).andRespond(withSuccess(
                CONTEXT.replace("\"type\"", "\"ide_tutorial\":true,\"type\""), MediaType.APPLICATION_JSON));
        assertEquals(Boolean.TRUE, client.fetch(CHALLENGE_ID, ORGANIZATION_ID).orElseThrow().getIdeTutorial());
    }

    @Test
    void failsClosedWithoutCallingMotorWhenThereIsNoOrganization() {
        assertTrue(client.fetch(CHALLENGE_ID, null).isEmpty());
    }

    @Test
    void reusesTheCachedMotorTokenAcrossReads() {
        expectToken("cached-token");
        expectContext("cached-token");
        expectContext("cached-token");

        assertTrue(client.fetch(CHALLENGE_ID, ORGANIZATION_ID).isPresent());
        assertTrue(client.fetch(CHALLENGE_ID, ORGANIZATION_ID).isPresent());
    }

    @Test
    void refreshesTheTokenAndRetriesTheGetOnceAfterUnauthorized() {
        expectToken("expired-token");
        server.expect(requestTo(CONTEXT_URL))
                .andExpect(header("Authorization", "Bearer expired-token"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        expectContext("expired-token");

        assertTrue(client.fetch(CHALLENGE_ID, ORGANIZATION_ID).isPresent());
    }

    @Test
    void aSecondUnauthorizedResponseStopsRetrying() {
        expectToken("expired-token");
        server.expect(requestTo(CONTEXT_URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(requestTo(CONTEXT_URL))
                .andExpect(header("Authorization", "Bearer expired-token"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertTrue(client.fetch(CHALLENGE_ID, ORGANIZATION_ID).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(ints = {403, 404, 500, 503})
    void unavailableOrForbiddenContextsFailClosedWithoutRetry(int status) {
        expectToken("motor-token");
        server.expect(requestTo(CONTEXT_URL)).andRespond(withStatus(HttpStatus.valueOf(status)));

        assertTrue(client.fetch(CHALLENGE_ID, ORGANIZATION_ID).isEmpty());
    }

    @Test
    void aRejectedTokenRequestDoesNotCallMotorOrRetryThePost() {
        client = new HttpMotorAuthoringContextClient(gateway,
                new ServiceTokenClient((audience, scopes, actor, organizationId) -> {
                    throw new IllegalStateException("shared token provider rejected the request");
                }), SCOPE);

        assertTrue(client.fetch(CHALLENGE_ID, ORGANIZATION_ID).isEmpty());
    }

    @Test
    void missingServiceCredentialsFailClosedWithoutAnyHttpCall() {
        client = new HttpMotorAuthoringContextClient(gateway,
                new ServiceTokenClient((audience, scopes, actor, organizationId) -> {
                    throw new IllegalStateException("shared token provider unavailable");
                }), SCOPE);

        assertTrue(client.fetch(CHALLENGE_ID, ORGANIZATION_ID).isEmpty());
    }

    @Test
    void anEmptyContextDoesNotAllowAnImport() {
        expectToken("motor-token");
        server.expect(requestTo(CONTEXT_URL)).andRespond(withSuccess());

        assertTrue(client.fetch(CHALLENGE_ID, ORGANIZATION_ID).isEmpty());
    }

    @Test
    void malformedContextJsonDoesNotAllowAnImport() {
        expectToken("motor-token");
        server.expect(requestTo(CONTEXT_URL)).andRespond(withSuccess("{invalid", MediaType.APPLICATION_JSON));

        assertTrue(client.fetch(CHALLENGE_ID, ORGANIZATION_ID).isEmpty());
    }

    private void expectToken(String token) {
        providedToken = token;
    }

    private void expectContext(String token) {
        server.expect(requestTo(CONTEXT_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("organization_id", ORGANIZATION_ID.toString()))
                .andExpect(header("Authorization", "Bearer " + token))
                .andExpect(headerDoesNotExist(IdentityHeaders.PRINCIPAL_TYPE))
                .andExpect(headerDoesNotExist(IdentityHeaders.SERVICE_ID))
                .andExpect(headerDoesNotExist(IdentityHeaders.SERVICE_SCOPES))
                .andExpect(headerDoesNotExist(IdentityHeaders.USER_ID))
                .andExpect(headerDoesNotExist("Cookie"))
                .andRespond(withSuccess(CONTEXT, MediaType.APPLICATION_JSON));
    }
}
