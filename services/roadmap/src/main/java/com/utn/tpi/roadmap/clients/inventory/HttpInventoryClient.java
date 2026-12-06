package com.utn.tpi.roadmap.clients.inventory;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.AccountingErrors;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenTarget;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.ApiException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAccessor;
import java.util.List;
import java.util.UUID;

/**
 * Adaptador HTTP de vidas e inventario hacia Accounting.
 * Usa exclusivamente el API Gateway y conserva respuestas exitosas en
 * cachés de expiración corta por curso y alumno: una para el Gate
 * (T-03.2) y otra para la pantalla de inventario (T-35.1). El Gate lee
 * las vidas del endpoint liviano §3.1, independiente de la habilitación
 * de consultas de inventario de Accounting.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public final class HttpInventoryClient implements InventoryClient {

    /** Cliente REST configurado por Spring. */
    private final RestClient restClient;

    /** Configuración externa de Gateway, path y caché. */
    private final InventoryProperties properties;

    /** Proveedor desacoplado del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /** Audience y scope confirmados para la llamada a Accounting. */
    private final TechnicalTokenTarget tokenTarget;

    /** Disponibilidad vigente por curso y alumno. */
    private final Cache<AccountKey, StudentLives> cache;

    /** Resumen de inventario vigente por curso y alumno. */
    private final Cache<AccountKey, EquipSummary> summaryCache;

    /**
     * Crea el cliente usando el reloj del sistema.
     * @param clientBuilder constructor de RestClient
     * @param inventoryProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpInventoryClient(RestClient.Builder clientBuilder,
                               InventoryProperties inventoryProperties,
                               TechnicalTokenProvider technicalTokenProvider) {
        this(clientBuilder, inventoryProperties, technicalTokenProvider, Ticker.systemTicker());
    }

    /**
     * Crea el cliente con reloj inyectable para probar el vencimiento.
     * @param clientBuilder constructor de RestClient
     * @param inventoryProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     * @param ticker reloj de Caffeine
     */
    public HttpInventoryClient(RestClient.Builder clientBuilder,
                               InventoryProperties inventoryProperties,
                               TechnicalTokenProvider technicalTokenProvider,
                               Ticker ticker) {
        this.restClient = clientBuilder.build();
        this.properties = inventoryProperties;
        this.tokenProvider = technicalTokenProvider;
        this.tokenTarget = new TechnicalTokenTarget(
                inventoryProperties.tokenAudience(), inventoryProperties.tokenScope());
        this.cache = shortLivedCache(inventoryProperties, ticker);
        this.summaryCache = shortLivedCache(inventoryProperties, ticker);
    }

    @Override
    public StudentLives fetchLives(UUID courseId, UUID studentId) {
        UUID organizationId = OrganizationContext.requireCurrent();
        return cache.get(new AccountKey(organizationId, courseId, studentId),
                key -> requestLives(organizationId, courseId, studentId));
    }

    @Override
    public EquipSummary fetchEquipSummary(UUID courseId, UUID studentId) {
        UUID organizationId = OrganizationContext.requireCurrent();
        return summaryCache.get(new AccountKey(organizationId, courseId, studentId),
                key -> requestEquipSummary(organizationId, courseId, studentId));
    }

    @Override
    public void invalidateLives(UUID courseId, UUID studentId) {
        cache.invalidate(new AccountKey(OrganizationContext.requireCurrent(), courseId, studentId));
    }

    /**
     * Consulta Accounting por Gateway cuando no hay caché vigente.
     * Lee las vidas del endpoint liviano §3.1, que solo informa
     * {@code current_lives} y {@code reserved_lives}: el Gate no depende
     * de {@code equip-summary} ni de la habilitación de consultas de
     * inventario de Accounting.
     * @param organizationId organización propietaria de la cuenta
     * @param courseId curso consultado
     * @param studentId alumno consultado
     * @return respuesta adaptada al modelo interno
     */
    private StudentLives requestLives(UUID organizationId, UUID courseId, UUID studentId) {
        LivesAvailabilityResponse response = get(properties.livesAvailabilityPath(),
                LivesAvailabilityResponse.class, organizationId, courseId, studentId);
        if (!validLives(response)) {
            throw new InventoryUnavailableException(
                    new IllegalStateException("Accounting devolvió una disponibilidad de vidas inválida"));
        }
        return new StudentLives(courseId, studentId, response.currentLives(), response.reservedLives());
    }

    /**
     * Consulta el resumen de inventario por Gateway cuando no hay caché vigente.
     * @param organizationId organización propietaria de la cuenta
     * @param courseId curso consultado
     * @param studentId alumno consultado
     * @return resumen adaptado al modelo interno
     */
    private EquipSummary requestEquipSummary(UUID organizationId, UUID courseId, UUID studentId) {
        EquipSummaryResponse response = get(properties.equipSummaryPath(),
                EquipSummaryResponse.class, organizationId, courseId, studentId);
        if (!valid(response)) {
            throw new InventoryUnavailableException(
                    new IllegalStateException("Accounting devolvió un resumen de inventario inválido"));
        }
        List<InventoryItem> items = response.items().stream().map(ItemResponse::toItem).toList();
        return new EquipSummary(courseId, studentId, response.currentLives(), response.reservedLives(),
                response.availableBalance(), items, Instant.now());
    }

    /**
     * GET autenticado a Accounting por Gateway. La indisponibilidad
     * ({@link InventoryUnavailableException}) queda reservada para lo que sí
     * es una caída: timeout, conexión rechazada, 5xx de Accounting o del
     * Gateway. Un 4xx significa que Accounting respondió y se traduce aparte
     * en {@link #clientError}.
     * @param path path contractual con {@code {courseId}} y {@code {studentId}}
     * @param type DTO externo esperado
     * @param organizationId organization owning the requested account
     * @param courseId curso consultado
     * @param studentId alumno consultado
     * @param <T> tipo del DTO externo
     * @return cuerpo de la respuesta, posiblemente nulo
     */
    private <T> T get(String path, Class<T> type, UUID organizationId, UUID courseId, UUID studentId) {
        String accessToken = technicalToken();
        try {
            return restClient.get()
                    .uri(properties.baseUrl() + path + "?organization_id={organizationId}",
                            courseId, studentId, organizationId)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .body(type);
        } catch (HttpClientErrorException clientError) {
            throw clientError(clientError, path, courseId, studentId);
        } catch (RestClientException exception) {
            log.warn("Accounting no respondió {} para curso {} y alumno {}: {}",
                    path, courseId, studentId, exception.getMessage());
            throw new InventoryUnavailableException(exception);
        }
    }

    /**
     * Traduce un 4xx de Accounting sin presentarlo como caída. Un 404 solo es
     * un faltante de datos ({@link InventoryAccountNotFoundException}) cuando
     * el cuerpo trae {@code error} o {@code code} igual a
     * {@code ACCOUNT_NOT_FOUND}. Un 408 o un 429 son transitorios y siguen
     * siendo indisponibilidad. El resto (401, 403, 400, 409, un 404 de otro
     * origen) es una consulta rechazada: se registra en {@code ERROR} con el
     * {@code error} y el {@code request_id} del cuerpo, que es lo que permite
     * buscar el caso en los logs de Accounting.
     * @param clientError respuesta 4xx
     * @param path path contractual consultado
     * @param courseId curso consultado
     * @param studentId alumno consultado
     * @return excepción de dominio a lanzar
     */
    private static ApiException clientError(HttpClientErrorException clientError, String path,
                                            UUID courseId, UUID studentId) {
        HttpStatusCode status = clientError.getStatusCode();
        String body = clientError.getResponseBodyAsString();
        if (status.value() == HttpStatus.NOT_FOUND.value() && AccountingErrors.isAccountNotFound(body)) {
            log.warn("Accounting no reconoce la cuenta de curso {} y alumno {} en {}: {}",
                    courseId, studentId, path, AccountingErrors.truncate(body));
            return new InventoryAccountNotFoundException(courseId, studentId, clientError);
        }
        if (AccountingErrors.isTransient(status)) {
            log.warn("Accounting respondió un {} transitorio en {} para curso {} y alumno {}: {}",
                    status.value(), path, courseId, studentId, AccountingErrors.truncate(body));
            return new InventoryUnavailableException(clientError);
        }
        String errorCode = AccountingErrors.reported(AccountingErrors.errorCode(body));
        String requestId = AccountingErrors.reported(AccountingErrors.requestId(body));
        if (AccountingErrors.isAccessRejection(status)) {
            log.error("Accounting rechazó las credenciales o permisos de Roadmap en {} para curso {} y alumno {}: "
                            + "status={}, error={}, request_id={}; revisar audience y scope del token técnico",
                    path, courseId, studentId, status.value(), errorCode, requestId);
        } else {
            log.error("Accounting rechazó la consulta {} para curso {} y alumno {}: "
                            + "status={}, error={}, request_id={}, body={}",
                    path, courseId, studentId, status.value(), errorCode, requestId,
                    AccountingErrors.truncate(body));
        }
        return new InventoryRequestRejectedException(status, clientError);
    }

    /**
     * Obtiene el token sin conocer el mecanismo de emisión.
     * @return access token no vacío
     */
    private String technicalToken() {
        try {
            String token = tokenProvider.accessToken(tokenTarget);
            if (token == null || token.isBlank()) {
                throw new TechnicalTokenUnavailableException("El proveedor devolvió un token vacío");
            }
            return token;
        } catch (TechnicalTokenUnavailableException exception) {
            throw new InventoryUnavailableException(exception);
        }
    }

    /**
     * Caché de expiración corta: una entrada vencida deja de ser visible.
     * @param inventoryProperties TTL y tamaño máximo
     * @param ticker reloj de Caffeine
     * @param <V> valor cacheado
     * @return caché vacía
     */
    private static <V> Cache<AccountKey, V> shortLivedCache(InventoryProperties inventoryProperties, Ticker ticker) {
        return Caffeine.newBuilder()
                .expireAfterWrite(inventoryProperties.cacheTtl())
                .maximumSize(inventoryProperties.maxCacheSize())
                .ticker(ticker)
                .build();
    }

    /**
     * Respuesta externa del endpoint equip-summary (acta v1 §3.7).
     * El wire es snake_case.
     * @param currentLives vidas actuales
     * @param reservedLives vidas reservadas
     * @param availableBalance saldo disponible
     * @param items ítems del alumno en el curso
     */
    private record EquipSummaryResponse(
            @JsonProperty("current_lives") Integer currentLives,
            @JsonProperty("reserved_lives") Integer reservedLives,
            @JsonProperty("available_balance") BigDecimal availableBalance,
            @JsonProperty("items") List<ItemResponse> items) {
    }

    /**
     * Ítem externo de equip-summary. El wire es snake_case.
     * @param itemInstanceId instancia del ítem
     * @param catalogItemId ítem de catálogo
     * @param itemName nombre visible
     * @param itemType tipo
     * @param itemEffect efecto
     * @param applicableChallengeScope condición de uso
     * @param status estado de inventario
     * @param maxCharges cargas totales; {@code null} en un ítem por tiempo
     * @param remainingUses usos restantes; {@code null} en un ítem por tiempo
     * @param expiresAt vencimiento de un ítem por tiempo
     * @param durationMinutes duración de un ítem por tiempo
     */
    @SuppressWarnings("PMD.CommentSize")
    private record ItemResponse(
            @JsonProperty("item_instance_id") UUID itemInstanceId,
            @JsonProperty("catalog_item_id") String catalogItemId,
            @JsonProperty("item_name") String itemName,
            @JsonProperty("item_type") String itemType,
            @JsonProperty("item_effect") String itemEffect,
            @JsonProperty("applicable_challenge_scope") String applicableChallengeScope,
            @JsonProperty("status") String status,
            @JsonProperty("max_charges") Integer maxCharges,
            @JsonProperty("remaining_uses") Integer remainingUses,
            @JsonProperty("expires_at") String expiresAt,
            @JsonProperty("duration_minutes") Integer durationMinutes) {

        /**
         * Convierte un ítem ya validado al modelo interno.
         * @return ítem de inventario
         */
        InventoryItem toItem() {
            return new InventoryItem(itemInstanceId, catalogItemId, itemName, itemType, itemEffect,
                    applicableChallengeScope, status, maxCharges, remainingUses,
                    expiry(itemInstanceId, expiresAt), durationMinutes);
        }

        /**
         * Un ítem sin identidad o estado no se puede mostrar sin inventar
         * datos. Los contadores van los dos informados y no negativos (por
         * cargas) o los dos en {@code null} (por tiempo, tpi-roadmap#432);
         * uno solo en {@code null} es un ítem roto. El vencimiento no se
         * exige: si falta, el ítem se muestra igual.
         * @return true si trae lo mínimo para mostrarlo
         */
        boolean valid() {
            boolean timeBased = maxCharges == null && remainingUses == null;
            return itemInstanceId != null
                    && status != null
                    && (timeBased || nonNegative(maxCharges) && nonNegative(remainingUses));
        }
    }

    /**
     * Clave lógica de caché: no mezcla cursos ni alumnos.
     * @param organizationId organización propietaria de la cuenta
     * @param courseId curso consultado
     * @param studentId alumno consultado
     */
    private record AccountKey(UUID organizationId, UUID courseId, UUID studentId) {
    }

    /**
     * Valida lo mínimo que el Gate necesita del endpoint liviano: los dos
     * contadores de vidas.
     * @param response DTO externo, posiblemente nulo
     * @return true si puede convertirse sin inventar valores
     */
    private static boolean validLives(LivesAvailabilityResponse response) {
        return response != null
                && nonNegative(response.currentLives())
                && nonNegative(response.reservedLives());
    }

    /**
     * Valida el resumen completo: contadores, saldo y cada ítem.
     * @param response DTO externo, posiblemente nulo
     * @return true si puede convertirse sin inventar valores
     */
    private static boolean valid(EquipSummaryResponse response) {
        return response != null
                && nonNegative(response.currentLives())
                && nonNegative(response.reservedLives())
                && response.availableBalance() != null
                && response.items() != null
                && response.items().stream().allMatch(item -> item != null && item.valid());
    }

    /**
     * Lee el vencimiento de un ítem sin tirar el resumen entero: ISO-8601
     * con zona u offset, o sin zona tomado como UTC, que es lo que fija el
     * contrato. Si no se entiende, el ítem se muestra sin vencimiento.
     * @param itemInstanceId ítem al que pertenece, para el log
     * @param raw texto de {@code expires_at}, posiblemente nulo
     * @return el instante, o {@code null} si falta o no se entiende
     */
    private static Instant expiry(UUID itemInstanceId, String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            TemporalAccessor parsed = DateTimeFormatter.ISO_DATE_TIME
                    .parseBest(raw, ZonedDateTime::from, LocalDateTime::from);
            return parsed instanceof ZonedDateTime zoned
                    ? zoned.toInstant()
                    : LocalDateTime.from(parsed).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException unreadable) {
            log.warn("Accounting informó un expires_at ilegible para el ítem {}: '{}'; se muestra sin vencimiento",
                    itemInstanceId, raw);
            return null;
        }
    }

    /**
     * @param value contador externo, posiblemente nulo
     * @return true si vino informado y no es negativo
     */
    private static boolean nonNegative(Integer value) {
        return value != null && value >= 0;
    }
}
