package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.configs.StudentCorrectionReleaseProperties;
import ar.edu.utn.frc.tup.p4.services.StudentCorrectionReleasePort.CorrectionRelease;
import ar.edu.utn.frc.tup.p4.services.StudentCorrectionReleasePort.Decision;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** HU74: la decision del Motor libera la correccion solo cuando la dice visible; cualquier falla la deja oculta. */
class EngineCorrectionReleaseClientTest {

    private static final String TOKEN = "token-de-servicio";
    private static final String SCOPE = "engine-challenge.attempt.student-review.read";
    private static final UUID CHALLENGE = UUID.fromString("8f14e45f-ceea-467a-9a36-dedd4b3b7e11");
    private static final UUID ATTEMPT = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final String URL = "https://gateway.test/api/engine-challenge/challenges/" + CHALLENGE
            + "/intentos/" + ATTEMPT + "/student-review-verdict";
    private static final StudentCorrectionReleaseProperties PROPERTIES = new StudentCorrectionReleaseProperties(
            "/api/engine-challenge/challenges/{challengeId}/intentos/{attemptId}/student-review-verdict",
            "engine-challenge-service", SCOPE);

    private MockRestServiceServer server;
    private ServiceTokenProvider tokens;
    private EngineCorrectionReleaseClient client;

    @BeforeEach
    void aClientAgainstTheGateway() {
        final RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        tokens = mock(ServiceTokenProvider.class);
        when(tokens.token("engine-challenge-service", List.of(SCOPE), null, TestOrganizations.PRIMARY))
                .thenReturn(TOKEN);
        client = new EngineCorrectionReleaseClient(builder.baseUrl("https://gateway.test").build(), tokens,
                PROPERTIES);
    }

    @ParameterizedTest(name = "{0} visible={1}")
    @CsvSource({"ON_PASS,true", "ON_PASS,false", "AFTER_NODE_CLOSE,true", "AFTER_NODE_CLOSE,false", "NEVER,false"})
    @DisplayName("HU74: lee la liberacion y la visibilidad con el token del scope y la organizacion del intento")
    void readsTheDecisionWithTheServiceToken(final CorrectionRelease release, final boolean visible) {
        server.expect(requestTo(URL)).andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(withSuccess(body(ATTEMPT, CHALLENGE, "\"" + release + "\"", String.valueOf(visible)),
                        MediaType.APPLICATION_JSON));

        assertThat(client.decision(TestOrganizations.PRIMARY, CHALLENGE, ATTEMPT))
                .isEqualTo(new Decision(release, visible));
        server.verify();
    }

    @Test
    @DisplayName("HU74: NEVER nunca muestra la correccion, aunque el Motor la diga visible")
    void neverIsNeverVisible() {
        server.expect(requestTo(URL)).andRespond(withSuccess(body(ATTEMPT, CHALLENGE, "\"NEVER\"", "true"),
                MediaType.APPLICATION_JSON));

        assertThat(client.decision(TestOrganizations.PRIMARY, CHALLENGE, ATTEMPT))
                .isEqualTo(new Decision(CorrectionRelease.NEVER, false));
    }

    @ParameterizedTest(name = "HTTP {0}")
    @ValueSource(ints = {403, 404})
    @DisplayName("HU74: un 403 o 404 del Motor deja la correccion oculta y la liberacion desconocida")
    void forbiddenOrNotFoundIsWithheld(final int status) {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.valueOf(status)));

        assertThat(client.decision(TestOrganizations.PRIMARY, CHALLENGE, ATTEMPT)).isEqualTo(Decision.WITHHELD);
    }

    @Test
    @DisplayName("HU74: un 5xx o un tiempo limite deja la correccion oculta")
    void serverErrorOrTimeoutIsWithheld() {
        server.expect(requestTo(URL)).andRespond(withServerError());
        assertThat(client.decision(TestOrganizations.PRIMARY, CHALLENGE, ATTEMPT)).isEqualTo(Decision.WITHHELD);

        server.reset();
        server.expect(requestTo(URL)).andRespond(withException(new SocketTimeoutException("lento")));
        assertThat(client.decision(TestOrganizations.PRIMARY, CHALLENGE, ATTEMPT)).isEqualTo(Decision.WITHHELD);
    }

    @Test
    @DisplayName("HU74: sin token de servicio la correccion queda oculta")
    void withoutATokenIsWithheld() {
        when(tokens.token("engine-challenge-service", List.of(SCOPE), null, TestOrganizations.PRIMARY))
                .thenThrow(new ServiceTokenUnavailableException());

        assertThat(client.decision(TestOrganizations.PRIMARY, CHALLENGE, ATTEMPT)).isEqualTo(Decision.WITHHELD);
        server.verify();
    }

    @Test
    @DisplayName("HU74: otro intento, otro desafio, liberacion desconocida o ausente, sin visibilidad o JSON roto: oculta")
    void anUnusableBodyIsWithheld() {
        for (final String unusable : List.of(body(UUID.randomUUID(), CHALLENGE, "\"ON_PASS\"", "true"),
                body(ATTEMPT, UUID.randomUUID(), "\"ON_PASS\"", "true"),
                body(ATTEMPT, CHALLENGE, "\"ALWAYS\"", "true"),
                body(ATTEMPT, CHALLENGE, "null", "true"),
                body(ATTEMPT, CHALLENGE, "\"ON_PASS\"", "null"),
                "{\"attempt_id\":\"" + ATTEMPT + "\",\"challenge_id\":\"" + CHALLENGE + "\",\"verdict\":\"PASSED\"}",
                "{no-json")) {
            server.reset();
            server.expect(requestTo(URL)).andRespond(withSuccess(unusable, MediaType.APPLICATION_JSON));
            assertThat(client.decision(TestOrganizations.PRIMARY, CHALLENGE, ATTEMPT)).as(unusable)
                    .isEqualTo(Decision.WITHHELD);
        }
    }

    private static String body(final UUID attempt, final UUID challenge, final String release, final String visible) {
        return "{\"attempt_id\":\"" + attempt + "\",\"challenge_id\":\"" + challenge + "\",\"correction_release\":"
                + release + ",\"correction_visible\":" + visible + "}";
    }
}
