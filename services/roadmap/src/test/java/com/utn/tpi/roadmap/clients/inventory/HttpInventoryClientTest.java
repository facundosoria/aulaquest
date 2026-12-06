package com.utn.tpi.roadmap.clients.inventory;

import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenTarget;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.support.BoundTestOrganization;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import java.net.SocketTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** T-03.2: HTTP, caché vigente y degradación del cliente de Accounting. */
@ExtendWith(BoundTestOrganization.class)
class HttpInventoryClientTest {

    /** URL configurable del Gateway. */
    private static final String BASE_URL = "http://gateway";

    /** Path §3.1 (lives-availability): endpoint liviano que consume el Gate. */
    private static final String LIVES_PATH =
            "/api/accounting/courses/{courseId}/accounts/{studentId}/lives-availability";

    /** Path del resumen de vidas, saldo e ítems (acta v1 §3.7), que usa la pantalla de inventario. */
    private static final String SUMMARY_PATH =
            "/api/accounting/courses/{courseId}/accounts/{studentId}/equip-summary";

    /** Retención del último dato conocido; el cliente no la usa. */
    private static final Duration RETENTION = Duration.ofHours(24);

    /** Timeout de conexión y lectura; el cliente no lo usa en estos tests. */
    private static final Duration TEST_TIMEOUT = Duration.ofSeconds(2);

    /** Token opaco de prueba; no representa credenciales reales. */
    private static final String TOKEN = "technical-token";

    /** Valores contractuales ficticios, limitados al test. */
    private static final String AUDIENCE = "accounting-test-audience";

    private static final String SCOPE = "accounting-test-scope";

    /** TTL técnico elegido solo para controlar el reloj del test. */
    private static final Duration TEST_TTL = Duration.ofSeconds(30);

    /** Curso del escenario. */
    private static final UUID COURSE_ID = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");

    /** Alumno del escenario. */
    private static final UUID STUDENT_ID = UUID.fromString("8b1e2c4a-1234-4a1b-9c3d-abcdef123456");

    /** Endpoint liviano de vidas; el Gate lee de aquí (§3.1). */
    private static final String LIVES_URL = BASE_URL + "/api/accounting/courses/" + COURSE_ID
            + "/accounts/" + STUDENT_ID + "/lives-availability?organization_id=" + TestOrganization.ID;

    /** Endpoint expandido del resumen de inventario; la pantalla lee de aquí (§3.7). */
    private static final String SUMMARY_URL = BASE_URL + "/api/accounting/courses/" + COURSE_ID
            + "/accounts/" + STUDENT_ID + "/equip-summary?organization_id=" + TestOrganization.ID;

    /** Respuesta de ejemplo del acta v1 §3.7, en el wire snake_case. */
    private static final String SUMMARY_BODY = """
            {"current_lives":3,"reserved_lives":1,"available_balance":850.00,"items":[
              {"item_instance_id":"3fa85f64-5717-4562-b3fc-2c963f66afa6","catalog_item_id":"SHIELD-001",
               "item_name":"Escudo x2","item_type":"SHIELD","item_effect":"LIFE_PROTECTION",
               "applicable_challenge_scope":"ALL","status":"EQUIPPED","max_charges":2,"remaining_uses":2},
              {"item_instance_id":"8b1e2c4a-1234-4a1b-9c3d-abcdef123456","catalog_item_id":"BOOST-007",
               "item_name":"Doble puntos","item_type":"BOOST","item_effect":"SCORE_MULTIPLIER",
               "applicable_challenge_scope":"PRACTICAL_ONLY","status":"CONSUMED","max_charges":1,
               "remaining_uses":0}
            ]}
            """;

    /** Clave del mensaje de un 401/403 de Accounting. */
    private static final String ACCESS_REJECTED = "error.inventory.access-rejected";

    /** Clave del mensaje del resto de los 4xx de Accounting. */
    private static final String REQUEST_REJECTED = "error.inventory.request-rejected";

    /** Servidor HTTP simulado. */
    private MockRestServiceServer server;

    /** Reloj manual de Caffeine, expresado en nanosegundos. */
    private AtomicLong clock;

    /** Cliente bajo prueba. */
    private HttpInventoryClient client;

    /** Target solicitado al puerto de identidad técnica. */
    private AtomicReference<TechnicalTokenTarget> requestedTarget;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = snakeNamingBuilder();
        server = MockRestServiceServer.bindTo(builder).build();
        clock = new AtomicLong();
        requestedTarget = new AtomicReference<>();
        InventoryProperties properties = new InventoryProperties(
                BASE_URL, LIVES_PATH, SUMMARY_PATH, TEST_TIMEOUT, TEST_TTL, 100, RETENTION, AUDIENCE, SCOPE);
        client = new HttpInventoryClient(builder, properties, target -> {
            requestedTarget.set(target);
            return TOKEN;
        }, clock::get);
    }

    @Test
    @DisplayName("Accounting informa 2 actuales y 1 reservada: queda 1 vida libre")
    void mapsAvailabilityAndComputesOneFreeLife() {
        expectSuccess(livesBody(2, 1));

        StudentLives lives = client.fetchLives(COURSE_ID, STUDENT_ID);

        server.verify();
        assertThat(lives.currentLives()).isEqualTo(2);
        assertThat(lives.reservedLives()).isEqualTo(1);
        assertThat(lives.freeLives()).isEqualTo(1);
        assertThat(lives.hasLives()).isTrue();
        assertThat(requestedTarget.get()).isEqualTo(new TechnicalTokenTarget(AUDIENCE, SCOPE));
    }

    @Test
    @DisplayName("Accounting informa 1 actual y 1 reservada: no queda una vida libre")
    void mapsAvailabilityWithoutFreeLives() {
        expectSuccess(livesBody(1, 1));

        StudentLives lives = client.fetchLives(COURSE_ID, STUDENT_ID);

        assertThat(lives.freeLives()).isZero();
        assertThat(lives.hasLives()).isFalse();
    }

    @Test
    @DisplayName("Una entrada vigente evita otra llamada aunque Accounting no esté disponible")
    void validCacheServesTheKnownAvailability() {
        expectSuccess(livesBody(2, 1));
        StudentLives first = client.fetchLives(COURSE_ID, STUDENT_ID);

        StudentLives cached = client.fetchLives(COURSE_ID, STUDENT_ID);

        server.verify();
        assertThat(cached).isEqualTo(first);
    }

    @Test
    @DisplayName("Accounting caches are isolated by organization")
    void availabilityCacheIsScopedByOrganization() {
        UUID otherOrganization = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
        String otherOrganizationUrl = BASE_URL + "/api/accounting/courses/" + COURSE_ID
                + "/accounts/" + STUDENT_ID + "/lives-availability?organization_id=" + otherOrganization;
        expectSuccess(livesBody(2, 0));
        server.expect(once(), requestTo(otherOrganizationUrl))
                .andRespond(withSuccess(livesBody(1, 0), MediaType.APPLICATION_JSON));

        StudentLives first = client.fetchLives(COURSE_ID, STUDENT_ID);
        StudentLives other = OrganizationContext.withOrganization(otherOrganization,
                () -> client.fetchLives(COURSE_ID, STUDENT_ID));

        server.verify();
        assertThat(first.currentLives()).isEqualTo(2);
        assertThat(other.currentLives()).isEqualTo(1);
    }

    @Test
    @DisplayName("invalidateLives descarta la entrada: la próxima lectura vuelve a llamar a Accounting")
    void invalidateLivesForcesAFreshRead() {
        expectSuccess(livesBody(1, 0));
        expectSuccess(livesBody(0, 0));

        client.fetchLives(COURSE_ID, STUDENT_ID);
        client.fetchLives(COURSE_ID, STUDENT_ID);

        client.invalidateLives(COURSE_ID, STUDENT_ID);
        StudentLives refreshed = client.fetchLives(COURSE_ID, STUDENT_ID);

        server.verify();
        assertThat(refreshed.hasLives()).isFalse();
    }

    @Test
    @DisplayName("Sin caché, un 5xx de Accounting se propaga como dependencia no disponible")
    void serverErrorWithoutCacheFailsExplicitly() {
        server.expect(once(), requestTo(LIVES_URL)).andRespond(withServerError());

        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> client.fetchLives(COURSE_ID, STUDENT_ID));

        server.verify();
    }

    @Test
    @DisplayName("Un 404 ACCOUNT_NOT_FOUND no es una caída: se informa como cuenta ausente, no como indisponibilidad")
    void accountNotFoundIsNotAnOutage() {
        server.expect(once(), requestTo(LIVES_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body("{\"error\":\"ACCOUNT_NOT_FOUND\"}"));

        assertThatExceptionOfType(InventoryAccountNotFoundException.class)
                .isThrownBy(() -> client.fetchLives(COURSE_ID, STUDENT_ID));

        server.verify();
    }

    @Test
    @DisplayName("#197: un 404 sin ACCOUNT_NOT_FOUND no es cuenta ausente ni caída: consulta rechazada")
    void a404WithoutTheAccountCodeIsARejectedRequest() {
        server.expect(once(), requestTo(LIVES_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body("{\"error\":\"ROUTE_NOT_FOUND\"}"));

        assertThatExceptionOfType(InventoryRequestRejectedException.class)
                .isThrownBy(() -> client.fetchLives(COURSE_ID, STUDENT_ID))
                .satisfies(error -> assertThat(error.getDetailMessageCode()).isEqualTo(REQUEST_REJECTED));

        server.verify();
    }

    @Test
    @DisplayName("#197: un 404 sin cuerpo tampoco se asume cuenta ausente ni caída")
    void a404WithoutABodyIsARejectedRequest() {
        server.expect(once(), requestTo(LIVES_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatExceptionOfType(InventoryRequestRejectedException.class)
                .isThrownBy(() -> client.fetchLives(COURSE_ID, STUDENT_ID))
                .satisfies(error -> assertThat(error.getDetailMessageCode()).isEqualTo(REQUEST_REJECTED));

        server.verify();
    }

    @Test
    @DisplayName("#197: un 403 ACCESS_FORBIDDEN es un rechazo del peer: 502 con type propio, no 503 ni 500")
    void forbiddenIsAnAccessRejectionReportedAsBadGateway() {
        server.expect(once(), requestTo(SUMMARY_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"ACCESS_FORBIDDEN\",\"message\":\"Falta el scope\","
                        + "\"path\":\"/equip-summary\",\"request_id\":\"req-403\"}"));

        assertThatExceptionOfType(InventoryRequestRejectedException.class)
                .isThrownBy(() -> client.fetchEquipSummary(COURSE_ID, STUDENT_ID))
                .satisfies(error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(error.getBody().getType()).isEqualTo(InventoryRequestRejectedException.TYPE);
                    assertThat(error.getDetailMessageCode()).isEqualTo(ACCESS_REJECTED);
                    assertThat(error.getDetailMessageArguments()).isNullOrEmpty();
                });

        server.verify();
    }

    @Test
    @DisplayName("#197: un 401 UNAUTHENTICATED también es un problema de credenciales de la llamada")
    void unauthenticatedIsAnAccessRejection() {
        server.expect(once(), requestTo(LIVES_URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"UNAUTHENTICATED\",\"request_id\":\"req-401\"}"));

        assertThatExceptionOfType(InventoryRequestRejectedException.class)
                .isThrownBy(() -> client.fetchLives(COURSE_ID, STUDENT_ID))
                .satisfies(error -> assertThat(error.getDetailMessageCode()).isEqualTo(ACCESS_REJECTED));

        server.verify();
    }

    @Test
    @DisplayName("#197: un 400 INVALID_QUERY o un 409 son consultas rechazadas, no indisponibilidad")
    void otherClientErrorsAreRejectedRequests() {
        server.expect(once(), requestTo(SUMMARY_URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"INVALID_QUERY\",\"request_id\":\"req-400\"}"));
        server.expect(once(), requestTo(LIVES_URL)).andRespond(withStatus(HttpStatus.CONFLICT));

        assertThatExceptionOfType(InventoryRequestRejectedException.class)
                .isThrownBy(() -> client.fetchEquipSummary(COURSE_ID, STUDENT_ID))
                .satisfies(error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(error.getDetailMessageCode()).isEqualTo(REQUEST_REJECTED);
                });
        assertThatExceptionOfType(InventoryRequestRejectedException.class)
                .isThrownBy(() -> client.fetchLives(COURSE_ID, STUDENT_ID));

        server.verify();
    }

    @Test
    @DisplayName("#197: una consulta rechazada no se cachea: la siguiente vuelve a Accounting")
    void aRejectedRequestIsNotCached() {
        server.expect(once(), requestTo(LIVES_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        expectSuccess(livesBody(3, 0));

        assertThatExceptionOfType(InventoryRequestRejectedException.class)
                .isThrownBy(() -> client.fetchLives(COURSE_ID, STUDENT_ID));

        assertThat(client.fetchLives(COURSE_ID, STUDENT_ID).hasLives()).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("#197: un 429 o un 408 son transitorios: siguen siendo indisponibilidad")
    void transientClientErrorsAreStillAnOutage() {
        server.expect(once(), requestTo(LIVES_URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(once(), requestTo(SUMMARY_URL)).andRespond(withStatus(HttpStatus.REQUEST_TIMEOUT));

        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> client.fetchLives(COURSE_ID, STUDENT_ID));
        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> client.fetchEquipSummary(COURSE_ID, STUDENT_ID));

        server.verify();
    }

    @Test
    @DisplayName("#197: un 503 del Gateway sí es indisponibilidad")
    void gatewayUnavailableIsAnOutage() {
        server.expect(once(), requestTo(SUMMARY_URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> client.fetchEquipSummary(COURSE_ID, STUDENT_ID));

        server.verify();
    }

    @Test
    @DisplayName("T-35.1: el 404 de equip-summary con el código también se informa como cuenta ausente")
    void accountNotFoundOnTheSummaryIsNotAnOutage() {
        server.expect(once(), requestTo(SUMMARY_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body("{\"code\":\"ACCOUNT_NOT_FOUND\"}"));

        assertThatExceptionOfType(InventoryAccountNotFoundException.class)
                .isThrownBy(() -> client.fetchEquipSummary(COURSE_ID, STUDENT_ID));

        server.verify();
    }

    @Test
    @DisplayName("Una entrada vencida no se usa si Accounting está caído")
    void expiredCacheAndServerErrorFailsExplicitly() {
        expectSuccess(livesBody(3, 0));
        server.expect(once(), requestTo(LIVES_URL)).andRespond(withServerError());
        client.fetchLives(COURSE_ID, STUDENT_ID);
        clock.addAndGet(TEST_TTL.plusSeconds(1).toNanos());

        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> client.fetchLives(COURSE_ID, STUDENT_ID));

        server.verify();
    }

    @Test
    @DisplayName("Un timeout se propaga como dependencia no disponible")
    void timeoutFailsExplicitly() {
        server.expect(once(), requestTo(LIVES_URL)).andRespond(request -> {
            throw new ResourceAccessException("timeout", new SocketTimeoutException("simulated"));
        });

        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> client.fetchLives(COURSE_ID, STUDENT_ID));

        server.verify();
    }

    @Test
    @DisplayName("Una respuesta incompleta no se interpreta como cero vidas")
    void incompleteResponseDoesNotBecomeNoLives() {
        expectSuccess("""
                {"reserved_lives":0}
                """);

        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> client.fetchLives(COURSE_ID, STUDENT_ID));
    }

    @Test
    @DisplayName("Sin token técnico no se llama al Gateway y la dependencia queda no disponible")
    void unavailableTechnicalTokenFailsBeforeHttp() {
        RestClient.Builder builder = snakeNamingBuilder();
        MockRestServiceServer tokenServer = MockRestServiceServer.bindTo(builder).build();
        TechnicalTokenProvider unavailable = target -> {
            throw new TechnicalTokenUnavailableException("not configured");
        };
        InventoryProperties properties = new InventoryProperties(
                BASE_URL, LIVES_PATH, SUMMARY_PATH, TEST_TIMEOUT, TEST_TTL, 100, RETENTION, AUDIENCE, SCOPE);
        HttpInventoryClient clientWithoutToken = new HttpInventoryClient(builder, properties, unavailable, clock::get);

        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> clientWithoutToken.fetchLives(COURSE_ID, STUDENT_ID));

        tokenServer.verify();
    }

    @Test
    @DisplayName("T-35.1: equip-summary se traduce con efecto, estado y condición de cada ítem")
    void mapsEquipSummary() {
        expectSummary(SUMMARY_BODY);

        EquipSummary summary = client.fetchEquipSummary(COURSE_ID, STUDENT_ID);

        server.verify();
        assertThat(summary.currentLives()).isEqualTo(3);
        assertThat(summary.freeLives()).isEqualTo(2);
        assertThat(summary.availableBalance()).isEqualByComparingTo("850");
        assertThat(summary.retrievedAt()).isNotNull();
        assertThat(summary.items()).hasSize(2);
        InventoryItem shield = summary.items().get(0);
        assertThat(shield.itemEffect()).isEqualTo("LIFE_PROTECTION");
        assertThat(shield.status()).isEqualTo("EQUIPPED");
        assertThat(shield.applicableChallengeScope()).isEqualTo("ALL");
        assertThat(shield.remainingUses()).isEqualTo(2);
    }

    @Test
    @DisplayName("T-35.1: un resumen vigente en caché evita otra llamada a Accounting")
    void validSummaryCacheAvoidsSecondCall() {
        expectSummary(SUMMARY_BODY);
        EquipSummary first = client.fetchEquipSummary(COURSE_ID, STUDENT_ID);

        EquipSummary cached = client.fetchEquipSummary(COURSE_ID, STUDENT_ID);

        server.verify();
        assertThat(cached).isEqualTo(first);
    }

    @Test
    @DisplayName("#1504: el equipo anterior dura solo el TTL y luego se lee el cambio de Accounting")
    void equipmentChangeBecomesVisibleWhenSummaryTtlExpires() {
        expectSummary(SUMMARY_BODY);
        expectSummary(SUMMARY_BODY.replace("\"status\":\"EQUIPPED\"", "\"status\":\"AVAILABLE\""));
        EquipSummary first = client.fetchEquipSummary(COURSE_ID, STUDENT_ID);
        clock.addAndGet(TEST_TTL.minusNanos(1).toNanos());

        EquipSummary beforeExpiry = client.fetchEquipSummary(COURSE_ID, STUDENT_ID);
        assertThat(beforeExpiry).isEqualTo(first);
        assertThat(beforeExpiry.items().get(0).status()).isEqualTo("EQUIPPED");
        clock.incrementAndGet();

        EquipSummary afterExpiry = client.fetchEquipSummary(COURSE_ID, STUDENT_ID);
        assertThat(afterExpiry.items().get(0).status()).isEqualTo("AVAILABLE");
        assertThat(afterExpiry.items().get(0).itemInstanceId()).isEqualTo(first.items().get(0).itemInstanceId());
        server.verify();
    }

    @Test
    @DisplayName("T-35.1: vencida la caché corta, el resumen se vuelve a pedir")
    void expiredSummaryCacheRequestsAgain() {
        expectSummary(SUMMARY_BODY);
        server.expect(once(), requestTo(SUMMARY_URL)).andRespond(withServerError());
        client.fetchEquipSummary(COURSE_ID, STUDENT_ID);
        clock.addAndGet(TEST_TTL.plusSeconds(1).toNanos());

        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> client.fetchEquipSummary(COURSE_ID, STUDENT_ID));

        server.verify();
    }

    @Test
    @DisplayName("T-35.1: un ítem sin estado no se muestra inventado: el resumen es inválido")
    void itemWithoutStatusIsInvalid() {
        expectSummary("""
                {"current_lives":1,"reserved_lives":0,"available_balance":10,"items":[
                  {"item_instance_id":"3fa85f64-5717-4562-b3fc-2c963f66afa6","max_charges":1,"remaining_uses":1}
                ]}
                """);

        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> client.fetchEquipSummary(COURSE_ID, STUDENT_ID));
    }

    @Test
    @DisplayName("T-35.1: un ítem con un solo contador no se muestra inventado: el resumen es inválido")
    void itemWithOnlyOneCounterIsInvalid() {
        expectSummary("""
                {"current_lives":1,"reserved_lives":0,"available_balance":10,"items":[
                  {"item_instance_id":"3fa85f64-5717-4562-b3fc-2c963f66afa6","status":"EQUIPPED",
                   "max_charges":null,"remaining_uses":1}
                ]}
                """);

        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> client.fetchEquipSummary(COURSE_ID, STUDENT_ID));
    }

    @Test
    @DisplayName("#432: un ítem por tiempo (cargas nulas) se lee con su vencimiento sin invalidar el resumen")
    void timeBasedItemsAreRead() {
        expectSummary("""
                {"current_lives":1,"reserved_lives":0,"available_balance":10,"items":[
                  {"item_instance_id":"3fa85f64-5717-4562-b3fc-2c963f66afa6","catalog_item_id":"SHIELD-001",
                   "item_name":"Escudo x2","item_type":"SHIELD","item_effect":"LIFE_PROTECTION",
                   "applicable_challenge_scope":"ALL","status":"EQUIPPED","max_charges":2,"remaining_uses":2,
                   "expires_at":null,"duration_minutes":null,"equipped_row":1},
                  {"item_instance_id":"8b1e2c4a-1234-4a1b-9c3d-abcdef123456","catalog_item_id":"BOOST-TTL-60",
                   "item_name":"Doble XP 1 h","item_type":"BOOST","item_effect":"SCORE_MULTIPLIER",
                   "applicable_challenge_scope":"ALL","status":"EQUIPPED","max_charges":null,
                   "remaining_uses":null,"expires_at":"2026-11-07T15:00:00Z","duration_minutes":60,
                   "equipped_row":2},
                  {"item_instance_id":"5c9d3e21-0000-4a1b-9c3d-abcdef654321","catalog_item_id":"BOOST-TTL-60",
                   "item_name":"Doble XP 1 h","item_type":"BOOST","item_effect":"SCORE_MULTIPLIER",
                   "applicable_challenge_scope":"ALL","status":"CONSUMED","max_charges":null,
                   "remaining_uses":null}
                ]}
                """);

        EquipSummary summary = client.fetchEquipSummary(COURSE_ID, STUDENT_ID);

        server.verify();
        assertThat(summary.items()).hasSize(3);
        InventoryItem shield = summary.items().get(0);
        assertThat(shield.maxCharges()).isEqualTo(2);
        assertThat(shield.expiresAt()).isNull();
        assertThat(shield.durationMinutes()).isNull();
        InventoryItem activeBoost = summary.items().get(1);
        assertThat(activeBoost.maxCharges()).isNull();
        assertThat(activeBoost.remainingUses()).isNull();
        assertThat(activeBoost.expiresAt()).isEqualTo(Instant.parse("2026-11-07T15:00:00Z"));
        assertThat(activeBoost.durationMinutes()).isEqualTo(60);
        InventoryItem expiredBoost = summary.items().get(2);
        assertThat(expiredBoost.status()).isEqualTo("CONSUMED");
        assertThat(expiredBoost.maxCharges()).isNull();
        assertThat(expiredBoost.expiresAt()).isNull();
    }

    @Test
    @DisplayName("#432: un expires_at sin zona se lee como UTC y uno ilegible no tira el resumen")
    void expiryIsReadWithoutDroppingTheSummary() {
        expectSummary("""
                {"current_lives":1,"reserved_lives":0,"available_balance":10,"items":[
                  {"item_instance_id":"3fa85f64-5717-4562-b3fc-2c963f66afa6","status":"EQUIPPED",
                   "max_charges":null,"remaining_uses":null,"expires_at":"2026-11-07T12:00:00-03:00"},
                  {"item_instance_id":"8b1e2c4a-1234-4a1b-9c3d-abcdef123456","status":"EQUIPPED",
                   "max_charges":null,"remaining_uses":null,"expires_at":"2026-11-07T15:00:00"},
                  {"item_instance_id":"5c9d3e21-0000-4a1b-9c3d-abcdef654321","status":"EQUIPPED",
                   "max_charges":null,"remaining_uses":null,"expires_at":"mañana"}
                ]}
                """);

        EquipSummary summary = client.fetchEquipSummary(COURSE_ID, STUDENT_ID);

        server.verify();
        Instant expected = Instant.parse("2026-11-07T15:00:00Z");
        assertThat(summary.items()).hasSize(3);
        assertThat(summary.items().get(0).expiresAt()).isEqualTo(expected);
        assertThat(summary.items().get(1).expiresAt()).isEqualTo(expected);
        assertThat(summary.items().get(2).expiresAt()).isNull();
        assertThat(summary.items().get(2).status()).isEqualTo("EQUIPPED");
    }

    @Test
    @DisplayName("T-35.1: un resumen sin saldo es inválido")
    void summaryWithoutBalanceIsInvalid() {
        expectSummary("""
                {"current_lives":1,"reserved_lives":0,"items":[]}
                """);

        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> client.fetchEquipSummary(COURSE_ID, STUDENT_ID));
    }

    @Test
    @DisplayName("El wire snake_case de Accounting se enlaza aunque un mapper use snake_case")
    void snakeWireBindsUnderProductionSnakeNaming() {
        RestClient.Builder snakeBuilder = snakeNamingBuilder();
        MockRestServiceServer snakeServer = MockRestServiceServer.bindTo(snakeBuilder).build();
        InventoryProperties properties = new InventoryProperties(
                BASE_URL, LIVES_PATH, SUMMARY_PATH, TEST_TIMEOUT, TEST_TTL, 100, RETENTION, AUDIENCE, SCOPE);
        HttpInventoryClient snakeClient = new HttpInventoryClient(snakeBuilder, properties, target -> TOKEN, clock::get);
        snakeServer.expect(once(), requestTo(SUMMARY_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(SUMMARY_BODY, MediaType.APPLICATION_JSON));

        EquipSummary summary = snakeClient.fetchEquipSummary(COURSE_ID, STUDENT_ID);

        snakeServer.verify();
        assertThat(summary.currentLives()).isEqualTo(3);
        assertThat(summary.reservedLives()).isEqualTo(1);
        assertThat(summary.availableBalance()).isEqualByComparingTo("850");
        assertThat(summary.items()).hasSize(2);
        assertThat(summary.items().get(0).itemName()).isEqualTo("Escudo x2");
        assertThat(summary.items().get(1).remainingUses()).isZero();
    }

    /**
     * Builder con un mapper SNAKE_CASE, como el de producción: los nombres del wire
     * de Accounting se fijan con {@code @JsonProperty}, sin estrategia global.
     * @return builder con mapper snake_case
     */
    private static RestClient.Builder snakeNamingBuilder() {
        JsonMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        return RestClient.builder()
                .messageConverters(List.of(new JacksonJsonHttpMessageConverter(mapper)));
    }

    /**
     * Espera la llamada a equip-summary con Bearer y responde JSON.
     * @param body response de Accounting
     */
    private void expectSummary(String body) {
        server.expect(once(), requestTo(SUMMARY_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    /**
     * Cuerpo mínimo y realista de lives-availability con las vidas pedidas.
     * El Gate lee {@code current_lives} y {@code reserved_lives} de esta respuesta.
     * @param currentLives vidas actuales
     * @param reservedLives vidas reservadas
     * @return JSON del endpoint liviano
     */
    private static String livesBody(int currentLives, int reservedLives) {
        return "{\"current_lives\":" + currentLives + ",\"reserved_lives\":" + reservedLives + "}";
    }

    /**
     * Espera la llamada a lives-availability con Bearer y responde JSON.
     * @param body response de Accounting
     */
    private void expectSuccess(String body) {
        server.expect(once(), requestTo(LIVES_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }
}
