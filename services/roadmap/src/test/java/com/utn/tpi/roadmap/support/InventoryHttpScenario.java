package com.utn.tpi.roadmap.support;

import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.inventory.EquipSummary;
import com.utn.tpi.roadmap.clients.inventory.HttpInventoryClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryItem;
import com.utn.tpi.roadmap.clients.inventory.InventoryProperties;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Accounting guionado por HTTP para BDD (T-09.5, HU-40/HU-16): los pasos
 * programan vidas, saldo e ítems por escenario, pero quien responde es el
 * {@link HttpInventoryClient} real contra un servidor simulado. Así el
 * mapeo del wire, la validación y la degradación quedan bajo prueba y no
 * hay ningún doble del puerto.
 *
 * <p>Sin caché por defecto (los tests del Gate de T-31.4 usan el constructor
 * con caché y reloj propios): el TTL es cero para que un cambio de Accounting entre dos
 * lecturas del mismo escenario se vea en la segunda (un cliente con caché
 * ocultaría el EquipSummary nuevo detrás del vigente).
 */
public final class InventoryHttpScenario {

    /** Vidas actuales del escenario. */
    private final AtomicInteger currentLives = new AtomicInteger(2);

    /** Vidas reservadas del escenario. */
    private final AtomicInteger reservedLives = new AtomicInteger();

    /** Saldo que informa Accounting. */
    private final AtomicReference<BigDecimal> balance = new AtomicReference<>(new BigDecimal("850.00"));

    /** Ítems que informa Accounting, con el vocabulario del acta v1 §3.7. */
    private final AtomicReference<List<InventoryItem>> items = new AtomicReference<>(defaultItems());

    /** Cuando es verdadero, Accounting responde 500 a todo. */
    private final AtomicBoolean unavailable = new AtomicBoolean();

    /** Servidor simulado que programa cada escenario. */
    private final MockRestServiceServer server;

    /** Cliente real bajo prueba. */
    private final HttpInventoryClient client;

    /**
     * Arma el cliente real contra el servidor simulado, sin caché.
     * @param properties configuración externa (se heredan URLs y retención)
     */
    public InventoryHttpScenario(InventoryProperties properties) {
        this(properties, Duration.ZERO, Ticker.systemTicker());
    }

    /**
     * Arma el cliente real con caché y reloj propios, para probar la caché
     * corta que usa el Gate (HU-16 CA3, T-31.4).
     * @param properties configuración externa (se heredan URLs y retención)
     * @param cacheTtl vigencia de la caché del cliente
     * @param ticker reloj de Caffeine
     */
    public InventoryHttpScenario(InventoryProperties properties, Duration cacheTtl, Ticker ticker) {
        RestClient.Builder builder = RestClient.builder();
        this.server = MockRestServiceServer.bindTo(builder).build();
        InventoryProperties scenario = new InventoryProperties(properties.baseUrl(),
                properties.livesAvailabilityPath(), properties.equipSummaryPath(), properties.timeout(),
                cacheTtl,
                properties.maxCacheSize(), properties.lastKnownRetention(), "scenario-audience",
                "scenario-scope");
        this.client = new HttpInventoryClient(builder, scenario, target -> "scenario-token", ticker);
        reset();
        server.expect(manyTimes(), request -> {
            // Toda llamada cae acá: el despacho por endpoint lo hace el creador según el path.
        }).andRespond(request -> {
            if (unavailable.get()) {
                return withServerError().createResponse(request);
            }
            String path = request.getURI().getPath();
            String body = path.contains("equip-summary") ? summaryJson() : livesJson();
            return withSuccess(body, MediaType.APPLICATION_JSON).createResponse(request);
        });
    }

    /**
     * @return el cliente real que usan los servicios en los escenarios
     */
    public InventoryClient client() {
        return client;
    }

    /** Restablece el estado seguro por defecto antes de cada escenario. */
    public void reset() {
        currentLives.set(2);
        reservedLives.set(0);
        unavailable.set(false);
        balance.set(new BigDecimal("850.00"));
        items.set(defaultItems());
    }

    /**
     * Fija la disponibilidad informada por Accounting.
     * @param current vidas actuales
     * @param reserved vidas reservadas
     */
    public void setLives(int current, int reserved) {
        currentLives.set(current);
        reservedLives.set(reserved);
        unavailable.set(false);
    }

    /**
     * Fija un único ítem, para escenarios de una sola línea.
     * @param item ítem que informe la próxima lectura
     */
    public void setSingleItem(InventoryItem item) {
        items.set(List.of(item));
        unavailable.set(false);
    }

    /** Simula timeout/5xx sin dato vigente. */
    public void setUnavailable() {
        unavailable.set(true);
    }

    /**
     * Ítem con instancia estable, como el que informa Accounting.
     * @param catalogItemId ítem de catálogo
     * @param name nombre visible
     * @param type tipo
     * @param effect efecto
     * @param scope condición de uso
     * @param status estado
     * @param maxCharges cargas totales
     * @param remainingUses usos restantes
     * @return el ítem
     */
    public static InventoryItem item(String catalogItemId, String name, String type, String effect,
                                     String scope, String status, int maxCharges, int remainingUses) {
        UUID instance = UUID.nameUUIDFromBytes(("bdd:" + catalogItemId).getBytes(StandardCharsets.UTF_8));
        return new InventoryItem(instance, catalogItemId, name, type, effect, scope, status, maxCharges,
                remainingUses, null, null);
    }

    /**
     * Ítems por defecto: dos ítems con estados distintos para que los
     * escenarios verifiquen que la pantalla distingue equipado y consumido.
     * @return listado inicial
     */
    private static List<InventoryItem> defaultItems() {
        return List.of(
                item("SHIELD-001", "Escudo x2", "SHIELD", "LIFE_PROTECTION", "ALL", "EQUIPPED", 2, 2),
                item("BOOST-007", "Doble puntos", "BOOST", "SCORE_MULTIPLIER", "PRACTICAL_ONLY", "CONSUMED", 1, 0));
    }

    /**
     * @return disponibilidad vigente en el wire snake_case de Accounting
     */
    private String livesJson() {
        return "{\"current_lives\":" + currentLives.get()
                + ",\"reserved_lives\":" + reservedLives.get() + "}";
    }

    /**
     * @return resumen vigente en el wire snake_case de Accounting
     */
    private String summaryJson() {
        StringBuilder rendered = new StringBuilder("{\"current_lives\":").append(currentLives.get())
                .append(",\"reserved_lives\":").append(reservedLives.get())
                .append(",\"available_balance\":").append(balance.get().toPlainString())
                .append(",\"items\":[");
        boolean first = true;
        for (InventoryItem each : items.get()) {
            if (!first) {
                rendered.append(',');
            }
            first = false;
            rendered.append("{\"item_instance_id\":\"").append(each.itemInstanceId())
                    .append("\",\"catalog_item_id\":\"").append(json(each.catalogItemId()))
                    .append("\",\"item_name\":\"").append(json(each.itemName()))
                    .append("\",\"item_type\":\"").append(json(each.itemType()))
                    .append("\",\"item_effect\":\"").append(json(each.itemEffect()))
                    .append("\",\"applicable_challenge_scope\":\"").append(json(each.applicableChallengeScope()))
                    .append("\",\"status\":\"").append(json(each.status()))
                    .append("\",\"max_charges\":").append(each.maxCharges())
                    .append(",\"remaining_uses\":").append(each.remainingUses()).append('}');
        }
        return rendered.append("]}").toString();
    }

    /**
     * @param value texto del wire
     * @return texto con los escapes mínimos de JSON
     */
    private static String json(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
