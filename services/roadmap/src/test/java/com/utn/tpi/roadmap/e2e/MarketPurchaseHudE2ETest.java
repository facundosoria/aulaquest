package com.utn.tpi.roadmap.e2e;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * E2E T-40.5 (QA): un ítem comprado en el Mercado aparece en el HUD del roadmap,
 * que lee el mismo endpoint de inventario. Caja negra por Gateway real, sin
 * ningún doble. Corre con el perfil {@code -Pe2e} (tag {@code e2e}); en el
 * {@code verify} normal queda excluido por {@code surefire.excludedGroups}.
 *
 * <p>La autenticación de persona viaja en la cookie {@code fu_at} mediante el
 * harness ({@link E2EAuth} + {@link E2ERest}); nunca como {@code Authorization:
 * Bearer} (reservado a tokens de servicio, que este escenario no usa).
 *
 * <p>Contrato de entorno (variables {@code E2E_*}, con su system property
 * equivalente): {@code E2E_GATEWAY} (o {@code GATEWAY_URL}),
 * {@code E2E_STUDENT_COOKIE} o login de alumno ({@code E2E_STUDENT_EMAIL} más
 * {@code E2E_STUDENT_PASSWORD}, con {@code E2E_STUDENT_2FA_CODE} o
 * {@code E2E_MAILBOX_URL}), {@code E2E_COURSE_ID} (curso donde el alumno está
 * matriculado) y {@code E2E_MARKET_OFFER_ID} (oferta activa de ese curso con
 * stock). Si falta alguno, el escenario se salta, no falla.
 */
@Tag("e2e")
class MarketPurchaseHudE2ETest {

    /** Espera máxima de la saga compra-hold-crédito; los relays van por defecto. */
    private static final Duration SAGA_TIMEOUT = Duration.ofMinutes(5);

    /** Pausa entre sondeos del inventario. */
    private static final Duration POLL_INTERVAL = Duration.ofSeconds(5);

    /** Cliente HTTP contra el Gateway real, autenticado como alumno. */
    private E2ERest gateway;

    /** Curso-cohorte del escenario. */
    private String courseId;

    /** Oferta a comprar. */
    private long offerId;

    /** Prepara el cliente y exige el contrato mínimo de entorno. */
    @BeforeEach
    void setUp() {
        String baseUrl = E2EEnvironment.firstRequired("E2E_GATEWAY", "GATEWAY_URL");
        courseId = E2EEnvironment.required("E2E_COURSE_ID");
        offerId = Long.parseLong(E2EEnvironment.required("E2E_MARKET_OFFER_ID"));
        gateway = new E2ERest(baseUrl);
        gateway.cookie(E2EAuth.cookieFor(gateway, "STUDENT"));
    }

    @Test
    @DisplayName("T-40.5: lo comprado en el Mercado aparece en el inventario del roadmap")
    void purchasedItemShowsUpInRoadmapInventory() throws InterruptedException {
        Set<String> before = itemInstanceIds(inventory());
        String idempotencyKey = UUID.randomUUID().toString();

        E2ERest.Response purchase = gateway.post("/api/market/courses/" + courseId + "/orders",
                E2EJson.stringify(Map.of("offer_id", offerId, "idempotency_key", idempotencyKey)));
        assertThat(purchase.status()).as("compra: %s", purchase.body()).isEqualTo(202);

        JsonNode bought = pollForNewItem(before);
        assertThat(bought.path("item_name").asText()).isNotBlank();
        assertThat(bought.path("status").asText()).isEqualTo("AVAILABLE");
    }

    /** Lee el inventario del alumno por Gateway (el mismo endpoint del HUD). */
    private JsonNode inventory() {
        E2ERest.Response response = gateway.get(inventoryPath());
        assertThat(response.status()).as("inventario: %s", response.body()).isEqualTo(200);
        return E2EJson.data(E2EJson.parse(response.body()));
    }

    /**
     * @return ruta del inventario del alumno del escenario
     */
    private String inventoryPath() {
        return "/api/roadmap/courses/" + courseId + "/inventory";
    }

    /** Ids de instancia visibles ahora. */
    private Set<String> itemInstanceIds(JsonNode view) {
        Set<String> ids = new HashSet<>();
        for (JsonNode item : view.path("items")) {
            ids.add(item.path("item_instance_id").asText());
        }
        return ids;
    }

    /**
     * Sondea hasta que aparece un ítem que no estaba, o falla por timeout. Las
     * respuestas no-200 dentro del sondeo se toleran (un 503 transitorio del
     * mesh no debe voltear el escenario); solo la lectura inicial exige 200.
     *
     * <p>Limitación conocida: acepta cualquier instancia nueva con estado
     * {@code AVAILABLE}, sin ligarla a la oferta comprada — el ítem que expone
     * el inventario no trae vínculo con la compra (Roadmap desconoce
     * `offer_id`) y el `idempotency_key` solo protege la compra de este run. Si
     * otra saga acreditara la misma oferta en paralelo, el test pasaría sin
     * probar esta compra.
     */
    private JsonNode pollForNewItem(Set<String> before) throws InterruptedException {
        Instant deadline = Instant.now().plus(SAGA_TIMEOUT);
        int lastStatus = -1;
        while (Instant.now().isBefore(deadline)) {
            E2ERest.Response response = gateway.get(inventoryPath());
            if (response.status() == 200) {
                for (JsonNode item : E2EJson.data(E2EJson.parse(response.body())).path("items")) {
                    if (!before.contains(item.path("item_instance_id").asText())) {
                        return item;
                    }
                }
            } else {
                lastStatus = response.status();
            }
            Thread.sleep(POLL_INTERVAL.toMillis());
        }
        String hint = lastStatus == -1 ? "" : "; última respuesta HTTP " + lastStatus;
        fail("El ítem comprado no apareció en el inventario en " + SAGA_TIMEOUT + hint);
        throw new IllegalStateException("inaccesible");
    }
}
