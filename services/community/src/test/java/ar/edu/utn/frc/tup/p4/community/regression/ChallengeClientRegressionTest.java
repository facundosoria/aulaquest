package ar.edu.utn.frc.tup.p4.community.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeClient;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeSummary;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Pruebas de regresión, resiliencia y casos de borde para {@link ChallengeClient}.
 */
class ChallengeClientRegressionTest {

    private static final String GATEWAY_URL = "http://gateway.test";
    private static final String AUDIENCE = "engine-challenge-service";
    private static final String SCOPE = "challenges.catalog.read";
    private static final String SERVICE_TOKEN = "test-token";

    private static final UUID CHALLENGE_ID = UUID.fromString("c0ffee00-1111-2222-3333-444455556666");
    private static final String CHALLENGE_URL = GATEWAY_URL + "/api/engine-challenge/challenges/" + CHALLENGE_ID
            + "?organization_id=" + TestOrganizations.ORGANIZATION_ID;

    private MockRestServiceServer mockServer;
    private ServiceTokenProvider serviceTokenProvider;
    private RestClient.Builder restClientBuilder;

    @BeforeEach
    void setUp() {
        final var authentication = UsernamePasswordAuthenticationToken.authenticated(
                GatewayPrincipal.person(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of()), null, List.of());
        final var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        restClientBuilder = RestClient.builder().baseUrl(GATEWAY_URL);
        mockServer = MockRestServiceServer.bindTo(restClientBuilder).build();
        serviceTokenProvider = mock(ServiceTokenProvider.class);
        when(serviceTokenProvider.token(AUDIENCE, List.of(SCOPE), null, TestOrganizations.ORGANIZATION_ID)).thenReturn(SERVICE_TOKEN);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Regresión de compatibilidad: ignora campos desconocidos agregados por tpi-engine-challenge")
    void findChallengeById_withUnknownExtraFieldsInPayload_deserializesCorrectly() {
        final ChallengeClient client = new ChallengeClient(restClientBuilder.build(), serviceTokenProvider);

        final String payloadWithExtraFields = """
                {
                  "id": "c0ffee00-1111-2222-3333-444455556666",
                  "status": "PUBLISHED",
                  "current_version": 4,
                  "type": "PRACTICAL",
                  "difficulty": "HARD",
                  "author_id": "99999999-9999-9999-9999-999999999999",
                  "tags": ["java", "algorithms"],
                  "due_date": "2026-12-31T23:59:59.123Z"
                }
                """;

        mockServer.expect(once(), requestTo(CHALLENGE_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(payloadWithExtraFields, MediaType.APPLICATION_JSON));

        final Optional<ChallengeSummary> result = client.findChallengeById(CHALLENGE_ID);

        assertThat(result).isPresent();
        final ChallengeSummary summary = result.get();
        assertThat(summary.id()).isEqualTo(CHALLENGE_ID);
        assertThat(summary.status()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(summary.currentVersion()).isEqualTo(4);
        assertThat(summary.type()).isEqualTo("PRACTICAL");
        mockServer.verify();
    }

    @Test
    @DisplayName("Regresión de resiliencia: un fallo temporal 500 no envenena la caché ante una reintento exitoso")
    void findChallengeById_afterServerError_recoversAndCachesOnSubsequentSuccess() {
        final ChallengeClient client = new ChallengeClient(restClientBuilder.build(), serviceTokenProvider);

        // Primer request falla con 500
        mockServer.expect(once(), requestTo(CHALLENGE_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.findChallengeById(CHALLENGE_ID))
                .isInstanceOf(CommunityException.class);
        mockServer.verify();

        // Segundo request exitoso: debe intentar HTTP de nuevo y no fallar por caché sucia
        mockServer.reset();
        final String successPayload = """
                {
                  "id": "c0ffee00-1111-2222-3333-444455556666",
                  "status": "PUBLISHED",
                  "current_version": 1,
                  "type": "THEORETICAL"
                }
                """;
        mockServer.expect(once(), requestTo(CHALLENGE_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(successPayload, MediaType.APPLICATION_JSON));

        final Optional<ChallengeSummary> recovered = client.findChallengeById(CHALLENGE_ID);
        assertThat(recovered).isPresent();
        assertThat(recovered.get().status()).isEqualTo(ChallengeStatus.PUBLISHED);
        mockServer.verify();
    }

    @Test
    @DisplayName("Caso de borde: rechaza challengeId nulo con NullPointerException inmediato")
    void findChallengeById_withNullId_throwsNullPointerException() {
        final ChallengeClient client = new ChallengeClient(restClientBuilder.build(), serviceTokenProvider);

        assertThatThrownBy(() -> client.findChallengeById(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("challengeId");
    }

}
