package ar.edu.utn.frc.tup.p4.common.integration;

import ar.edu.utn.frc.tup.p4.configs.ServiceClientProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the client_credentials token provider against a WireMock Gateway (04-T1).
 */
@Tag("unit")
public class ClientCredentialsTokenProviderTest {

    private static final String TOKEN_PATH = "/api/users/public/auth/token";
    private static final String LLM_AUDIENCE = "llm-service";
    private static final String LLM_SCOPE = "llm.golden-set.manage";
    private static final String CLIENT_ID = "backoffice-service";
    private static final String CLIENT_SECRET = "test-secret";

    private WireMockServer gateway;
    private MutableClock clock;
    private ServiceClientProperties properties;
    private ClientCredentialsTokenProvider provider;

    @BeforeEach
    void setUp() {
        gateway = new WireMockServer(options().dynamicPort());
        gateway.start();
        clock = new MutableClock(Instant.parse("2026-10-02T12:00:00Z"));
        properties = new ServiceClientProperties();
        properties.setClientId(CLIENT_ID);
        properties.setClientSecret(CLIENT_SECRET);
        provider = newProvider();
    }

    @AfterEach
    void tearDown() {
        gateway.stop();
    }

    private ClientCredentialsTokenProvider newProvider() {
        return newProvider(new ObjectMapper());
    }

    private ClientCredentialsTokenProvider newProvider(ObjectMapper mapper) {
        RestClient gatewayClient = RestClient.builder().baseUrl(gateway.baseUrl()).build();
        return new ClientCredentialsTokenProvider(gatewayClient, properties, mapper, clock);
    }

    private void stubToken(String body) {
        gateway.stubFor(post(urlEqualTo(TOKEN_PATH)).willReturn(okJson(body)));
    }

    @Test
    @DisplayName("tokenFor sends the client_credentials request in snake_case with the mandatory audience")
    void tokenFor_firstCall_postsClientCredentialsWithAudience() {
        // GIVEN
        stubToken("{\"access_token\":\"tok-1\",\"expires_in\":600}");

        // WHEN
        String token = provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);

        // THEN
        assertEquals("tok-1", token);
        gateway.verify(postRequestedFor(urlEqualTo(TOKEN_PATH))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalToJson("""
                        {"client_id":"backoffice-service","client_secret":"test-secret",
                         "grant_type":"client_credentials","scope":"llm.golden-set.manage",
                         "audience":"llm-service"}
                        """)));
    }

    @Test
    @DisplayName("tokenFor reuses the cached token before it expires")
    void tokenFor_secondCallBeforeExpiry_reusesCachedToken() {
        // GIVEN
        stubToken("{\"access_token\":\"tok-1\",\"expires_in\":600}");
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);
        clock.advance(Duration.ofSeconds(500));

        // WHEN
        String token = provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);

        // THEN
        assertEquals("tok-1", token);
        gateway.verify(1, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    @DisplayName("tokenFor adds the signed actor claim and caches tokens per actor")
    void tokenFor_actorClaim_usesActorSpecificCacheEntries() {
        // GIVEN
        String firstActor = "3f2c1a9e-7b4d-4e8a-9c21-5d6f0a1b2c3d";
        String secondActor = "8b6e4d2c-1a3f-4c5e-9d7b-0f2a4c6e8a1b";
        stubToken("{\"access_token\":\"tok-actor\",\"expires_in\":600}");

        // WHEN
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE, firstActor);
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE, firstActor);
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE, secondActor);

        // THEN
        gateway.verify(2, postRequestedFor(urlEqualTo(TOKEN_PATH)));
        gateway.verify(1, postRequestedFor(urlEqualTo(TOKEN_PATH))
                .withRequestBody(matchingJsonPath("$.on_behalf_of", equalTo(firstActor))));
        gateway.verify(1, postRequestedFor(urlEqualTo(TOKEN_PATH))
                .withRequestBody(matchingJsonPath("$.on_behalf_of", equalTo(secondActor))));
    }

    @Test
    @DisplayName("tokenForOrganization sends organization_id and caches a token per organization")
    void tokenForOrganization_organization_usesOrganizationSpecificCacheEntries() {
        // GIVEN
        UUID first = UUID.fromString("10000000-0000-4000-8000-000000000001");
        UUID second = UUID.fromString("20000000-0000-4000-8000-000000000002");
        stubToken("{\"access_token\":\"tok-org\",\"expires_in\":600}");

        // WHEN
        provider.tokenForOrganization(LLM_AUDIENCE, LLM_SCOPE, first);
        provider.tokenForOrganization(LLM_AUDIENCE, LLM_SCOPE, first);
        provider.tokenForOrganization(LLM_AUDIENCE, LLM_SCOPE, second);

        // THEN
        gateway.verify(2, postRequestedFor(urlEqualTo(TOKEN_PATH)));
        gateway.verify(1, postRequestedFor(urlEqualTo(TOKEN_PATH))
                .withRequestBody(matchingJsonPath("$.organization_id", equalTo(first.toString()))));
        gateway.verify(1, postRequestedFor(urlEqualTo(TOKEN_PATH))
                .withRequestBody(matchingJsonPath("$.organization_id", equalTo(second.toString()))));
    }

    @Test
    @DisplayName("invalidateForOrganization makes the next call of that organization request a new token")
    void invalidateForOrganization_cachedToken_requestsNewTokenOnNextCall() {
        // GIVEN
        UUID organization = UUID.fromString("10000000-0000-4000-8000-000000000001");
        stubToken("{\"access_token\":\"tok-org\",\"expires_in\":600}");
        provider.tokenForOrganization(LLM_AUDIENCE, LLM_SCOPE, organization);

        // WHEN
        provider.invalidateForOrganization(LLM_AUDIENCE, LLM_SCOPE, organization);
        provider.tokenForOrganization(LLM_AUDIENCE, LLM_SCOPE, organization);

        // THEN
        gateway.verify(2, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    @DisplayName("tokenForOrganization without an organization is a programming error")
    void tokenForOrganization_nullOrganization_throwsWithoutCall() {
        // GIVEN / WHEN / THEN
        assertThrows(NullPointerException.class, () -> provider.tokenForOrganization(LLM_AUDIENCE, LLM_SCOPE, null));
        gateway.verify(0, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    @DisplayName("tokenFor requests a new token once inside the expiry skew")
    void tokenFor_insideExpirySkew_requestsNewToken() {
        // GIVEN
        stubToken("{\"access_token\":\"tok-1\",\"expires_in\":600}");
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);
        clock.advance(Duration.ofSeconds(571));

        // WHEN
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);

        // THEN
        gateway.verify(2, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    @DisplayName("tokenFor keeps one token per audience")
    void tokenFor_otherAudience_requestsSeparateToken() {
        // GIVEN
        stubToken("{\"access_token\":\"tok-1\",\"expires_in\":600}");
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);

        // WHEN
        provider.tokenFor("courses-service", "courses.membership.read");

        // THEN
        gateway.verify(2, postRequestedFor(urlEqualTo(TOKEN_PATH)));
        gateway.verify(1, postRequestedFor(urlEqualTo(TOKEN_PATH))
                .withRequestBody(matchingJsonPath("$.audience", equalTo("courses-service"))));
    }

    @Test
    @DisplayName("invalidate makes the next call request a new token")
    void invalidate_cachedToken_requestsNewTokenOnNextCall() {
        // GIVEN
        stubToken("{\"access_token\":\"tok-1\",\"expires_in\":600}");
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);

        // WHEN
        provider.invalidate(LLM_AUDIENCE, LLM_SCOPE);
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);

        // THEN
        gateway.verify(2, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    @DisplayName("tokenFor reads a camelCase token response")
    void tokenFor_camelCaseResponse_readsAccessToken() {
        // GIVEN
        stubToken("{\"accessToken\":\"tok-camel\",\"expiresIn\":600}");

        // WHEN
        String token = provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);

        // THEN
        assertEquals("tok-camel", token);
    }

    @Test
    @DisplayName("tokenFor assumes a short lifetime when the expiry is missing")
    void tokenFor_withoutExpiry_usesDefaultLifetime() {
        // GIVEN
        stubToken("{\"access_token\":\"tok-1\"}");
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);
        clock.advance(ClientCredentialsTokenProvider.DEFAULT_TTL);

        // WHEN
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);

        // THEN
        gateway.verify(2, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    @DisplayName("tokenFor maps a refusal of the token endpoint to 502")
    void tokenFor_endpointRefuses_throwsBadGateway() {
        // GIVEN
        gateway.stubFor(post(urlEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(400)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"type\":\"invalid-audience\",\"status\":400}")));

        // WHEN
        ServiceTokenException failure = assertThrows(ServiceTokenException.class,
                () -> provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE));

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, failure.getStatusCode());
    }

    @Test
    @DisplayName("tokenFor maps an answer without token to 502")
    void tokenFor_answerWithoutToken_throwsBadGateway() {
        // GIVEN
        stubToken("{\"expires_in\":600}");

        // WHEN
        ServiceTokenException failure = assertThrows(ServiceTokenException.class,
                () -> provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE));

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, failure.getStatusCode());
    }

    @Test
    @DisplayName("tokenFor maps a body that is not JSON to 502")
    void tokenFor_answerNotJson_throwsBadGateway() {
        // GIVEN
        gateway.stubFor(post(urlEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("not-json")));

        // WHEN
        ServiceTokenException failure = assertThrows(ServiceTokenException.class,
                () -> provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE));

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, failure.getStatusCode());
    }

    @Test
    @DisplayName("tokenFor maps an unreachable identity service to 503")
    void tokenFor_connectionReset_throwsServiceUnavailable() {
        // GIVEN
        gateway.stubFor(post(urlEqualTo(TOKEN_PATH))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        // WHEN
        ServiceTokenException failure = assertThrows(ServiceTokenException.class,
                () -> provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE));

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failure.getStatusCode());
    }

    @Test
    @DisplayName("tokenFor fails with 503 without calling the Gateway when the secret is missing")
    void tokenFor_secretNotProvisioned_throwsServiceUnavailableWithoutCall() {
        // GIVEN
        properties.setClientSecret("");

        // WHEN
        ServiceTokenException failure = assertThrows(ServiceTokenException.class,
                () -> provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE));

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failure.getStatusCode());
        gateway.verify(0, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    @DisplayName("isProvisioned is true only with both the client id and the secret")
    void isProvisioned_idAndSecret_dependsOnBoth() {
        // GIVEN
        boolean withBoth = provider.isProvisioned();
        properties.setClientId(" ");

        // WHEN
        boolean withoutId = provider.isProvisioned();

        // THEN
        assertTrue(withBoth);
        assertFalse(withoutId);
    }

    @Test
    @DisplayName("tokenFor renews exactly at the renewal instant")
    void tokenFor_exactlyAtRenewalInstant_requestsNewToken() {
        // GIVEN
        stubToken("{\"access_token\":\"tok-1\",\"expires_in\":600}");
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);
        clock.advance(Duration.ofSeconds(570));

        // WHEN
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);

        // THEN
        gateway.verify(2, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    @DisplayName("tokenFor treats a non-numeric expiry as the default lifetime")
    void tokenFor_expiresInNotNumeric_usesDefaultLifetime() {
        // GIVEN
        stubToken("{\"access_token\":\"tok-1\",\"expires_in\":\"soon\"}");
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);
        clock.advance(Duration.ofSeconds(20));

        // WHEN
        String token = provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);

        // THEN
        assertEquals("tok-1", token);
        gateway.verify(1, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    @DisplayName("tokenFor treats a zero expiry as the default lifetime")
    void tokenFor_expiresInZero_usesDefaultLifetime() {
        // GIVEN
        stubToken("{\"access_token\":\"tok-1\",\"expires_in\":0}");
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);
        clock.advance(Duration.ofSeconds(20));

        // WHEN
        String token = provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);

        // THEN
        assertEquals("tok-1", token);
        gateway.verify(1, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    @DisplayName("tokenFor treats a negative expiry as the default lifetime")
    void tokenFor_expiresInNegative_usesDefaultLifetime() {
        // GIVEN
        stubToken("{\"access_token\":\"tok-1\",\"expires_in\":-5}");
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);
        clock.advance(Duration.ofSeconds(20));

        // WHEN
        String token = provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);

        // THEN
        assertEquals("tok-1", token);
        gateway.verify(1, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    @DisplayName("tokenFor clamps the renewal instant to now when the skew exceeds the lifetime")
    void tokenFor_skewExceedsLifetime_renewsAfterTheLifetime() {
        // GIVEN
        properties.setExpirySkewSeconds(30);
        stubToken("{\"access_token\":\"tok-1\",\"expires_in\":10}");
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);
        clock.advance(Duration.ofSeconds(10));

        // WHEN
        provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);

        // THEN
        gateway.verify(2, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    @DisplayName("tokenFor maps a 200 without a body to 502")
    void tokenFor_responseWithoutBody_throwsBadGateway() {
        // GIVEN
        gateway.stubFor(post(urlEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(200)));

        // WHEN
        ServiceTokenException failure = assertThrows(ServiceTokenException.class,
                () -> provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE));

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, failure.getStatusCode());
    }

    @Test
    @DisplayName("tokenFor ignores a numeric access_token and maps it to 502")
    void tokenFor_numericAccessToken_throwsBadGateway() {
        // GIVEN
        stubToken("{\"access_token\":123,\"expires_in\":600}");

        // WHEN
        ServiceTokenException failure = assertThrows(ServiceTokenException.class,
                () -> provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE));

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, failure.getStatusCode());
    }

    @Test
    @DisplayName("tokenFor ignores a blank access_token and maps it to 502")
    void tokenFor_blankAccessToken_throwsBadGateway() {
        // GIVEN
        stubToken("{\"access_token\":\"   \",\"expires_in\":600}");

        // WHEN
        ServiceTokenException failure = assertThrows(ServiceTokenException.class,
                () -> provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE));

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, failure.getStatusCode());
    }

    @Test
    @DisplayName("tokenFor does not validate a null audience yet, although the T01 contract requires it")
    void tokenFor_nullAudienceAndScope_doesNotValidateAudience() {
        // GIVEN
        // Caveat: the provider currently forwards a null audience/scope to the
        // token endpoint instead of rejecting it; T01 requires a mandatory audience.
        stubToken("{\"access_token\":\"tok-null\",\"expires_in\":600}");

        // WHEN
        String token = provider.tokenFor(null, null);

        // THEN the request is still sent and the token is returned
        assertEquals("tok-null", token);
        gateway.verify(1, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    @DisplayName("tokenFor wraps a failed request serialization in an IllegalStateException")
    void tokenFor_serializationFails_throwsIllegalState() throws JsonProcessingException {
        // GIVEN
        ObjectMapper failingMapper = mock(ObjectMapper.class);
        when(failingMapper.writeValueAsString(any())).thenThrow(new JsonMappingException("boom"));
        ClientCredentialsTokenProvider failingProvider = newProvider(failingMapper);

        // WHEN
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> failingProvider.tokenFor(LLM_AUDIENCE, LLM_SCOPE));

        // THEN
        assertEquals("Cannot serialize the token request", failure.getMessage());
        assertTrue(failure.getCause() instanceof JsonProcessingException);
    }

    @Test
    @DisplayName("invalidate of a key that is not cached does not break the next call")
    void invalidate_uncachedKey_isNoOp() {
        // GIVEN
        stubToken("{\"access_token\":\"tok-1\",\"expires_in\":600}");

        // WHEN
        provider.invalidate(LLM_AUDIENCE, LLM_SCOPE);
        String token = provider.tokenFor(LLM_AUDIENCE, LLM_SCOPE);

        // THEN
        assertEquals("tok-1", token);
        gateway.verify(1, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    @Test
    @DisplayName("isProvisioned is false when the client id is null")
    void isProvisioned_nullClientId_isFalse() {
        // GIVEN
        properties.setClientId(null);

        // WHEN
        boolean provisioned = provider.isProvisioned();

        // THEN
        assertFalse(provisioned);
    }

    @Test
    @DisplayName("isProvisioned is false when the secret is null")
    void isProvisioned_nullSecret_isFalse() {
        // GIVEN
        properties.setClientSecret(null);

        // WHEN
        boolean provisioned = provider.isProvisioned();

        // THEN
        assertFalse(provisioned);
    }

    /** Clock the tests move forward to expire cached tokens. */
    private static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
