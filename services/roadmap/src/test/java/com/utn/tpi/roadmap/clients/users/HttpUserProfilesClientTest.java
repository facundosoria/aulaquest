package com.utn.tpi.roadmap.clients.users;

import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.clients.support.BlockingRequestFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Cliente HTTP de perfiles de Users (HU-24, T-24.3). */
class HttpUserProfilesClientTest {

    private static final UUID ANA = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static final UUID BETO = UUID.fromString("22222222-2222-4222-8222-222222222222");

    /** Vida de la caché en estos tests. */
    private static final Duration TTL = Duration.ofMinutes(30);

    /** Vida del "Users no lo tiene" en estos tests. */
    private static final Duration MISSING_TTL = Duration.ofMinutes(5);

    /** Tope de tiempo por consulta para pedir perfiles en estos tests. */
    private static final Duration BUDGET = Duration.ofSeconds(5);

    /** Tiempo sin reintentar tras una falla en estos tests. */
    private static final Duration FAILURE_TTL = Duration.ofSeconds(30);

    private static final String PROFILE_SCOPE = "users-test-scope";

    private static final String LEGAJO_SCOPE = "users-test-legajo";

    /** Reloj de la caché, en nanosegundos. */
    private final AtomicLong now = new AtomicLong();

    private MockRestServiceServer server;

    private HttpUserProfilesClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = builderWithProductionNaming();
        server = MockRestServiceServer.bindTo(builder).build();
        Ticker ticker = now::get;
        client = new HttpUserProfilesClient(builder, properties(), target -> "technical-token", ticker);
    }

    @Test
    @DisplayName("mapea nombres, apellidos, legajo y avatar del wire snake_case, con el token técnico")
    void mapsTheProfile() {
        server.expect(requestTo(url(ANA)))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andRespond(withSuccess(profile("Camila", "Sosa", "\"404909\"", "\"https://cdn/ana.png\""),
                        MediaType.APPLICATION_JSON));

        Optional<UserProfile> found = client.profileOf(ANA);

        assertThat(found).contains(new UserProfile(ANA, "Camila", "Sosa", "404909", "https://cdn/ana.png"));
        server.verify();
    }

    @Test
    @DisplayName("sin legajo ni avatar en la respuesta, esos datos quedan nulos")
    void legajoAndAvatarAreOptional() {
        server.expect(requestTo(url(ANA)))
                .andRespond(withSuccess(profile("Camila", "Sosa", "null", "null"), MediaType.APPLICATION_JSON));

        UserProfile found = client.profileOf(ANA).orElseThrow();

        assertThat(found.fileNumber()).isNull();
        assertThat(found.avatarUrl()).isNull();
    }

    @Test
    @DisplayName("un usuario que Users no encuentra (404) responde vacío, no una caída")
    void unknownUserIsEmpty() {
        server.expect(requestTo(url(ANA))).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.profileOf(ANA)).isEmpty();
    }

    @Test
    @DisplayName("el 404 también queda en caché, por menos tiempo: no se repite la llamada en cada consulta")
    void anUnknownUserIsCachedForAShortTime() {
        server.expect(ExpectedCount.twice(), requestTo(url(ANA))).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.profileOf(ANA)).isEmpty();
        assertThat(client.profileOf(ANA)).isEmpty();
        now.addAndGet(MISSING_TTL.plusSeconds(1).toNanos());
        assertThat(client.profileOf(ANA)).isEmpty();

        server.verify();
    }

    @Test
    @DisplayName("cuando vence el 404 en caché, un alumno dado de alta en Users aparece con su perfil")
    void anUnknownUserIsFoundAfterTheShortCacheExpires() {
        server.expect(requestTo(url(ANA))).andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(url(ANA)))
                .andRespond(withSuccess(profile("Camila", "Sosa", "null", "null"), MediaType.APPLICATION_JSON));

        assertThat(client.profileOf(ANA)).isEmpty();
        now.addAndGet(MISSING_TTL.plusSeconds(1).toNanos());

        assertThat(client.profileOf(ANA)).isPresent();
        server.verify();
    }

    @Test
    @DisplayName("un perfil ya leído sale de la caché: no vuelve a llamar a Users")
    void aKnownProfileIsCached() {
        server.expect(ExpectedCount.once(), requestTo(url(ANA)))
                .andRespond(withSuccess(profile("Camila", "Sosa", "null", "null"), MediaType.APPLICATION_JSON));

        client.profileOf(ANA);
        client.profileOf(ANA);

        server.verify();
    }

    @Test
    @DisplayName("la caché vence: pasado el TTL vuelve a pedir el perfil y su avatar firmado")
    void theCacheExpires() {
        server.expect(ExpectedCount.twice(), requestTo(url(ANA)))
                .andRespond(withSuccess(profile("Camila", "Sosa", "null", "null"), MediaType.APPLICATION_JSON));

        client.profileOf(ANA);
        now.addAndGet(TTL.plusSeconds(1).toNanos());
        client.profileOf(ANA);

        server.verify();
    }

    @Test
    @DisplayName("un 403 o un 5xx de Users es indisponibilidad y no deja al alumno sin perfil en caché")
    void errorsAreUnavailableAndNotCached() {
        server.expect(requestTo(url(ANA))).andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(url(BETO))).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo(url(ANA)))
                .andRespond(withSuccess(profile("Camila", "Sosa", "null", "null"), MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(UserProfilesUnavailableException.class).isThrownBy(() -> client.profileOf(ANA));
        now.addAndGet(FAILURE_TTL.plusSeconds(1).toNanos());
        assertThatExceptionOfType(UserProfilesUnavailableException.class).isThrownBy(() -> client.profileOf(BETO));
        now.addAndGet(FAILURE_TTL.plusSeconds(1).toNanos());
        assertThat(client.profileOf(ANA)).isPresent();
        server.verify();
    }



    @Test
    @DisplayName("una respuesta con otra forma no se toma como perfil ni queda 30 min en caché")
    void aProfileWithoutNamesIsNotAProfile() {
        server.expect(requestTo(url(ANA)))
                .andRespond(withSuccess("{\"data\":" + profile("Camila", "Sosa", "null", "null") + "}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(url(ANA)))
                .andRespond(withSuccess(profile("Camila", "Sosa", "null", "null"), MediaType.APPLICATION_JSON));

        assertThat(client.profileOf(ANA)).isEmpty();
        now.addAndGet(MISSING_TTL.plusSeconds(1).toNanos());

        assertThat(client.profileOf(ANA)).isPresent();
        server.verify();
    }

    @Test
    @DisplayName("una falla de red al pedir el token no suspende el legajo: es indisponibilidad, no scope rechazado")
    void aTransportFailureOfTheTokenDoesNotDropTheLegajo() {
        List<String> askedScopes = new ArrayList<>();
        RestClient.Builder builder = builderWithProductionNaming();
        MockRestServiceServer users = MockRestServiceServer.bindTo(builder).build();
        Ticker ticker = now::get;
        HttpUserProfilesClient flaky = new HttpUserProfilesClient(builder, properties(), target -> {
            askedScopes.add(target.scope());
            if (askedScopes.size() == 1) {
                throw new TechnicalTokenUnavailableException("timeout", new ResourceAccessException("timeout"));
            }
            return "technical-token";
        }, ticker);
        users.expect(ExpectedCount.once(), requestTo(url(ANA)))
                .andRespond(withSuccess(profile("Camila", "Sosa", "\"404909\"", "null"), MediaType.APPLICATION_JSON));
        String both = PROFILE_SCOPE + " " + LEGAJO_SCOPE;

        assertThatExceptionOfType(UserProfilesUnavailableException.class).isThrownBy(() -> flaky.profileOf(ANA));
        now.addAndGet(FAILURE_TTL.plusSeconds(1).toNanos());

        assertThat(flaky.profileOf(ANA).orElseThrow().fileNumber()).isEqualTo("404909");
        assertThat(askedScopes).containsExactly(both, both);
        users.verify();
    }



    @Test
    @DisplayName("pide el token con perfil y legajo; si Users rechaza el scope (400), pide el perfil igual, sin legajo")
    void theLegajoScopeIsOptional() {
        List<String> askedScopes = new ArrayList<>();
        RestClient.Builder builder = builderWithProductionNaming();
        MockRestServiceServer users = MockRestServiceServer.bindTo(builder).build();
        Ticker ticker = now::get;
        HttpUserProfilesClient withoutLegajo = new HttpUserProfilesClient(builder, properties(), target -> {
            askedScopes.add(target.scope());
            if (target.scope().contains(LEGAJO_SCOPE)) {
                throw new TechnicalTokenUnavailableException("scope no otorgado",
                        HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Bad Request",
                                HttpHeaders.EMPTY, new byte[0], null));
            }
            return "profile-only-token";
        }, ticker);
        users.expect(ExpectedCount.times(3), header(HttpHeaders.AUTHORIZATION, "Bearer profile-only-token"))
                .andRespond(withSuccess(profile("Camila", "Sosa", "null", "null"), MediaType.APPLICATION_JSON));
        String both = PROFILE_SCOPE + " " + LEGAJO_SCOPE;

        assertThat(withoutLegajo.profileOf(ANA)).isPresent();
        withoutLegajo.profileOf(BETO);
        assertThat(askedScopes).containsExactly(both, PROFILE_SCOPE, PROFILE_SCOPE);

        now.addAndGet(MISSING_TTL.plusSeconds(1).toNanos());
        withoutLegajo.profileOf(UUID.fromString("33333333-3333-4333-8333-333333333333"));
        assertThat(askedScopes).endsWith(both, PROFILE_SCOPE);
        users.verify();
    }

    @Test
    @DisplayName("sin token técnico no llama a Users y avisa la indisponibilidad")
    void withoutATechnicalTokenIsUnavailable() {
        RestClient.Builder builder = builderWithProductionNaming();
        MockRestServiceServer untouched = MockRestServiceServer.bindTo(builder).build();
        HttpUserProfilesClient withoutToken = new HttpUserProfilesClient(builder, properties(), target -> {
            throw new TechnicalTokenUnavailableException("Users no emitió el token", null);
        });

        assertThatExceptionOfType(UserProfilesUnavailableException.class)
                .isThrownBy(() -> withoutToken.profileOf(ANA));
        untouched.verify();
    }

    @Test
    @DisplayName("N llamadas concurrentes al mismo usuario piden el perfil una sola vez")
    void concurrentCallsForTheSameUserLoadOnce() throws Exception {
        BlockingRequestFactory downstream = new BlockingRequestFactory(HttpStatus.OK,
                profile("Camila", "Sosa", "null", "null"));
        HttpUserProfilesClient singleFlight = new HttpUserProfilesClient(
                RestClient.builder().requestFactory(downstream), properties(),
                target -> "technical-token", now::get);
        int callers = 12;
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Optional<UserProfile>>> results = new ArrayList<>();
        try {
            for (int i = 0; i < callers; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return singleFlight.profileOf(ANA);
                }));
            }
            start.countDown();
            assertThat(downstream.awaitFirstRequest()).isTrue();
            downstream.release();

            for (Future<Optional<UserProfile>> result : results) {
                assertThat(result.get(5, TimeUnit.SECONDS)).isPresent();
            }
            assertThat(downstream.requests()).isEqualTo(1);
        } finally {
            downstream.release();
            pool.shutdownNow();
        }
    }

    private static UserProfilesProperties properties() {
        return new UserProfilesProperties("http://gateway", "/api/users/profile/{userId}", Duration.ofSeconds(2),
                new UserProfilesProperties.Token("users-test-audience", PROFILE_SCOPE, LEGAJO_SCOPE),
                new UserProfilesProperties.Cache(TTL, MISSING_TTL, 100, BUDGET, FAILURE_TTL), ClientMode.HTTP);
    }

    private static String url(UUID userId) {
        return "http://gateway/api/users/profile/" + userId;
    }

    private static String profile(String firstNames, String lastNames, String legajo, String avatarUrl) {
        return "{\"id\":\"" + ANA + "\",\"first_names\":\"" + firstNames + "\",\"last_names\":\"" + lastNames
                + "\",\"github_username\":null,\"avatar_ref\":\"a/b.png\",\"legajo\":" + legajo
                + ",\"avatar_url\":" + avatarUrl + "}";
    }

    /**
     * Builder con un mapper en snake_case: fija los nombres del wire de Users con
     * {@code @JsonProperty} explícito, sin depender de ninguna estrategia global.
     */
    private static RestClient.Builder builderWithProductionNaming() {
        JsonMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        return RestClient.builder()
                .messageConverters(List.of(new JacksonJsonHttpMessageConverter(mapper)));
    }
}
