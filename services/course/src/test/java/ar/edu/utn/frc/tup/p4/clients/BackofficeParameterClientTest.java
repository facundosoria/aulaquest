package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class BackofficeParameterClientTest {

    private static final String GATEWAY = "http://gateway";
    private static final UUID ORGANIZATION_ID = UUID.fromString("00000000-0000-4000-8000-0000000000b1");
    private static final String TARGET_AUDIENCE = "backoffice-service";
    private static final List<String> READ_SCOPES = List.of("backoffice.parameters.read");

    private MockRestServiceServer server;
    private ServiceTokenProvider tokens;
    private BackofficeParameterClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        server = MockRestServiceServer.bindTo(builder).build();
        tokens = mock(ServiceTokenProvider.class);
        when(tokens.token(TARGET_AUDIENCE, READ_SCOPES, null, ORGANIZATION_ID)).thenReturn("token-1");
        client = new BackofficeParameterClient(builder.build(), tokens);
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    @Test
    void readsEffectiveCourseDefaultsWithTheOrganizationBoundToken() {
        server.expect(once(), requestTo(GATEWAY + "/api/backoffice/parameters/course-defaults/effective?organization_id="
                        + ORGANIZATION_ID))
                .andExpect(header("Authorization", "Bearer token-1"))
                .andRespond(withSuccess("[{\"key\":\"t02.quiz.max_attempts\","
                        + "\"parameter_type\":\"COURSE\",\"value\":5,\"version\":1}]",
                        MediaType.APPLICATION_JSON));

        List<BackofficeParameterResponse> parameters = client.fetchCourseDefaults(ORGANIZATION_ID);

        assertEquals(1, parameters.size());
        assertEquals("t02.quiz.max_attempts", parameters.getFirst().getKey());
        verify(tokens).token(TARGET_AUDIENCE, READ_SCOPES, null, ORGANIZATION_ID);
    }

    @Test
    void readsOneEffectiveCourseDefaultWithMatchingQueryAssertion() {
        server.expect(once(), requestTo(GATEWAY + "/api/backoffice/parameters/PAR-12/effective?organization_id="
                        + ORGANIZATION_ID))
                .andExpect(header("Authorization", "Bearer token-1"))
                .andRespond(withSuccess("{\"key\":\"PAR-12\",\"value\":10,\"version\":1,"
                        + "\"parameter_type\":\"COURSE\"}", MediaType.APPLICATION_JSON));

        BackofficeParameterResponse response = client.fetchCourseDefault("PAR-12", ORGANIZATION_ID);

        assertEquals("PAR-12", response.getKey());
        verify(tokens).token(TARGET_AUDIENCE, READ_SCOPES, null, ORGANIZATION_ID);
    }

    @Test
    void readsOneEffectiveSystemParameterWithMatchingQueryAssertion() {
        server.expect(once(), requestTo(GATEWAY + "/api/backoffice/parameters/PAR-18/effective?organization_id="
                        + ORGANIZATION_ID))
                .andExpect(header("Authorization", "Bearer token-1"))
                .andRespond(withSuccess("{\"key\":\"PAR-18\",\"value\":5,\"version\":1,"
                        + "\"parameter_type\":\"SYSTEM\",\"value_type\":\"INTEGER\"}", MediaType.APPLICATION_JSON));

        BackofficeParameterResponse response = client.fetchEffectiveParameter("PAR-18", ORGANIZATION_ID);

        assertEquals("PAR-18", response.getKey());
        assertEquals("SYSTEM", response.getParameterType());
        assertEquals(5, response.getValue());
        verify(tokens).token(TARGET_AUDIENCE, READ_SCOPES, null, ORGANIZATION_ID);
    }

    @Test
    void validationUsesTheSameOrganizationForClaimAndQuery() {
        server.expect(once(), requestTo(GATEWAY + "/api/backoffice/parameters/PAR-12/validate?organization_id="
                        + ORGANIZATION_ID))
                .andExpect(header("Authorization", "Bearer token-1"))
                .andExpect(jsonPath("$.value.initialLives").value(5))
                .andRespond(withSuccess("{\"valid\":true,\"errors\":[],\"global_version\":4}",
                        MediaType.APPLICATION_JSON));

        var result = client.validate("PAR-12", java.util.Map.of("initialLives", 5), ORGANIZATION_ID);

        assertEquals(true, result.isValid());
        assertEquals(4, result.getGlobalVersion());
        verify(tokens).token(TARGET_AUDIENCE, READ_SCOPES, null, ORGANIZATION_ID);
    }

    @Test
    void preservesBackofficeRejectionStatus() {
        server.expect(once(), requestTo(GATEWAY + "/api/backoffice/parameters/course-defaults/effective?organization_id="
                        + ORGANIZATION_ID))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        BackofficeParameterException exception = assertThrows(BackofficeParameterException.class,
                () -> client.fetchCourseDefaults(ORGANIZATION_ID));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatus());
    }

    @Test
    void rejectsMissingOrganizationBeforeMakingARequest() {
        assertThrows(NullPointerException.class, () -> client.fetchCourseDefaults(null));
        assertThrows(NullPointerException.class, () -> client.validate("PAR-12", java.util.Map.of(), null));
    }

    @Test
    void mapsSharedTokenProviderFailuresToServiceUnavailable() {
        when(tokens.token(TARGET_AUDIENCE, READ_SCOPES, null, ORGANIZATION_ID))
                .thenThrow(new ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException());

        BackofficeParameterException exception = assertThrows(BackofficeParameterException.class,
                () -> client.fetchCourseDefaults(ORGANIZATION_ID));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatus());
    }
}
