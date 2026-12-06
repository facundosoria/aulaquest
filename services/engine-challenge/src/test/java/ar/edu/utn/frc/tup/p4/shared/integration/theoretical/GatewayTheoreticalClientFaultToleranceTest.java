package ar.edu.utn.frc.tup.p4.shared.integration.theoretical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptCreationRequest;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Pruebas unitarias de tolerancia a fallos, cortes de red y codigos de error HTTP para {@link GatewayTheoreticalChallengeClient}.
 * Verifica que las anomalías remotas de Tema 04 sean capturadas ordenadamente sin comprometer el estado del Motor.
 */
@ExtendWith(MockitoExtension.class)
class GatewayTheoreticalClientFaultToleranceTest {

    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID ORGANIZATION = UUID.randomUUID();

    private static RequestMatcher requestTo(String expectedUrl) {
        return request -> assertThat(request.getURI().toString())
                .isEqualTo(expectedUrl + "?organization_id=" + ORGANIZATION);
    }

    @Mock
    private GatewayServiceTokenProvider tokens;

    private GatewayTheoreticalChallengeClient client;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();
        TheoreticalChallengeGatewayProperties properties = new TheoreticalChallengeGatewayProperties(
                "/attempts",
                "/attempts/{id}/provisioning-status",
                "/attempts/{id}/finalized",
                "/attempts/{id}/correction",
                "/challenges/{id}/content-exists",
                "/contents/{contentId}/copy",
                "/contents/copies/{challengeId}",
                "theoretical",
                "correction.request",
                "content.copy",
                "/contents/{id}/descriptor",
                "/deactivation/{id}"
        );
        client = new GatewayTheoreticalChallengeClient(builder.build(), tokens, properties);
        org.mockito.Mockito.lenient().when(tokens.tokenFor("theoretical", "correction.request", ORGANIZATION))
                .thenReturn("valid-jwt-token");
    }

    @Test
    @DisplayName("Debe manejar timeout de conexion o lectura como TheoreticalAttemptProvisioningException SERVICE_UNAVAILABLE al verificar contenido")
    void shouldHandleTimeoutDuringContentCheckAsUnavailable() {
        server.expect(requestTo("http://gateway.test/challenges/" + CHALLENGE_ID + "/content-exists"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer valid-jwt-token"))
                .andRespond(request -> {
                    throw new ResourceAccessException("Connection timed out", new SocketTimeoutException("Read timed out"));
                });

        assertThatThrownBy(() -> client.contentExists(CHALLENGE_ID, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .satisfies(ex -> {
                    TheoreticalAttemptProvisioningException failure = (TheoreticalAttemptProvisioningException) ex;
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.getCode()).isEqualTo("THEORETICAL_ATTEMPT_UNAVAILABLE");
                    assertThat(failure.getMessage()).contains("Tema 04 content confirmation is unavailable");
                });

        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {500, 502, 503, 504})
    @DisplayName("Debe transformar errores 5xx de Gateway al verificar estado de aprovisionamiento en SERVICE_UNAVAILABLE")
    void shouldMapGatewayServerErrorsDuringVerificationToServiceUnavailable(int statusCode) {
        TheoreticalAttemptCreationRequest request = new TheoreticalAttemptCreationRequest(
                ATTEMPT_ID,
                CHALLENGE_ID,
                STUDENT_ID.toString(),
                null
        );

        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT_ID + "/provisioning-status"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer valid-jwt-token"))
                .andRespond(withStatus(HttpStatus.valueOf(statusCode)));

        assertThatThrownBy(() -> client.verify(request, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .satisfies(ex -> {
                    TheoreticalAttemptProvisioningException failure = (TheoreticalAttemptProvisioningException) ex;
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.getCode()).isEqualTo("THEORETICAL_ATTEMPT_UNAVAILABLE");
                    assertThat(failure.getMessage()).contains("Tema 04 attempt opening could not be confirmed");
                });

        server.verify();
    }

    @Test
    @DisplayName("Debe diferir ordenadamente cuando la llamada a provisionar sufre timeout de I/O en la red")
    void shouldTolerateNetworkTimeoutDuringProvisioningGracefully() {
        TheoreticalAttemptCreationRequest request = new TheoreticalAttemptCreationRequest(
                ATTEMPT_ID,
                CHALLENGE_ID,
                STUDENT_ID.toString(),
                null
        );

        server.expect(requestTo("http://gateway.test/attempts"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer valid-jwt-token"))
                .andRespond(requestBody -> {
                    throw new ResourceAccessException("I/O error during POST", new IOException("Connection reset by peer"));
                });

        // provision() atrapa ResourceAccessException registrando log de debug para confirmar luego via verify()
        client.provision(request, ORGANIZATION);

        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {500, 502, 503, 504})
    @DisplayName("Debe propagar errores 5xx durante findSubmission sin romper el contrato")
    void shouldPropagateServerErrorsDuringFindSubmission(int statusCode) {
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT_ID + "/finalized"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer valid-jwt-token"))
                .andRespond(withStatus(HttpStatus.valueOf(statusCode)));

        assertThatThrownBy(() -> client.findSubmission(ATTEMPT_ID, ORGANIZATION))
                .isInstanceOf(org.springframework.web.client.HttpServerErrorException.class);

        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {500, 502, 503, 504})
    @DisplayName("Debe propagar errores 5xx durante findCorrection sin romper el contrato")
    void shouldPropagateServerErrorsDuringFindCorrection(int statusCode) {
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT_ID + "/correction"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer valid-jwt-token"))
                .andRespond(withStatus(HttpStatus.valueOf(statusCode)));

        assertThatThrownBy(() -> client.findCorrection(ATTEMPT_ID, ORGANIZATION))
                .isInstanceOf(org.springframework.web.client.HttpServerErrorException.class);

        server.verify();
    }

    @Test
    @DisplayName("Debe devolver vacío cuando el intento todavía no fue finalizado por Tema 04")
    void shouldReturnEmptySubmissionWhenAttemptIsNotFinalized() {
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT_ID + "/finalized"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer valid-jwt-token"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.findSubmission(ATTEMPT_ID, ORGANIZATION)).isEmpty();

        server.verify();
    }

    @Test
    @DisplayName("Debe rechazar la ejecucion si la ruta del Gateway no esta configurada")
    void shouldFailWhenGatewayRouteIsNotConfigured() {
        TheoreticalChallengeGatewayProperties unconfiguredProperties = new TheoreticalChallengeGatewayProperties(
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "theoretical",
                "correction.request",
                "",
                "",
                "/deactivation/{id}"
        );
        GatewayTheoreticalChallengeClient unconfiguredClient = new GatewayTheoreticalChallengeClient(
                RestClient.builder().build(),
                tokens,
                unconfiguredProperties
        );

        assertThatThrownBy(() -> unconfiguredClient.contentExists(CHALLENGE_ID, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .satisfies(ex -> {
                    TheoreticalAttemptProvisioningException failure = (TheoreticalAttemptProvisioningException) ex;
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.getMessage()).contains("Tema 04 Gateway route is not configured");
                });
    }
}
