package com.utn.tpi.roadmap.clients.inventory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenTarget;
import com.utn.tpi.roadmap.support.BoundTestOrganization;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * T-16.4, mitad local: contrato de los payloads de Accounting v1.
 *
 * <p>Los payloads viven en archivos JSON versionados bajo
 * {@code src/test/resources/fixtures/accounting} en lugar de literales dentro del
 * código, para que un cambio de formato de Accounting se revise como un cambio de
 * datos y quede documentado el contrato que consume Roadmap.
 *
 * <p>Cada fixture se entrega al {@link HttpInventoryClient} real por su servidor HTTP
 * simulado, así que el test atraviesa el mismo camino de deserialización y la misma
 * validación que usa producción. La mitad e2e de T-16.4, que necesita el entorno
 * integrado y las respuestas de P-12, no se cubre aquí.
 */
@ExtendWith(BoundTestOrganization.class)
class AccountingPayloadContractTest {

    /** URL configurable del Gateway. */
    private static final String BASE_URL = "http://gateway";

    /** Path §3.1 (lives-availability): endpoint liviano que consume el Gate. */
    private static final String LIVES_PATH =
            "/api/accounting/courses/{courseId}/accounts/{studentId}/lives-availability";

    /** Path de equip-summary (acta v1 §3.7), que consume la pantalla de inventario. */
    private static final String SUMMARY_PATH =
            "/api/accounting/courses/{courseId}/accounts/{studentId}/equip-summary";

    /** Retención del último dato conocido; el cliente no la usa. */
    private static final Duration RETENTION = Duration.ofHours(24);

    /** TTL técnico elegido solo para no depender del reloj real. */
    private static final Duration TEST_TTL = Duration.ofSeconds(30);

    /** Timeout de conexión y lectura; el cliente no lo usa en estos tests. */
    private static final Duration TEST_TIMEOUT = Duration.ofSeconds(2);

    /** Token opaco de prueba; no representa credenciales reales. */
    private static final String TOKEN = "technical-token";

    /** Audience ficticia, pendiente de P-12. */
    private static final String AUDIENCE = "accounting-test-audience";

    /** Scope ficticio, pendiente de P-12. */
    private static final String SCOPE = "accounting-test-scope";

    /** Carpeta de fixtures contractuales. */
    private static final String FIXTURES = "/fixtures/accounting/";

    /** Curso del escenario. */
    private static final UUID COURSE_ID = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");

    /** Alumno del escenario. */
    private static final UUID STUDENT_ID = UUID.fromString("8b1e2c4a-1234-4a1b-9c3d-abcdef123456");

    /** Endpoint liviano de vidas; el Gate lee las vidas de aquí (§3.1). */
    private static final String LIVES_URL = BASE_URL + "/api/accounting/courses/" + COURSE_ID
            + "/accounts/" + STUDENT_ID + "/lives-availability?organization_id=" + TestOrganization.ID;

    /** Endpoint de resumen expandido; la pantalla de inventario lee de aquí (§3.7). */
    private static final String SUMMARY_URL = BASE_URL + "/api/accounting/courses/" + COURSE_ID
            + "/accounts/" + STUDENT_ID + "/equip-summary?organization_id=" + TestOrganization.ID;

    /** Campos exactos de una respuesta de lives-availability (acta v1 §3.1). */
    private static final Set<String> LIVES_FIELDS = Set.of("current_lives", "reserved_lives");

    /** Campos exactos de una respuesta de equip-summary (acta v1 §3.7). */
    private static final Set<String> SUMMARY_FIELDS =
            Set.of("current_lives", "reserved_lives", "available_balance", "items");

    /** Campos exactos de un ítem de equip-summary (acta v1 §3.7). */
    private static final Set<String> ITEM_FIELDS = Set.of("item_instance_id", "catalog_item_id", "item_name",
            "item_type", "item_effect", "applicable_challenge_scope", "status", "max_charges", "remaining_uses");

    /**
     * Campos de un ítem cuando Accounting incluye los ítems por tiempo
     * (tpi-roadmap#432): suma el vencimiento y la fila de equipo, que Roadmap ignora.
     */
    private static final Set<String> TIME_AWARE_ITEM_FIELDS = Set.of("item_instance_id", "catalog_item_id",
            "item_name", "item_type", "item_effect", "applicable_challenge_scope", "status", "max_charges",
            "remaining_uses", "expires_at", "duration_minutes", "equipped_row");

    /** Lector de JSON para inspeccionar el contrato, no solo el resultado. */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /** Servidor HTTP simulado. */
    private MockRestServiceServer server;

    /** Cliente bajo prueba. */
    private HttpInventoryClient client;

    /** Target solicitado al puerto de identidad técnica. */
    private AtomicReference<TechnicalTokenTarget> requestedTarget;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        requestedTarget = new AtomicReference<>();
        InventoryProperties properties = new InventoryProperties(
                BASE_URL, LIVES_PATH, SUMMARY_PATH, TEST_TIMEOUT, TEST_TTL, 100, RETENTION, AUDIENCE, SCOPE);
        client = new HttpInventoryClient(builder, properties, target -> {
            requestedTarget.set(target);
            return TOKEN;
        });
    }

    @Test
    @DisplayName("T-16.4: lives-availability trae exactamente los campos del acta §3.1")
    void livesPayloadCarriesExactlyTheContractedFields() {
        assertThat(topLevelFields(payload("lives-availability-with-reserved.json")))
                .isEqualTo(LIVES_FIELDS);
        assertThat(topLevelFields(payload("lives-availability-no-free.json")))
                .isEqualTo(LIVES_FIELDS);
        assertThat(topLevelFields(payload("lives-availability-no-lives.json")))
                .isEqualTo(LIVES_FIELDS);
    }

    @Test
    @DisplayName("T-16.4: equip-summary y cada ítem traen exactamente los campos del acta §3.7")
    void equipSummaryPayloadCarriesExactlyTheContractedFields() {
        assertThat(topLevelFields(payload("equip-summary.json"))).isEqualTo(SUMMARY_FIELDS);
        assertThat(itemFieldSets(payload("equip-summary.json")))
                .hasSize(2)
                .allSatisfy(fields -> assertThat(fields).isEqualTo(ITEM_FIELDS));
    }

    @Test
    @DisplayName("T-16.4: 2 actuales y 1 reservada producen 1 vida libre")
    void reservedLivesProduceOneFreeLife() {
        expectLives("lives-availability-with-reserved.json");

        StudentLives lives = client.fetchLives(COURSE_ID, STUDENT_ID);

        server.verify();
        assertThat(lives.currentLives()).isEqualTo(2);
        assertThat(lives.reservedLives()).isEqualTo(1);
        assertThat(lives.freeLives()).isEqualTo(1);
        assertThat(lives.hasLives()).isTrue();
        assertThat(requestedTarget.get()).isEqualTo(new TechnicalTokenTarget(AUDIENCE, SCOPE));
    }

    @Test
    @DisplayName("T-16.4: 1 actual y 1 reservada no dejan ninguna vida libre")
    void reservedLivesWithoutFreeLives() {
        expectLives("lives-availability-no-free.json");

        StudentLives lives = client.fetchLives(COURSE_ID, STUDENT_ID);

        assertThat(lives.freeLives()).isZero();
        assertThat(lives.hasLives()).isFalse();
    }

    @Test
    @DisplayName("T-16.4: 0 vidas es una respuesta válida y se lee como cero, no como falla")
    void noLivesIsAValidContractAnswer() {
        expectLives("lives-availability-no-lives.json");

        StudentLives lives = client.fetchLives(COURSE_ID, STUDENT_ID);

        server.verify();
        assertThat(lives.currentLives()).isZero();
        assertThat(lives.reservedLives()).isZero();
        assertThat(lives.freeLives()).isZero();
        assertThat(lives.hasLives()).isFalse();
    }

    @Test
    @DisplayName("T-16.4: una respuesta de vidas sin vidas actuales no se lee como cero vidas")
    void incompleteLivesPayloadIsRejectedInsteadOfBecomingNoLives() {
        expectLives("lives-availability-incomplete.json");

        assertThat(topLevelFields(payload("lives-availability-incomplete.json")))
                .doesNotContain("current_lives");
        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> client.fetchLives(COURSE_ID, STUDENT_ID));
    }

    @Test
    @DisplayName("T-16.4: el resumen traduce efecto, estado y condición de cada ítem")
    void equipSummaryMapsEveryFieldOfEachItem() {
        expectSummary("equip-summary.json");

        EquipSummary summary = client.fetchEquipSummary(COURSE_ID, STUDENT_ID);

        server.verify();
        assertThat(summary.currentLives()).isEqualTo(3);
        assertThat(summary.reservedLives()).isEqualTo(1);
        assertThat(summary.freeLives()).isEqualTo(2);
        assertThat(summary.availableBalance()).isEqualByComparingTo("850.00");
        assertThat(summary.retrievedAt()).isNotNull();
        assertThat(summary.items()).hasSize(2);

        InventoryItem shield = summary.items().get(0);
        assertThat(shield.itemInstanceId())
                .isEqualTo(UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6"));
        assertThat(shield.catalogItemId()).isEqualTo("SHIELD-001");
        assertThat(shield.itemName()).isEqualTo("Escudo x2");
        assertThat(shield.itemType()).isEqualTo("SHIELD");
        assertThat(shield.itemEffect()).isEqualTo("LIFE_PROTECTION");
        assertThat(shield.applicableChallengeScope()).isEqualTo("ALL");
        assertThat(shield.status()).isEqualTo("EQUIPPED");
        assertThat(shield.maxCharges()).isEqualTo(2);
        assertThat(shield.remainingUses()).isEqualTo(2);

        InventoryItem boost = summary.items().get(1);
        assertThat(boost.catalogItemId()).isEqualTo("BOOST-007");
        assertThat(boost.itemEffect()).isEqualTo("SCORE_MULTIPLIER");
        assertThat(boost.applicableChallengeScope()).isEqualTo("PRACTICAL_ONLY");
        assertThat(boost.status()).isEqualTo("CONSUMED");
        assertThat(boost.maxCharges()).isEqualTo(1);
        assertThat(boost.remainingUses()).isZero();
    }

    @Test
    @DisplayName("#432: el resumen con un ítem por tiempo se lee entero, con cargas nulas y vencimiento")
    void equipSummaryWithTimeBasedItemIsRead() {
        assertThat(itemFieldSets(payload("equip-summary-with-time-item.json")))
                .hasSize(2)
                .allSatisfy(fields -> assertThat(fields).isEqualTo(TIME_AWARE_ITEM_FIELDS));
        expectSummary("equip-summary-with-time-item.json");

        EquipSummary summary = client.fetchEquipSummary(COURSE_ID, STUDENT_ID);

        server.verify();
        assertThat(summary.items()).hasSize(2);
        InventoryItem shield = summary.items().get(0);
        assertThat(shield.maxCharges()).isEqualTo(2);
        assertThat(shield.remainingUses()).isEqualTo(2);
        assertThat(shield.expiresAt()).isNull();
        assertThat(shield.durationMinutes()).isNull();
        InventoryItem boost = summary.items().get(1);
        assertThat(boost.maxCharges()).isNull();
        assertThat(boost.remainingUses()).isNull();
        assertThat(boost.expiresAt()).isEqualTo(Instant.parse("2026-11-07T15:00:00Z"));
        assertThat(boost.durationMinutes()).isEqualTo(60);
    }

    @Test
    @DisplayName("T-16.4: un alumno sin ítems tiene un inventario vacío válido, no un 503")
    void emptyItemsListIsAValidContractAnswer() {
        expectSummary("equip-summary-without-items.json");

        EquipSummary summary = client.fetchEquipSummary(COURSE_ID, STUDENT_ID);

        server.verify();
        assertThat(summary.items()).isEmpty();
        assertThat(summary.availableBalance()).isEqualByComparingTo("250.50");
        assertThat(summary.freeLives()).isEqualTo(1);
    }

    @Test
    @DisplayName("T-16.4: un resumen sin saldo no se completa con cero")
    void summaryWithoutBalanceIsRejected() {
        expectSummary("equip-summary-without-balance.json");

        assertThat(topLevelFields(payload("equip-summary-without-balance.json")))
                .isEqualTo(Set.of("current_lives", "reserved_lives", "items"));
        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> client.fetchEquipSummary(COURSE_ID, STUDENT_ID));
    }

    @Test
    @DisplayName("T-16.4: un ítem sin estado no se muestra inventando uno")
    void itemWithoutStatusIsRejected() {
        expectSummary("equip-summary-item-without-status.json");

        assertThat(itemFieldSets(payload("equip-summary-item-without-status.json")))
                .singleElement()
                .isEqualTo(ITEM_FIELDS.stream()
                        .filter(field -> !"status".equals(field))
                        .collect(Collectors.toUnmodifiableSet()));
        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> client.fetchEquipSummary(COURSE_ID, STUDENT_ID));
    }

    /**
     * Entrega un fixture de lives-availability que el Gate usa para leer las vidas.
     * @param name archivo dentro de la carpeta de fixtures
     */
    private void expectLives(String name) {
        server.expect(once(), requestTo(LIVES_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(withSuccess(payload(name), MediaType.APPLICATION_JSON));
    }

    /**
     * Entrega un fixture de equip-summary con el contrato HTTP esperado.
     * @param name archivo dentro de la carpeta de fixtures
     */
    private void expectSummary(String name) {
        server.expect(once(), requestTo(SUMMARY_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(withSuccess(payload(name), MediaType.APPLICATION_JSON));
    }

    /**
     * Lee un fixture contractual desde el classpath.
     * <p>Se descarta una posible marca de orden de bytes al inicio: las
     * herramientas de edición de Windows suelen agregarla y Jackson no la
     * acepta como inicio de un documento JSON.
     * @param name archivo dentro de la carpeta de fixtures
     * @return cuerpo del fixture
     */
    private static String payload(String name) {
        try (InputStream stream = AccountingPayloadContractTest.class.getResourceAsStream(FIXTURES + name)) {
            assertThat(stream).as("fixture contractual ausente: " + name).isNotNull();
            String body = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            return body.startsWith("\uFEFF") ? body.substring(1) : body;
        } catch (IOException exception) {
            throw new IllegalStateException("No se pudo leer el fixture " + name, exception);
        }
    }

    /**
     * Lee los campos de primer nivel de un fixture, para comprobar que el
     * contrato no trae ni omite nombres.
     * @param json cuerpo del fixture
     * @return nombres de los campos de primer nivel
     */
    private static Set<String> topLevelFields(String json) {
        return fieldNames(readTree(json));
    }

    /**
     * Lee los campos de cada ítem de un resumen, para comprobar que cada línea
     * trae el contrato completo de §3.7.
     * @param json cuerpo del fixture de equip-summary
     * @return un conjunto de campos por ítem, en el orden del payload
     */
    private static List<Set<String>> itemFieldSets(String json) {
        JsonNode items = readTree(json).get("items");
        assertThat(items).as("el fixture de equip-summary debe traer items").isNotNull();
        List<Set<String>> result = new ArrayList<>();
        for (JsonNode item : items) {
            result.add(fieldNames(item));
        }
        return result;
    }

    /**
     * Nombres de los campos de un nodo JSON.
     * @param node nodo ya leído
     * @return nombres de sus campos, en el orden del payload
     */
    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new LinkedHashSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    /**
     * Interpreta un fixture como JSON, fallando si el fixture está roto.
     * @param json cuerpo del fixture
     * @return nodo raíz
     */
    private static JsonNode readTree(String json) {
        try {
            return OBJECT_MAPPER.readTree(json);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("El fixture contractual no es JSON válido", exception);
        }
    }
}
