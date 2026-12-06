package ar.edu.utn.frc.tup.p4.parameters;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class BackofficeParameterClientTest {

    private static final String KEY = "t05.inline.max_written_answer";
    private static final String PATH = "/api/backoffice/parameters";
    private static final String AUDIENCE = "backoffice-service";
    private static final String SCOPE = "backoffice.parameters.read";
    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID OTHER_ORGANIZATION = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final String TOKEN = "token-1";
    private static final int MIN = 50;
    private static final int MAX = 5000;

    private final ServiceTokenClient tokens = mock(ServiceTokenClient.class);
    private final BackofficeParameterProperties properties = new BackofficeParameterProperties();
    private RestClient.Builder builder;

    @BeforeEach
    void setUp() {
        builder = RestClient.builder().baseUrl("https://gateway.test");
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenReturn(TOKEN);
        when(tokens.token(AUDIENCE, SCOPE, OTHER_ORGANIZATION)).thenReturn("token-2");
    }

    private BackofficeParameterClient client() {
        return new BackofficeParameterClient(builder.build(), tokens, properties);
    }

    private MockRestServiceServer server() {
        builder = RestClient.builder().baseUrl("https://gateway.test");
        return MockRestServiceServer.bindTo(builder).build();
    }

    private static String body(int value) {
        return body(value, 3);
    }

    private static String body(int value, int version) {
        return """
                {"key":"%s","value":%d,"version":%d,"value_type":"INTEGER","parameter_type":"SYSTEM",
                 "name":"Longest written answer","description":"limit","status":"CONFIRMED",
                 "owner_microservice":"T05_PRACTICES","updated_at":"2026-10-31T00:00:00Z"}
                """.formatted(KEY, value, version);
    }

    private static String url(UUID organization) {
        return "https://gateway.test" + PATH + "/" + KEY;
    }

    private static void assertUnavailable(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("503 SERVICE_UNAVAILABLE");
    }

    @Test
    void readsTheExactPathWithItsOwnBearerAndNoFabricatedIdentityHeaders() {
        MockRestServiceServer server = server();
        server.expect(requestTo(url(ORGANIZATION)))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + TOKEN))
                .andExpect(headerDoesNotExist("X-Organization-Id"))
                .andExpect(headerDoesNotExist("X-Service-Id"))
                .andExpect(headerDoesNotExist("X-Service-Scopes"))
                .andExpect(headerDoesNotExist("X-Principal-Type"))
                .andRespond(withSuccess(body(700), MediaType.APPLICATION_JSON));

        assertThat(client().getOrganizationInteger(ORGANIZATION, KEY, MIN, MAX)).isEqualTo(700);

        server.verify();
        verify(tokens).token(AUDIENCE, SCOPE, ORGANIZATION);
    }

    @Test
    void organizationsAreNotCachedAndEveryCallObservesTheCurrentValue() {
        MockRestServiceServer server = server();
        server.expect(requestTo(url(ORGANIZATION)))
                .andRespond(withSuccess(body(700), MediaType.APPLICATION_JSON));
        server.expect(requestTo(url(OTHER_ORGANIZATION)))
                .andRespond(withSuccess(body(900), MediaType.APPLICATION_JSON));
        server.expect(requestTo(url(ORGANIZATION)))
                .andRespond(withSuccess(body(701, 1), MediaType.APPLICATION_JSON));
        BackofficeParameterClient client = client();

        assertThat(client.getOrganizationInteger(ORGANIZATION, KEY, MIN, MAX)).isEqualTo(700);
        assertThat(client.getOrganizationInteger(OTHER_ORGANIZATION, KEY, MIN, MAX)).isEqualTo(900);
        assertThat(client.getOrganizationInteger(ORGANIZATION, KEY, MIN, MAX)).isEqualTo(701);

        server.verify();
    }

    @Test
    void acceptsTheInclusiveBoundaries() {
        MockRestServiceServer server = server();
        server.expect(requestTo(url(ORGANIZATION)))
                .andRespond(withSuccess(body(MIN), MediaType.APPLICATION_JSON));
        server.expect(requestTo(url(ORGANIZATION)))
                .andRespond(withSuccess(body(MAX), MediaType.APPLICATION_JSON));
        BackofficeParameterClient client = client();

        assertThat(client.getOrganizationInteger(ORGANIZATION, KEY, MIN, MAX)).isEqualTo(MIN);
        assertThat(client.getOrganizationInteger(ORGANIZATION, KEY, MIN, MAX)).isEqualTo(MAX);

        server.verify();
    }

    @Test
    void refusesANullOrganizationWithoutCallingTheGateway() {
        assertUnavailable(() -> client().getOrganizationInteger(null, KEY, MIN, MAX));
        verifyNoInteractions(tokens);
    }

    @Test
    void mapsEveryNonSuccessAnswerToUnavailable() {
        for (HttpStatus status : new HttpStatus[] {HttpStatus.NOT_FOUND, HttpStatus.FORBIDDEN,
                HttpStatus.TOO_MANY_REQUESTS, HttpStatus.INTERNAL_SERVER_ERROR,
                HttpStatus.SERVICE_UNAVAILABLE}) {
            MockRestServiceServer server = server();
            server.expect(requestTo(url(ORGANIZATION))).andRespond(withStatus(status));

            assertUnavailable(() -> client().getOrganizationInteger(ORGANIZATION, KEY, MIN, MAX));
            server.verify();
        }
        verify(tokens, never()).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
    }

    @Test
    void refreshesTheRejectedTokenOnceAndRetriesTheGet() {
        MockRestServiceServer server = server();
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenReturn("token-1", "token-2");
        server.expect(requestTo(url(ORGANIZATION)))
                .andExpect(header("Authorization", "Bearer token-1"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(requestTo(url(ORGANIZATION)))
                .andExpect(header("Authorization", "Bearer token-2"))
                .andRespond(withSuccess(body(700), MediaType.APPLICATION_JSON));

        assertThat(client().getOrganizationInteger(ORGANIZATION, KEY, MIN, MAX)).isEqualTo(700);

        server.verify();
        verify(tokens).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
        verify(tokens, times(2)).token(AUDIENCE, SCOPE, ORGANIZATION);
    }

    @Test
    void aSecondUnauthorizedAnswerFailsWithoutAnotherRefresh() {
        MockRestServiceServer server = server();
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenReturn("token-1", "token-2");
        server.expect(requestTo(url(ORGANIZATION))).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(requestTo(url(ORGANIZATION))).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertUnavailable(() -> client().getOrganizationInteger(ORGANIZATION, KEY, MIN, MAX));

        server.verify();
        verify(tokens, times(1)).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
        verify(tokens, times(2)).token(AUDIENCE, SCOPE, ORGANIZATION);
    }

    @Test
    void aFailingTokenExchangeIsAControlledUnavailable() {
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenThrow(new IllegalStateException("users down"));

        assertUnavailable(() -> client().getOrganizationInteger(ORGANIZATION, KEY, MIN, MAX));
    }

    @Test
    void aClosedTokenProviderOnTheFirstExchangeIsAControlledUnavailable() {
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenThrow(new ServiceTokenUnavailableException());

        assertUnavailable(() -> client().getOrganizationInteger(ORGANIZATION, KEY, MIN, MAX));
    }

    @Test
    void aClosedTokenProviderAfterRefreshIsAControlledUnavailable() {
        MockRestServiceServer server = server();
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION))
                .thenReturn(TOKEN)
                .thenThrow(new ServiceTokenUnavailableException());
        server.expect(requestTo(url(ORGANIZATION))).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertUnavailable(() -> client().getOrganizationInteger(ORGANIZATION, KEY, MIN, MAX));

        server.verify();
        verify(tokens).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
        verify(tokens, times(2)).token(AUDIENCE, SCOPE, ORGANIZATION);
    }

    @Test
    void mapsTimeoutAndMalformedBodiesToUnavailable() {
        MockRestServiceServer timeout = server();
        timeout.expect(requestTo(url(ORGANIZATION))).andRespond(withException(new IOException("offline")));
        assertUnavailable(() -> client().getOrganizationInteger(ORGANIZATION, KEY, MIN, MAX));
        timeout.verify();

        for (String body : new String[] {
                "",
                "{malformed",
                "{\"key\":\"other.key\",\"value\":700,\"value_type\":\"INTEGER\"}",
                "{\"key\":\"" + KEY + "\",\"value\":700,\"value_type\":\"STRING\"}",
                "{\"key\":\"" + KEY + "\",\"value\":\"700\",\"value_type\":\"INTEGER\"}",
                "{\"key\":\"" + KEY + "\",\"value\":700,\"version\":0,\"value_type\":\"INTEGER\"}",
                "{\"key\":\"" + KEY + "\",\"value\":700.5,\"value_type\":\"INTEGER\"}",
                "{\"key\":\"" + KEY + "\",\"value\":2147483648,\"value_type\":\"INTEGER\"}",
                "{\"key\":\"" + KEY + "\",\"value\":49,\"value_type\":\"INTEGER\"}",
                "{\"key\":\"" + KEY + "\",\"value\":5001,\"value_type\":\"INTEGER\"}",
                "{\"key\":\"" + KEY + "\",\"value\":null,\"value_type\":\"INTEGER\"}"}) {
            MockRestServiceServer malformed = server();
            malformed.expect(requestTo(url(ORGANIZATION)))
                    .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
            assertUnavailable(() -> client().getOrganizationInteger(ORGANIZATION, KEY, MIN, MAX));
            malformed.verify();
        }
    }
}
