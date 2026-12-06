package ar.edu.utn.frc.tup.p4.community.integration.challenges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ChallengeClientTest {

    private static final String GATEWAY_URL = "http://gateway.test";
    private static final String AUDIENCE = "engine-challenge-service";
    private static final String SCOPE = "challenges.catalog.read";
    private static final String SERVICE_TOKEN = "valid-challenge-service-token";

    private static final UUID CHALLENGE_ID = UUID.fromString("b3e34b1a-85d8-4a92-93cb-33d31fc3a9b2");
    private static final String CHALLENGE_URL = GATEWAY_URL + "/api/engine-challenge/challenges/" + CHALLENGE_ID
            + "?organization_id=" + TestOrganizations.ORGANIZATION_ID;

    private MockRestServiceServer mockServer;
    private ServiceTokenProvider serviceTokenProvider;
    private ChallengeClient client;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        final var authentication = UsernamePasswordAuthenticationToken.authenticated(
                GatewayPrincipal.person(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of()), null, List.of());
        final var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        final RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY_URL);
        mockServer = MockRestServiceServer.bindTo(builder).build();
        serviceTokenProvider = mock(ServiceTokenProvider.class);
        client = new ChallengeClient(builder.build(), serviceTokenProvider);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void stubToken(final String scope, final String token) {
        when(serviceTokenProvider.token(AUDIENCE, List.of(scope), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn(token);
    }

    @Test
    @DisplayName("Cuenta los intentos abiertos usando el filtro de desafío")
    void openAttemptCount_whenEngineReturnsCount_returnsIt() {
        final UUID cohortId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        stubToken("attempts.open.read", SERVICE_TOKEN);
        mockServer.expect(requestTo(GATEWAY_URL + "/api/engine-challenge/courses/" + cohortId
                        + "/attempts/open-count?challenge_id=" + CHALLENGE_ID
                        + "&organization_id=" + TestOrganizations.ORGANIZATION_ID))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + SERVICE_TOKEN))
                .andRespond(withSuccess("{\"open_count\":7}", MediaType.APPLICATION_JSON));

        assertThat(client.openAttemptCount(TestOrganizations.ORGANIZATION_ID, cohortId, CHALLENGE_ID)).isEqualTo(7);
        mockServer.verify();
    }

    @Test
    @DisplayName("Acepta cero como conteo válido de intentos abiertos")
    void openAttemptCount_whenCountIsZero_returnsZero() {
        final UUID cohortId = UUID.randomUUID();
        stubToken("attempts.open.read", SERVICE_TOKEN);
        mockServer.expect(requestTo(GATEWAY_URL + "/api/engine-challenge/courses/" + cohortId
                        + "/attempts/open-count?challenge_id=" + CHALLENGE_ID
                        + "&organization_id=" + TestOrganizations.ORGANIZATION_ID))
                .andRespond(withSuccess("{\"open_count\":0}", MediaType.APPLICATION_JSON));

        assertThat(client.openAttemptCount(TestOrganizations.ORGANIZATION_ID, cohortId, CHALLENGE_ID)).isZero();
        mockServer.verify();
    }

    @Test
    @DisplayName("No cachea el conteo de intentos abiertos porque debe reflejar el valor actual")
    void openAttemptCount_whenCalledTwice_queriesTheEngineTwice() {
        final UUID cohortId = UUID.randomUUID();
        stubToken("attempts.open.read", SERVICE_TOKEN);
        String uri = GATEWAY_URL + "/api/engine-challenge/courses/" + cohortId
                + "/attempts/open-count?challenge_id=" + CHALLENGE_ID
                        + "&organization_id=" + TestOrganizations.ORGANIZATION_ID;
        mockServer.expect(requestTo(uri)).andRespond(withSuccess("{\"open_count\":2}", MediaType.APPLICATION_JSON));
        mockServer.expect(requestTo(uri)).andRespond(withSuccess("{\"open_count\":1}", MediaType.APPLICATION_JSON));

        assertThat(client.openAttemptCount(TestOrganizations.ORGANIZATION_ID, cohortId, CHALLENGE_ID)).isEqualTo(2);
        assertThat(client.openAttemptCount(TestOrganizations.ORGANIZATION_ID, cohortId, CHALLENGE_ID)).isEqualTo(1);
        mockServer.verify();
    }

    @Test
    @DisplayName("Rechaza un conteo de intentos abierto negativo como respuesta inválida")
    void openAttemptCount_whenCountIsNegative_throwsBadGateway() {
        final UUID cohortId = UUID.randomUUID();
        stubToken("attempts.open.read", SERVICE_TOKEN);
        mockServer.expect(requestTo(GATEWAY_URL + "/api/engine-challenge/courses/" + cohortId
                        + "/attempts/open-count?challenge_id=" + CHALLENGE_ID
                        + "&organization_id=" + TestOrganizations.ORGANIZATION_ID))
                .andRespond(withSuccess("{\"open_count\":-1}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.openAttemptCount(TestOrganizations.ORGANIZATION_ID, cohortId, CHALLENGE_ID))
                .isInstanceOf(CommunityException.class)
                .satisfies(error -> assertThat(((CommunityException) error).getType())
                        .isEqualTo(ErrorTypes.BAD_GATEWAY));
        mockServer.verify();
    }

    @Test
    @DisplayName("Rechaza una respuesta sin open_count como inválida")
    void openAttemptCount_whenBodyHasNoCount_throwsBadGateway() {
        final UUID cohortId = UUID.randomUUID();
        stubToken("attempts.open.read", SERVICE_TOKEN);
        mockServer.expect(requestTo(GATEWAY_URL + "/api/engine-challenge/courses/" + cohortId
                        + "/attempts/open-count?challenge_id=" + CHALLENGE_ID
                        + "&organization_id=" + TestOrganizations.ORGANIZATION_ID))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.openAttemptCount(TestOrganizations.ORGANIZATION_ID, cohortId, CHALLENGE_ID))
                .isInstanceOf(CommunityException.class)
                .satisfies(error -> assertThat(((CommunityException) error).getType())
                        .isEqualTo(ErrorTypes.BAD_GATEWAY));
        mockServer.verify();
    }

    @Test
    @DisplayName("Mapea la caída del motor al consultar intentos abiertos a serviceUnavailable")
    void openAttemptCount_whenEngineFails_throwsServiceUnavailable() {
        final UUID cohortId = UUID.randomUUID();
        stubToken("attempts.open.read", SERVICE_TOKEN);
        mockServer.expect(requestTo(GATEWAY_URL + "/api/engine-challenge/courses/" + cohortId
                        + "/attempts/open-count?challenge_id=" + CHALLENGE_ID
                        + "&organization_id=" + TestOrganizations.ORGANIZATION_ID))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.openAttemptCount(TestOrganizations.ORGANIZATION_ID, cohortId, CHALLENGE_ID))
                .isInstanceOf(CommunityException.class)
                .satisfies(error -> assertThat(((CommunityException) error).getType())
                        .isEqualTo(ErrorTypes.SERVICE_UNAVAILABLE));
        mockServer.verify();
    }

    @Test
    @DisplayName("Mapea un token vacío del motor a serviceUnavailable")
    void openAttemptCount_whenTokenIsBlank_throwsServiceUnavailable() {
        stubToken("attempts.open.read", " ");

        assertThatThrownBy(() -> client.openAttemptCount(TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), CHALLENGE_ID))
                .isInstanceOf(CommunityException.class)
                .satisfies(error -> assertThat(((CommunityException) error).getType())
                        .isEqualTo(ErrorTypes.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("Devuelve ChallengeSummary publicado con status 200")
    void findChallengeById_whenPublished_returnsSummary() {
        stubToken(SCOPE, SERVICE_TOKEN);

        final String responseBody = """
                {
                  "id": "b3e34b1a-85d8-4a92-93cb-33d31fc3a9b2",
                  "status": "PUBLISHED",
                  "current_version": 1,
                  "type": "PRACTICAL"
                }
                """;

        mockServer.expect(once(), requestTo(CHALLENGE_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + SERVICE_TOKEN))
                .andRespond(withSuccess(responseBody, MediaType.APPLICATION_JSON));

        final Optional<ChallengeSummary> result = client.findChallengeById(CHALLENGE_ID);

        assertThat(result).isPresent();
        final ChallengeSummary summary = result.get();
        assertThat(summary.id()).isEqualTo(CHALLENGE_ID);
        assertThat(summary.status()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(summary.currentVersion()).isEqualTo(1);
        assertThat(summary.type()).isEqualTo("PRACTICAL");
        mockServer.verify();
    }

    @Test
    @DisplayName("Devuelve ChallengeSummary cuando el estado es DRAFT")
    void findChallengeById_whenDraft_returnsSummaryWithDraftStatus() {
        stubToken(SCOPE, SERVICE_TOKEN);

        final String responseBody = """
                {
                  "id": "b3e34b1a-85d8-4a92-93cb-33d31fc3a9b2",
                  "status": "DRAFT",
                  "current_version": 1,
                  "type": "PRACTICAL"
                }
                """;

        mockServer.expect(once(), requestTo(CHALLENGE_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(responseBody, MediaType.APPLICATION_JSON));

        final Optional<ChallengeSummary> result = client.findChallengeById(CHALLENGE_ID);

        assertThat(result).isPresent();
        assertThat(result.get().status()).isEqualTo(ChallengeStatus.DRAFT);
        mockServer.verify();
    }

    @Test
    @DisplayName("Devuelve ChallengeSummary cuando el estado es ARCHIVED")
    void findChallengeById_whenArchived_returnsSummaryWithArchivedStatus() {
        stubToken(SCOPE, SERVICE_TOKEN);

        final String responseBody = """
                {
                  "id": "b3e34b1a-85d8-4a92-93cb-33d31fc3a9b2",
                  "status": "ARCHIVED",
                  "current_version": 3,
                  "type": "PRACTICAL"
                }
                """;

        mockServer.expect(once(), requestTo(CHALLENGE_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(responseBody, MediaType.APPLICATION_JSON));

        final Optional<ChallengeSummary> result = client.findChallengeById(CHALLENGE_ID);

        assertThat(result).isPresent();
        assertThat(result.get().status()).isEqualTo(ChallengeStatus.ARCHIVED);
        mockServer.verify();
    }

    @Test
    @DisplayName("Devuelve Optional vacío cuando el catálogo responde 404 Not Found")
    void findChallengeById_whenNotFound_returnsEmpty() {
        stubToken(SCOPE, SERVICE_TOKEN);

        mockServer.expect(once(), requestTo(CHALLENGE_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withResourceNotFound());

        final Optional<ChallengeSummary> result = client.findChallengeById(CHALLENGE_ID);

        assertThat(result).isEmpty();
        mockServer.verify();
    }

    @Test
    @DisplayName("Lanza CommunityException 503 cuando el catálogo responde 5xx")
    void findChallengeById_whenServerError_throwsServiceUnavailable() {
        stubToken(SCOPE, SERVICE_TOKEN);

        mockServer.expect(once(), requestTo(CHALLENGE_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.findChallengeById(CHALLENGE_ID))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    final CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(ce.getType()).isEqualTo(ErrorTypes.SERVICE_UNAVAILABLE);
                    assertThat(ce.getRetryAfterSeconds()).isEqualTo(30);
                });

        mockServer.verify();
    }

    @Test
    @DisplayName("Lanza CommunityException 503 cuando falla la obtención del service token")
    void findChallengeById_whenTokenFails_throwsServiceUnavailable() {
        when(serviceTokenProvider.token(AUDIENCE, List.of(SCOPE), null, TestOrganizations.ORGANIZATION_ID))
                .thenThrow(new IllegalStateException("No access token"));

        assertThatThrownBy(() -> client.findChallengeById(CHALLENGE_ID))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    final CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(ce.getType()).isEqualTo(ErrorTypes.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    @DisplayName("Lanza CommunityException 503 cuando el token es nulo o vacío")
    void findChallengeById_whenTokenNullOrBlank_throwsServiceUnavailable() {
        stubToken(SCOPE, "   ");

        assertThatThrownBy(() -> client.findChallengeById(CHALLENGE_ID))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    final CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(ce.getType()).isEqualTo(ErrorTypes.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    @DisplayName("Utiliza la caché Caffeine para llamadas sucesivas con el mismo id")
    void findChallengeById_whenCalledTwice_hitsCacheAndDoesNotRepeatHttp() {
        stubToken(SCOPE, SERVICE_TOKEN);

        final String responseBody = """
                {
                  "id": "b3e34b1a-85d8-4a92-93cb-33d31fc3a9b2",
                  "status": "PUBLISHED",
                  "current_version": 1,
                  "type": "PRACTICAL"
                }
                """;

        // Solo se espera una única petición HTTP gracias a la caché Caffeine de 10 min
        mockServer.expect(once(), requestTo(CHALLENGE_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(responseBody, MediaType.APPLICATION_JSON));

        final Optional<ChallengeSummary> first = client.findChallengeById(CHALLENGE_ID);
        final Optional<ChallengeSummary> second = client.findChallengeById(CHALLENGE_ID);

        assertThat(first).isPresent();
        assertThat(second).isPresent();
        assertThat(first.get()).isEqualTo(second.get());
        mockServer.verify();
    }

    @Test
    @DisplayName("No almacena en caché un 404 Not Found")
    void findChallengeById_whenNotFound_doesNotCache() {
        stubToken(SCOPE, SERVICE_TOKEN);

        mockServer.expect(once(), requestTo(CHALLENGE_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withResourceNotFound());

        final Optional<ChallengeSummary> first = client.findChallengeById(CHALLENGE_ID);
        assertThat(first).isEmpty();
        mockServer.verify();

        // Segunda llamada vuelve a hacer HTTP request
        mockServer.reset();
        final String successBody = """
                {
                  "id": "b3e34b1a-85d8-4a92-93cb-33d31fc3a9b2",
                  "status": "PUBLISHED",
                  "current_version": 1,
                  "type": "PRACTICAL"
                }
                """;
        mockServer.expect(once(), requestTo(CHALLENGE_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(successBody, MediaType.APPLICATION_JSON));

        final Optional<ChallengeSummary> second = client.findChallengeById(CHALLENGE_ID);
        assertThat(second).isPresent();
        mockServer.verify();
    }

    @Test
    @DisplayName("Devuelve Optional vacío si la respuesta 200 tiene un body nulo o vacío")
    void findChallengeById_when200WithNullBody_returnsEmpty() {
        stubToken(SCOPE, SERVICE_TOKEN);

        mockServer.expect(once(), requestTo(CHALLENGE_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("null", MediaType.APPLICATION_JSON));

        final Optional<ChallengeSummary> result = client.findChallengeById(CHALLENGE_ID);

        assertThat(result).isEmpty();
        mockServer.verify();
    }
}
