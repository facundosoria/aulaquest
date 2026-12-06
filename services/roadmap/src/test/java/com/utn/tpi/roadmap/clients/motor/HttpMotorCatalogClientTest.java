package com.utn.tpi.roadmap.clients.motor;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenTarget;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.support.BoundTestOrganization;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Cliente HTTP del catálogo del Motor contra las rutas de develop de tpi-engine-challenge (T-01.8). */
@ExtendWith(BoundTestOrganization.class)
class HttpMotorCatalogClientTest {

    private static final String BASE_URL = "http://gateway";

    private static final String EXISTS_PATH = "/api/engine-challenge/challenges/{challengeId}";

    private static final String POOL_PATH = "/api/engine-challenge/challenges";

    private static final String LOOKUP_PATH = "/api/engine-challenge/challenges/catalog/lookup";

    /** Token opaco de prueba; no representa credenciales reales. */
    private static final String TOKEN = "technical-token";

    /** Audience ficticia, limitada al test. */
    private static final String AUDIENCE = "engine-challenge-test-audience";

    private static final String SCOPE = "challenges.catalog.read";

    private static final UUID CHALLENGE = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");

    private static final UUID OTHER = UUID.fromString("8b1e2c4a-1234-4a1b-9c3d-abcdef123456");

    private static final UUID AUTHOR = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private static final UUID OTHER_AUTHOR = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private static final String EXISTS_URL = BASE_URL + "/api/engine-challenge/challenges/" + CHALLENGE
            + "?organization_id=" + TestOrganization.ID;

    private static final String POOL_URL = BASE_URL + POOL_PATH + "?status=PUBLISHED&page=0&size=100"
            + "&organization_id=" + TestOrganization.ID;

    private static final String LOOKUP_URL = BASE_URL + LOOKUP_PATH + "?organization_id=" + TestOrganization.ID;

    private MockRestServiceServer server;

    private AtomicReference<TechnicalTokenTarget> requestedTarget;

    private HttpMotorCatalogClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        requestedTarget = new AtomicReference<>();
        TechnicalTokenProvider tokens = target -> {
            requestedTarget.set(target);
            return TOKEN;
        };
        client = new HttpMotorCatalogClient(builder, properties(AUDIENCE, SCOPE), tokens);
    }

    @Test
    @DisplayName("existsChallenge usa la ruta con path-variable, el Bearer y el scope challenges.catalog.read")
    void existsUsesThePathVariableRouteWithTheServiceToken() {
        server.expect(requestTo(EXISTS_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(withSuccess("""
                        {"id":"%s","status":"PUBLISHED","current_version":1,"type":"PRACTICAL"}
                        """.formatted(CHALLENGE), MediaType.APPLICATION_JSON));

        assertThat(client.existsChallenge(CHALLENGE)).isTrue();
        assertThat(requestedTarget.get()).isEqualTo(new TechnicalTokenTarget(AUDIENCE, SCOPE));
        server.verify();
    }

    @Test
    @DisplayName("404 del Motor = el desafío no existe, no es una caída")
    void notFoundMeansUnknown() {
        server.expect(requestTo(EXISTS_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.existsChallenge(CHALLENGE)).isFalse();
    }

    @Test
    @DisplayName("findChallenge mapea el catálogo: id, status, tipo y author_id")
    void findChallengeMapsTheCatalogDetail() {
        server.expect(requestTo(EXISTS_URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(withSuccess("""
                        {"id":"%s","author_id":"%s","status":"PUBLISHED","current_version":1,"type":"PRACTICAL"}
                        """.formatted(CHALLENGE, AUTHOR), MediaType.APPLICATION_JSON));

        MotorChallengeDetail detail = client.findChallenge(CHALLENGE).orElseThrow();

        assertThat(detail.id()).isEqualTo(CHALLENGE);
        assertThat(detail.status()).isEqualTo("PUBLISHED");
        assertThat(detail.nodeType()).isEqualTo(NodeType.PRACTICAL_CHALLENGE);
        assertThat(detail.isPublished()).isTrue();
        assertThat(detail.authorId()).isEqualTo(AUTHOR);
    }

    @Test
    @DisplayName("findChallenge tolera el catálogo de un Motor viejo, sin author_id")
    void findChallengeToleratesTheCatalogWire() {
        server.expect(requestTo(EXISTS_URL))
                .andRespond(withSuccess("""
                        {"id":"%s","status":"ARCHIVED","current_version":3,"type":"THEORETICAL"}
                        """.formatted(CHALLENGE), MediaType.APPLICATION_JSON));

        MotorChallengeDetail detail = client.findChallenge(CHALLENGE).orElseThrow();

        assertThat(detail.id()).isEqualTo(CHALLENGE);
        assertThat(detail.status()).isEqualTo("ARCHIVED");
        assertThat(detail.nodeType()).isEqualTo(NodeType.THEORETICAL_CHALLENGE);
        assertThat(detail.isPublished()).isFalse();
        // Sin author_id el validador cae al listado: el rollout del Motor nuevo es progresivo.
        assertThat(detail.authorId()).isNull();
    }

    @Test
    @DisplayName("findChallenge devuelve vacío si el Motor responde 404")
    void findChallengeIsEmptyWhenUnknown() {
        server.expect(requestTo(EXISTS_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.findChallenge(CHALLENGE)).isEmpty();
    }

    @Test
    @DisplayName("findChallenge señala indisponibilidad si el Motor rechaza o cae")
    void findChallengeIsUnavailableOnErrors() {
        server.expect(requestTo(EXISTS_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(EXISTS_URL)).andRespond(withServerError());

        assertThatExceptionOfType(MotorCatalogUnavailableException.class)
                .isThrownBy(() -> client.findChallenge(CHALLENGE));
        assertThatExceptionOfType(MotorCatalogUnavailableException.class)
                .isThrownBy(() -> client.findChallenge(CHALLENGE));
    }

    @Test
    @DisplayName("403 o 5xx del Motor se señalan como indisponibilidad")
    void forbiddenAndServerErrorsAreUnavailable() {
        server.expect(requestTo(EXISTS_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(EXISTS_URL)).andRespond(withServerError());

        assertThatExceptionOfType(MotorCatalogUnavailableException.class)
                .isThrownBy(() -> client.existsChallenge(CHALLENGE));
        assertThatExceptionOfType(MotorCatalogUnavailableException.class)
                .isThrownBy(() -> client.existsChallenge(CHALLENGE));
    }

    @Test
    @DisplayName("sin audience y scope confirmados la llamada se degrada en vez de romper el arranque")
    void missingTokenTargetIsUnavailable() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer untouched = MockRestServiceServer.bindTo(builder).build();
        HttpMotorCatalogClient unconfigured =
                new HttpMotorCatalogClient(builder, properties("", ""), target -> TOKEN);

        assertThatExceptionOfType(MotorCatalogUnavailableException.class)
                .isThrownBy(() -> unconfigured.existsChallenge(CHALLENGE));
        assertThatExceptionOfType(MotorCatalogUnavailableException.class)
                .isThrownBy(unconfigured::fetchPublishedChallenges);
        untouched.verify();
    }

    @Test
    @DisplayName("si el emisor no entrega token no se llama al Motor y se señala indisponibilidad")
    void tokenFailureIsUnavailable() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer untouched = MockRestServiceServer.bindTo(builder).build();
        HttpMotorCatalogClient withoutToken = new HttpMotorCatalogClient(builder, properties(AUDIENCE, SCOPE),
                target -> {
                    throw new TechnicalTokenUnavailableException("Users no responde");
                });

        assertThatExceptionOfType(MotorCatalogUnavailableException.class)
                .isThrownBy(() -> withoutToken.existsChallenge(CHALLENGE));
        untouched.verify();
    }

    @Test
    @DisplayName("el pool por cohorte pide course_cohort_id al Motor y descarta lo de otra cohorte")
    void cohortPoolAsksTheMotorForOneCohort() {
        UUID cohort = UUID.fromString("33333333-3333-3333-3333-333333333333");
        server.expect(requestTo(POOL_URL + "&course_cohort_id=" + cohort))
                .andRespond(withSuccess("""
                        {"content":[
                          {"id":"%s","type":"PRACTICAL","status":"PUBLISHED","title":"A",
                           "difficulty":"EASY","author_id":"%s","course_cohort_id":"%s"},
                          {"id":"%s","type":"PRACTICAL","status":"PUBLISHED","title":"B",
                           "difficulty":"EASY","author_id":"%s","course_cohort_id":"%s"}
                        ]}
                        """.formatted(CHALLENGE, AUTHOR, cohort, OTHER, AUTHOR, UUID.randomUUID()),
                        MediaType.APPLICATION_JSON));

        assertThat(client.fetchPublishedChallenges(cohort)).extracting(MotorChallenge::id)
                .containsExactly(CHALLENGE);
        server.verify();
    }

    @Test
    @DisplayName("el pool pide PUBLISHED, mapea tipo, dificultad y author_id, y descarta lo no publicable")
    void poolMapsPublishedChallenges() {
        server.expect(requestTo(POOL_URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(withSuccess("""
                        {"content":[
                          {"id":"%s","type":"PRACTICAL","status":"PUBLISHED","title":"Bucles",
                           "difficulty":"EASY","author_id":"%s"},
                          {"id":"%s","type":"THEORETICAL","status":"PUBLISHED","title":"Tipos de datos",
                           "difficulty":"HARD","author_id":"%s"},
                          {"id":"%s","type":"PRACTICAL","status":"DRAFT","title":"Borrador",
                           "difficulty":"EASY","author_id":"%s"},
                          {"id":"%s","type":"UNKNOWN","status":"PUBLISHED","title":"Raro",
                           "difficulty":"EASY","author_id":"%s"},
                          {"id":null,"type":"PRACTICAL","status":"PUBLISHED","title":"Sin id",
                           "difficulty":"EASY","author_id":"%s"}
                        ],"page":0,"size":100,"totalElements":5,"totalPages":1}
                        """.formatted(CHALLENGE, AUTHOR, OTHER, OTHER_AUTHOR, UUID.randomUUID(), AUTHOR,
                        UUID.randomUUID(), AUTHOR, AUTHOR),
                        MediaType.APPLICATION_JSON));

        List<MotorChallenge> pool = client.fetchPublishedChallenges();

        assertThat(pool).containsExactly(
                new MotorChallenge(CHALLENGE, NodeType.PRACTICAL_CHALLENGE, "Bucles", "EASY", AUTHOR),
                new MotorChallenge(OTHER, NodeType.THEORETICAL_CHALLENGE, "Tipos de datos", "HARD", OTHER_AUTHOR));
    }

    @Test
    @DisplayName("los borradores no se piden al Motor: con token de servicio el listado DRAFT siempre viene vacío")
    void draftsAreNotRequestedWithTheServiceToken() {
        assertThat(client.fetchDraftChallenges()).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("el pool pagina hasta el tope de 3 páginas de 100 (300 desafíos)")
    void poolPagesUpToTheConfiguredLimit() {
        server.expect(requestTo(pageUrl(0))).andRespond(withSuccess(page(poolPage(0, 100)), MediaType.APPLICATION_JSON));
        server.expect(requestTo(pageUrl(1))).andRespond(withSuccess(page(poolPage(100, 100)), MediaType.APPLICATION_JSON));
        server.expect(requestTo(pageUrl(2))).andRespond(withSuccess(page(poolPage(200, 50)), MediaType.APPLICATION_JSON));

        assertThat(client.fetchPublishedChallenges()).hasSize(250);
        server.verify();
    }

    @Test
    @DisplayName("si la última página del tope de seguridad sigue llena avisa que el pool pudo quedar truncado")
    void warnsWhenThePoolReachesItsCeiling() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer ceilingServer = MockRestServiceServer.bindTo(builder).build();
        HttpMotorCatalogClient ceilingClient = new HttpMotorCatalogClient(builder,
                properties(AUDIENCE, SCOPE, 3), target -> TOKEN);
        Logger logger = (Logger) LoggerFactory.getLogger(HttpMotorCatalogClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            ceilingServer.expect(requestTo(pageUrl(0)))
                    .andRespond(withSuccess(page(poolPage(0, 100)), MediaType.APPLICATION_JSON));
            ceilingServer.expect(requestTo(pageUrl(1)))
                    .andRespond(withSuccess(page(poolPage(100, 100)), MediaType.APPLICATION_JSON));
            ceilingServer.expect(requestTo(pageUrl(2)))
                    .andRespond(withSuccess(page(poolPage(200, 100)), MediaType.APPLICATION_JSON));

            assertThat(ceilingClient.fetchPublishedChallenges()).hasSize(300);

            assertThat(appender.list).anyMatch(event -> event.getLevel() == Level.WARN
                    && event.getFormattedMessage().contains("tope"));
            ceilingServer.verify();
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    @DisplayName("el pool sigue paginando más allá de los 300 desafíos hasta que el Motor termina")
    void poolPagesPastTheOldCeiling() {
        server.expect(requestTo(pageUrl(0)))
                .andRespond(withSuccess(page(poolPage(0, 100)), MediaType.APPLICATION_JSON));
        server.expect(requestTo(pageUrl(1)))
                .andRespond(withSuccess(page(poolPage(100, 100)), MediaType.APPLICATION_JSON));
        server.expect(requestTo(pageUrl(2)))
                .andRespond(withSuccess(page(poolPage(200, 100)), MediaType.APPLICATION_JSON));
        server.expect(requestTo(pageUrl(3)))
                .andRespond(withSuccess(page(poolPage(300, 50)), MediaType.APPLICATION_JSON));

        assertThat(client.fetchPublishedChallenges()).hasSize(350);
        server.verify();
    }

    @Test
    @DisplayName("un pool que no llena el tope no avisa")
    void doesNotWarnBelowTheCeiling() {
        Logger logger = (Logger) LoggerFactory.getLogger(HttpMotorCatalogClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            server.expect(requestTo(pageUrl(0))).andRespond(withSuccess(page(poolPage(0, 100)), MediaType.APPLICATION_JSON));
            server.expect(requestTo(pageUrl(1))).andRespond(withSuccess(page(poolPage(100, 100)), MediaType.APPLICATION_JSON));
            server.expect(requestTo(pageUrl(2))).andRespond(withSuccess(page(poolPage(200, 50)), MediaType.APPLICATION_JSON));

            client.fetchPublishedChallenges();

            assertThat(appender.list).noneMatch(event -> event.getLevel() == Level.WARN);
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    @DisplayName("el pool rechazado por el Motor (sin tpi-engine-challenge#60) es indisponibilidad, no vacío")
    void forbiddenPoolIsUnavailable() {
        server.expect(requestTo(POOL_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatExceptionOfType(MotorCatalogUnavailableException.class)
                .isThrownBy(client::fetchPublishedChallenges);
    }

    @Test
    @DisplayName("una página sin contenido es un pool vacío")
    void emptyPageIsAnEmptyPool() {
        server.expect(requestTo(POOL_URL)).andRespond(withSuccess("{\"content\":[]}", MediaType.APPLICATION_JSON));

        assertThat(client.fetchPublishedChallenges()).isEmpty();
    }

    @Test
    @DisplayName("lookupChallenges con lista vacía devuelve lista vacía sin invocar HTTP")
    void lookupWithEmptyListReturnsEmptyWithoutCallingHttp() {
        assertThat(client.lookupChallenges(List.of())).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("lookupChallenges con lote único (<=100) envía POST con Bearer y mapea items publicados")
    void lookupSingleBatchSendsPostAndParsesItems() {
        server.expect(requestTo(LOOKUP_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE))
                .andExpect(jsonPath("$.ids[0]").value(CHALLENGE.toString()))
                .andExpect(jsonPath("$.ids[1]").value(OTHER.toString()))
                .andRespond(withSuccess("""
                        {"items":[
                          {"id":"%s","status":"PUBLISHED","title":"Bucles"},
                          {"id":"%s","status":"PUBLISHED","title":"Tipos"}
                        ]}
                        """.formatted(CHALLENGE, OTHER), MediaType.APPLICATION_JSON));

        List<MotorChallenge> items = client.lookupChallenges(List.of(CHALLENGE, OTHER));

        assertThat(items).containsExactly(
                new MotorChallenge(CHALLENGE, NodeType.PRACTICAL_CHALLENGE, "Bucles"),
                new MotorChallenge(OTHER, NodeType.PRACTICAL_CHALLENGE, "Tipos"));
        server.verify();
    }

    @Test
    @DisplayName("lookupChallenges con >100 ids divide en lotes de hasta 100 y combina los resultados")
    void lookupMoreThan100IdsSplitsIntoBatchesAndCombinesResults() {
        List<UUID> ids = IntStream.range(0, 150)
                .mapToObj(index -> UUID.nameUUIDFromBytes(("challenge-lookup-" + index).getBytes(StandardCharsets.UTF_8)))
                .toList();

        server.expect(requestTo(LOOKUP_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(jsonPath("$.ids.length()").value(100))
                .andRespond(withSuccess(lookupResponse(ids.subList(0, 100)), MediaType.APPLICATION_JSON));

        server.expect(requestTo(LOOKUP_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(jsonPath("$.ids.length()").value(50))
                .andRespond(withSuccess(lookupResponse(ids.subList(100, 150)), MediaType.APPLICATION_JSON));

        List<MotorChallenge> items = client.lookupChallenges(ids);

        assertThat(items).hasSize(150);
        server.verify();
    }

    @Test
    @DisplayName("lookupChallenges ante 5xx o falla de red envuelve en MotorCatalogUnavailableException")
    void lookupFailsWithUnavailableOnHttpError() {
        server.expect(requestTo(LOOKUP_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServerError());

        assertThatExceptionOfType(MotorCatalogUnavailableException.class)
                .isThrownBy(() -> client.lookupChallenges(List.of(CHALLENGE)));
    }

    @Test
    @DisplayName("cada operación del catálogo propaga el contexto actual y no retiene el de otra request")
    void catalogOperationsFollowTheRequestOrganization() {
        UUID otherOrganization = UUID.randomUUID();
        String query = "?organization_id=" + otherOrganization;
        String detail = BASE_URL + "/api/engine-challenge/challenges/" + CHALLENGE + query;
        server.expect(requestTo(detail)).andRespond(withSuccess());
        server.expect(requestTo(detail)).andRespond(withSuccess("""
                {"id":"%s","type":"PRACTICAL","status":"PUBLISHED"}
                """.formatted(CHALLENGE), MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE_URL + LOOKUP_PATH + query))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.organization_id").doesNotExist())
                .andRespond(withSuccess("{\"items\":[]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE_URL + POOL_PATH + "?status=PUBLISHED&page=0&size=100"
                        + "&organization_id=" + otherOrganization))
                .andRespond(withSuccess("{\"content\":[]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(EXISTS_URL)).andRespond(withSuccess());

        OrganizationContext.withOrganization(otherOrganization, () -> {
            assertThat(client.existsChallenge(CHALLENGE)).isTrue();
            assertThat(client.findChallenge(CHALLENGE)).isPresent();
            assertThat(client.lookupChallenges(List.of(CHALLENGE))).isEmpty();
            assertThat(client.fetchPublishedChallenges()).isEmpty();
        });
        assertThat(client.existsChallenge(CHALLENGE)).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("sin organización ninguna lectura del catálogo sale hacia el Motor")
    void catalogOperationsRequireOrganization() {
        CompletableFuture.runAsync(() -> {
            assertThat(OrganizationContext.current()).isEmpty();
            assertThatExceptionOfType(IllegalStateException.class)
                    .isThrownBy(() -> client.existsChallenge(CHALLENGE));
            assertThatExceptionOfType(IllegalStateException.class)
                    .isThrownBy(() -> client.findChallenge(CHALLENGE));
            assertThatExceptionOfType(IllegalStateException.class)
                    .isThrownBy(() -> client.lookupChallenges(List.of(CHALLENGE)));
            assertThatExceptionOfType(IllegalStateException.class)
                    .isThrownBy(() -> client.fetchPublishedChallenges());
        }).join();
        server.verify();
    }

    private static String lookupResponse(List<UUID> batchIds) {
        StringBuilder items = new StringBuilder();
        for (int i = 0; i < batchIds.size(); i++) {
            if (items.length() > 0) {
                items.append(',');
            }
            items.append("""
                    {"id":"%s","status":"PUBLISHED","title":"Title %d"}
                    """.formatted(batchIds.get(i), i).trim());
        }
        return "{\"items\":[" + items + "]}";
    }

    private static MotorCatalogProperties properties(String audience, String scope) {
        return properties(audience, scope, MotorCatalogProperties.DEFAULT_POOL_MAX_PAGES);
    }

    private static MotorCatalogProperties properties(String audience, String scope, int poolMaxPages) {
        return new MotorCatalogProperties(BASE_URL, EXISTS_PATH, Duration.ofSeconds(2), audience, scope,
                ClientMode.HTTP, POOL_PATH, 100, poolMaxPages);
    }

    private static String pageUrl(int page) {
        return BASE_URL + POOL_PATH + "?status=PUBLISHED&page=" + page + "&size=100"
                + "&organization_id=" + TestOrganization.ID;
    }

    private static String page(String content) {
        return "{\"content\":[" + content + "]}";
    }

    private static String poolPage(int offset, int count) {
        StringBuilder items = new StringBuilder();
        for (int index = offset; index < offset + count; index++) {
            if (items.length() > 0) {
                items.append(',');
            }
            items.append("""
                    {"id":"%s","type":"PRACTICAL","status":"PUBLISHED","title":"Ch %d",
                     "difficulty":"EASY","author_id":"%s"}
                    """.formatted(UUID.nameUUIDFromBytes(("challenge-" + index).getBytes(StandardCharsets.UTF_8)),
                    index, AUTHOR).trim());
        }
        return items.toString();
    }
}
