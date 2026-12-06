package com.utn.tpi.roadmap.clients.accounting;

import com.utn.tpi.roadmap.support.BoundTestOrganization;
import org.junit.jupiter.api.extension.ExtendWith;
import com.utn.tpi.roadmap.support.TestOrganization;
import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.clients.support.BlockingRequestFactory;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Cliente HTTP del lote de vidas perdidas de Accounting (HU-25, T-25.2; acta v1 §3.5). */
@ExtendWith(BoundTestOrganization.class)
class HttpLostLivesClientTest {

    private static final UUID COURSE = UUID.fromString("cccccccc-0000-4000-8000-000000000001");

    private static final UUID ANA = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static final UUID BETO = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private static final String URL = "http://gateway/api/accounting/courses/" + COURSE
            + "/accounts?page=0&size=500&organization_id=" + TestOrganization.ID;

    /** Vida de un lote en caché en estos tests. */
    private static final Duration TTL = Duration.ofSeconds(30);

    /** Tiempo sin reintentar tras una falla en estos tests. */
    private static final Duration FAILURE_TTL = Duration.ofSeconds(10);

    /** Reloj de las cachés, en nanosegundos. */
    private final AtomicLong now = new AtomicLong();

    private MockRestServiceServer server;

    private HttpLostLivesClient client;

    @BeforeEach
    void setUp() {
        newClient();
    }

    @Test
    @DisplayName("lee el lote del endpoint (snake_case) en una sola llamada, con el token técnico")
    void readsTheBatchOfTheContract() {
        server.expect(requestTo(URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andRespond(withSuccess("[" + accountSnake(ANA, 2) + "," + accountSnake(BETO, 0) + "]",
                        MediaType.APPLICATION_JSON));

        Map<UUID, Integer> lostLives = client.lostLivesOf(COURSE);

        assertThat(lostLives).containsExactlyInAnyOrderEntriesOf(Map.of(ANA, 2, BETO, 0));
        server.verify();
    }

    @Test
    @DisplayName("Lost-lives caches are isolated by organization")
    void cacheIsScopedByOrganization() {
        UUID otherOrganization = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
        String otherUrl = "http://gateway/api/accounting/courses/" + COURSE
                + "/accounts?page=0&size=500&organization_id=" + otherOrganization;
        server.expect(requestTo(URL)).andRespond(withSuccess("[" + accountSnake(ANA, 2) + "]",
                MediaType.APPLICATION_JSON));
        server.expect(requestTo(otherUrl)).andRespond(withSuccess("[" + accountSnake(ANA, 1) + "]",
                MediaType.APPLICATION_JSON));

        Map<UUID, Integer> first = client.lostLivesOf(COURSE);
        Map<UUID, Integer> other = OrganizationContext.withOrganization(otherOrganization,
                () -> client.lostLivesOf(COURSE));

        assertThat(first).containsEntry(ANA, 2);
        assertThat(other).containsEntry(ANA, 1);
        server.verify();
    }

    @Test
    @DisplayName("acepta también el camelCase del acta v1 §3.5")
    void acceptsTheLegacyCamelCase() {
        server.expect(requestTo(URL)).andRespond(withSuccess(
                "[" + account(ANA, 3) + "]", MediaType.APPLICATION_JSON));

        assertThat(client.lostLivesOf(COURSE)).containsEntry(ANA, 3);
    }

    @Test
    @DisplayName("acepta respuesta paginada de una sola página (#221)")
    void acceptsSinglePagePaginatedResponse() {
        server.expect(requestTo(URL)).andRespond(withSuccess("""
                {
                  "content": [%s, %s],
                  "page": 0,
                  "size": 500,
                  "has_next": false
                }
                """.formatted(accountSnake(ANA, 4), accountSnake(BETO, 1)), MediaType.APPLICATION_JSON));

        Map<UUID, Integer> lostLives = client.lostLivesOf(COURSE);

        assertThat(lostLives).containsExactlyInAnyOrderEntriesOf(Map.of(ANA, 4, BETO, 1));
        server.verify();
    }

    @Test
    @DisplayName("recorre múltiples páginas cuando has_next es true (#221)")
    void fetchesMultiplePagesWhenHasNextIsTrue() {
        String page0Url = "http://gateway/api/accounting/courses/" + COURSE
                + "/accounts?page=0&size=500&organization_id=" + TestOrganization.ID;
        String page1Url = "http://gateway/api/accounting/courses/" + COURSE
                + "/accounts?page=1&size=500&organization_id=" + TestOrganization.ID;

        server.expect(requestTo(page0Url)).andRespond(withSuccess("""
                {
                  "content": [%s],
                  "page": 0,
                  "size": 500,
                  "has_next": true
                }
                """.formatted(accountSnake(ANA, 5)), MediaType.APPLICATION_JSON));

        server.expect(requestTo(page1Url)).andRespond(withSuccess("""
                {
                  "content": [%s],
                  "page": 1,
                  "size": 500,
                  "has_next": false
                }
                """.formatted(accountSnake(BETO, 2)), MediaType.APPLICATION_JSON));

        Map<UUID, Integer> lostLives = client.lostLivesOf(COURSE);

        assertThat(lostLives).containsExactlyInAnyOrderEntriesOf(Map.of(ANA, 5, BETO, 2));
        server.verify();
    }

    @Test
    @DisplayName("un curso sin cuentas responde el lote vacío, que no es una caída")
    void anEmptyBatchIsNotAnOutage() {
        server.expect(requestTo(URL)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertThat(client.lostLivesOf(COURSE)).isEmpty();
    }

    @Test
    @DisplayName("una cuenta sin alumno, sin vidas o con vidas negativas invalida el lote: no se inventa un cero")
    void anInvalidAccountInvalidatesTheBatch() {
        for (String account : List.of("{\"total_lives_lost\":1}", "{\"student_id\":\"" + ANA + "\"}",
                accountSnake(ANA, -1))) {
            newClient();
            server.expect(requestTo(URL)).andRespond(withSuccess("[" + account + "]", MediaType.APPLICATION_JSON));

            assertThatExceptionOfType(LostLivesUnavailableException.class)
                    .isThrownBy(() -> client.lostLivesOf(COURSE));
            server.verify();
        }
    }

    @Test
    @DisplayName("dos cuentas del mismo alumno invalidan el lote: el orden no depende de cuál llegó última")
    void aDuplicatedStudentInvalidatesTheBatch() {
        server.expect(requestTo(URL)).andRespond(withSuccess(
                "[" + account(ANA, 2) + "," + account(BETO, 1) + "," + account(ANA, 0) + "]",
                MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(LostLivesUnavailableException.class)
                .isThrownBy(() -> client.lostLivesOf(COURSE))
                .withMessageContaining("mismo alumno");
    }

    @Test
    @DisplayName("un 5xx, un 408 o un 429 de Accounting es indisponibilidad")
    void errorsAreUnavailable() {
        for (HttpStatus status : List.of(HttpStatus.SERVICE_UNAVAILABLE, HttpStatus.REQUEST_TIMEOUT,
                HttpStatus.TOO_MANY_REQUESTS)) {
            newClient();
            server.expect(requestTo(URL)).andRespond(withStatus(status));

            assertThatExceptionOfType(LostLivesUnavailableException.class)
                    .isThrownBy(() -> client.lostLivesOf(COURSE))
                    .isNotInstanceOf(LostLivesRejectedException.class)
                    .withMessageContaining("no respondió");
            server.verify();
        }
    }

    @Test
    @DisplayName("un 401 o un 403 es un rechazo, no una caída: apunta al token técnico y guarda el request_id")
    void anAccessRejectionIsNotReportedAsAnOutage() {
        for (HttpStatus status : List.of(HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN)) {
            newClient();
            server.expect(requestTo(URL)).andRespond(withStatus(status)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body("{\"error\":\"ACCESS_FORBIDDEN\",\"request_id\":\"req-1\"}"));

            assertThatExceptionOfType(LostLivesRejectedException.class)
                    .isThrownBy(() -> client.lostLivesOf(COURSE))
                    .withMessageContaining("rechazó la consulta")
                    .withMessageContaining("status=" + status.value())
                    .withMessageContaining("error=ACCESS_FORBIDDEN")
                    .withMessageContaining("request_id=req-1")
                    .withMessageContaining("app.clients.lost-lives.token");
            server.verify();
        }
    }

    @Test
    @DisplayName("un 400 es una consulta rechazada, sin la pista del token técnico")
    void aBadRequestIsARejectedRequest() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"INVALID_QUERY\",\"request_id\":\"req-400\"}"));

        assertThatExceptionOfType(LostLivesRejectedException.class)
                .isThrownBy(() -> client.lostLivesOf(COURSE))
                .withMessageContaining("rechazó la consulta")
                .withMessageContaining("request_id=req-400")
                .withMessageNotContaining("app.clients.lost-lives.token");
        server.verify();
    }

    @Test
    @DisplayName("un 404 ACCOUNT_NOT_FOUND es faltante de datos: el desempate queda neutro")
    void aMissingAccountIsNotAnOutage() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body("{\"error\":\"ACCOUNT_NOT_FOUND\"}"));

        assertThat(client.lostLivesOf(COURSE)).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("un 404 sin ACCOUNT_NOT_FOUND (ruta mal ruteada) es una consulta rechazada, no un lote vacío")
    void aNotFoundWithoutTheAccountCodeIsARejectedRequest() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body("{\"error\":\"NOT_FOUND\"}"));

        assertThatExceptionOfType(LostLivesRejectedException.class)
                .isThrownBy(() -> client.lostLivesOf(COURSE))
                .withMessageContaining("rechazó la consulta");
        server.verify();
    }

    @Test
    @DisplayName("un lote leído queda en caché: no se llama a Accounting en cada consulta del ranking")
    void aBatchIsCached() {
        server.expect(ExpectedCount.twice(), requestTo(URL))
                .andRespond(withSuccess("[" + account(ANA, 2) + "]", MediaType.APPLICATION_JSON));

        client.lostLivesOf(COURSE);
        client.lostLivesOf(COURSE);
        now.addAndGet(TTL.plusSeconds(1).toNanos());
        client.lostLivesOf(COURSE);

        server.verify();
    }

    @Test
    @DisplayName("tras una falla no reintenta hasta que vence su ventana: no se espera el timeout en cada consulta")
    void aFailureIsNotRetriedInsideItsWindow() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo(URL))
                .andRespond(withSuccess("[" + account(ANA, 2) + "]", MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(LostLivesUnavailableException.class).isThrownBy(() -> client.lostLivesOf(COURSE));
        assertThatExceptionOfType(LostLivesUnavailableException.class).isThrownBy(() -> client.lostLivesOf(COURSE));
        now.addAndGet(FAILURE_TTL.plusSeconds(1).toNanos());

        assertThat(client.lostLivesOf(COURSE)).containsEntry(ANA, 2);
        server.verify();
    }

    @Test
    @DisplayName("un rechazo sigue siendo rechazo dentro de su ventana: la falla recordada no pierde el tipo")
    void aRejectionKeepsItsTypeInsideItsWindow() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatExceptionOfType(LostLivesRejectedException.class).isThrownBy(() -> client.lostLivesOf(COURSE));
        assertThatExceptionOfType(LostLivesRejectedException.class)
                .isThrownBy(() -> client.lostLivesOf(COURSE))
                .withMessageContaining("status=403");
        server.verify();
    }

    @Test
    @DisplayName("sin audience configurada no hay token: avisa la indisponibilidad sin llamar a Accounting")
    void withoutAudienceThereIsNoCall() {
        RestClient.Builder builder = builderWithProductionNaming();
        MockRestServiceServer untouched = MockRestServiceServer.bindTo(builder).build();
        HttpLostLivesClient unconfigured = new HttpLostLivesClient(builder, properties(""), target -> "technical-token");

        assertThatExceptionOfType(LostLivesUnavailableException.class)
                .isThrownBy(() -> unconfigured.lostLivesOf(COURSE))
                .withMessageContaining("app.clients.lost-lives.token");
        untouched.verify();
    }

    @Test
    @DisplayName("si no se puede emitir el token técnico, avisa la indisponibilidad")
    void withoutATechnicalTokenIsUnavailable() {
        HttpLostLivesClient withoutToken = new HttpLostLivesClient(builderWithProductionNaming(),
                properties("accounting-test-audience"), target -> {
                    throw new TechnicalTokenUnavailableException("Users no emitió el token", null);
                });

        assertThatExceptionOfType(LostLivesUnavailableException.class)
                .isThrownBy(() -> withoutToken.lostLivesOf(COURSE));
    }

    @Test
    @DisplayName("vencido el tiempo total no pide otra página y queda indisponible")
    void stopsWhenTheTotalTimeoutExpires() {
        RestClient.Builder builder = builderWithProductionNaming();
        MockRestServiceServer limitedServer = MockRestServiceServer.bindTo(builder).build();
        LostLivesProperties expired = new LostLivesProperties("http://gateway",
                "/api/accounting/courses/{courseId}/accounts", 500, 100, Duration.ofSeconds(2), Duration.ZERO,
                new LostLivesProperties.Token("accounting-test-audience", "accounting-test-scope"),
                new LostLivesProperties.Cache(TTL, FAILURE_TTL, 100), ClientMode.HTTP);
        HttpLostLivesClient limited = new HttpLostLivesClient(builder, expired, target -> "technical-token", now::get);
        limitedServer.expect(requestTo(URL)).andRespond(withSuccess("""
                {"content": [], "has_next": true}
                """, MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(LostLivesUnavailableException.class)
                .isThrownBy(() -> limited.lostLivesOf(COURSE));
        limitedServer.verify();
    }

    @Test
    @DisplayName("N llamadas concurrentes al mismo curso piden el lote una sola vez")
    void concurrentCallsLoadTheBatchOnce() throws Exception {
        BlockingRequestFactory downstream = new BlockingRequestFactory(HttpStatus.OK,
                "[" + account(ANA, 2) + "]");
        HttpLostLivesClient singleFlight = new HttpLostLivesClient(
                RestClient.builder().requestFactory(downstream), properties("accounting-test-audience"),
                target -> "technical-token", now::get);
        int callers = 12;
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Map<UUID, Integer>>> results = new ArrayList<>();
        try {
            for (int i = 0; i < callers; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return OrganizationContext.withOrganization(TestOrganization.ID, () -> singleFlight.lostLivesOf(COURSE));
                }));
            }
            start.countDown();
            assertThat(downstream.awaitFirstRequest()).isTrue();
            downstream.release();

            for (Future<Map<UUID, Integer>> result : results) {
                assertThat(result.get(5, TimeUnit.SECONDS)).containsEntry(ANA, 2);
            }
            assertThat(downstream.requests()).isEqualTo(1);
        } finally {
            downstream.release();
            pool.shutdownNow();
        }
    }

    /** Cliente y servidor simulado nuevos: sin lotes ni fallas en caché. */
    private void newClient() {
        RestClient.Builder builder = builderWithProductionNaming();
        server = MockRestServiceServer.bindTo(builder).build();
        Ticker ticker = now::get;
        client = new HttpLostLivesClient(builder, properties("accounting-test-audience"),
                target -> "technical-token", ticker);
    }

    private static String account(UUID studentId, int totalLivesLost) {
        return "{\"studentId\":\"" + studentId + "\",\"totalLivesLost\":" + totalLivesLost
                + ",\"neverLostALife\":" + (totalLivesLost == 0) + "}";
    }

    /** Cuenta en el wire real del endpoint (snake_case). */
    private static String accountSnake(UUID studentId, int totalLivesLost) {
        return "{\"student_id\":\"" + studentId + "\",\"total_lives_lost\":" + totalLivesLost
                + ",\"never_lost_a_life\":" + (totalLivesLost == 0) + "}";
    }

    private static LostLivesProperties properties(String audience) {
        return new LostLivesProperties("http://gateway", "/api/accounting/courses/{courseId}/accounts",
                Duration.ofSeconds(2), new LostLivesProperties.Token(audience, "accounting-test-scope"),
                new LostLivesProperties.Cache(TTL, FAILURE_TTL, 100), ClientMode.HTTP);
    }

    /**
     * Builder con un mapper en snake_case, como el de producción: los nombres del
     * wire de Accounting se fijan con {@code @JsonProperty}, sin depender de la estrategia global.
     */
    private static RestClient.Builder builderWithProductionNaming() {
        JsonMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        return RestClient.builder()
                .messageConverters(List.of(new JacksonJsonHttpMessageConverter(mapper)));
    }

    @Test
    @DisplayName("asserts the request organization with organization_id, as Accounting requires for a service token")
    void sendsTheRequestOrganization() {
        UUID organizationId = UUID.randomUUID();
        server.expect(requestTo(startsWith("http://gateway/api/accounting/courses/" + COURSE + "/accounts")))
                .andExpect(queryParam("organization_id", organizationId.toString()))
                .andRespond(withSuccess("[" + accountSnake(ANA, 1) + "]", MediaType.APPLICATION_JSON));

        Map<UUID, Integer> lostLives = OrganizationContext.withOrganization(organizationId,
                () -> client.lostLivesOf(COURSE));

        assertThat(lostLives).containsEntry(ANA, 1);
        server.verify();
    }
}
