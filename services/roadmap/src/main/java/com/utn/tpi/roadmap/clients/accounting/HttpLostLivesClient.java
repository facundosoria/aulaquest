package com.utn.tpi.roadmap.clients.accounting;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.AccountingErrors;
import com.utn.tpi.roadmap.clients.ReadDeadline;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Cliente HTTP del lote de vidas perdidas de Accounting, por el Gateway y
 * con token técnico de servicio (HU-25, T-25.2; acta v1 §3.5). Una llamada
 * por curso, con caché corta. Una respuesta que no cumple el contrato nunca
 * se toma como dato. Tras una falla no reintenta hasta que vence su caché.
 */
@Slf4j
@SuppressWarnings("PMD.GodClass")
public final class HttpLostLivesClient implements LostLivesClient {

    /** Lector JSON desacoplado para compatibilidad de formatos de Accounting. */
    private static final com.fasterxml.jackson.databind.ObjectMapper MAPPER =
            new com.fasterxml.jackson.databind.ObjectMapper()
                    .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    /** Cliente REST ya configurado. */
    private final RestClient restClient;

    /** Configuración del cliente. */
    private final LostLivesProperties properties;

    /** Proveedor desacoplado del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /** Lotes ya leídos, por organización y curso. */
    private final Cache<AccountBatchKey, Map<UUID, Integer>> batches;

    /** Consultas cuya última lectura falló: no se reintentan hasta que venza. */
    private final Cache<AccountBatchKey, Failure> failures;

    /**
     * Crea el cliente.
     * @param clientBuilder constructor de {@link RestClient}, con el timeout ya puesto
     * @param lostLivesProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpLostLivesClient(RestClient.Builder clientBuilder, LostLivesProperties lostLivesProperties,
                               TechnicalTokenProvider technicalTokenProvider) {
        this(clientBuilder, lostLivesProperties, technicalTokenProvider, Ticker.systemTicker());
    }

    /**
     * Crea el cliente con reloj configurable para pruebas.
     * @param clientBuilder constructor de {@link RestClient}
     * @param lostLivesProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     * @param ticker reloj de las cachés
     */
    public HttpLostLivesClient(RestClient.Builder clientBuilder, LostLivesProperties lostLivesProperties,
                               TechnicalTokenProvider technicalTokenProvider, Ticker ticker) {
        this.restClient = clientBuilder.build();
        this.properties = lostLivesProperties;
        this.tokenProvider = technicalTokenProvider;
        this.batches = Caffeine.newBuilder()
                .expireAfterWrite(lostLivesProperties.cache().ttl())
                .maximumSize(lostLivesProperties.cache().maxSize())
                .ticker(ticker)
                .build();
        this.failures = Caffeine.newBuilder()
                .expireAfterWrite(lostLivesProperties.cache().failureTtl())
                .maximumSize(lostLivesProperties.cache().maxSize())
                .ticker(ticker)
                .build();
    }

    @Override
    public Map<UUID, Integer> lostLivesOf(UUID courseId) {
        UUID organizationId = OrganizationContext.requireCurrent();
        AccountBatchKey key = new AccountBatchKey(courseId, organizationId);
        Failure recentFailure = failures.getIfPresent(key);
        if (recentFailure != null) {
            throw recentFailure.toException();
        }
        return batches.get(key, ignored -> loadBatch(courseId, organizationId, key));
    }

    /**
     * Carga el lote una sola vez por curso y recuerda la falla sin cachearla
     * como si fuera un lote vacío válido.
     * @param courseId curso consultado
     * @param organizationId organización propietaria de las cuentas
     * @param key clave de caché por organización y curso
     * @return vidas perdidas por alumno
     */
    private Map<UUID, Integer> loadBatch(UUID courseId, UUID organizationId, AccountBatchKey key) {
        try {
            return fetch(courseId, organizationId);
        } catch (LostLivesRejectedException e) {
            // Rechazo: no se arregla solo, va en ERROR. También una vez por ventana.
            log.error("Accounting rechazó las vidas perdidas del curso {}; no se reintenta por {}: {}",
                    courseId, properties.cache().failureTtl(), e.getMessage());
            failures.put(key, new Failure(e.getMessage(), true));
            throw e;
        } catch (LostLivesUnavailableException e) {
            // Se avisa una vez por ventana de falla, no en cada consulta del ranking.
            log.warn("Vidas perdidas de Accounting no disponibles para el curso {}; no se reintenta por {}: {}",
                    courseId, properties.cache().failureTtl(), e.getMessage());
            failures.put(key, new Failure(e.getMessage(), false));
            throw e;
        }
    }

    private Map<UUID, Integer> fetch(UUID courseId, UUID organizationId) {
        ReadDeadline deadline = ReadDeadline.after(properties.totalTimeout());
        String accessToken = technicalToken();
        com.fasterxml.jackson.databind.JsonNode root = requestAccounts(courseId, organizationId, accessToken, 0);
        if (root == null) {
            // 404 ACCOUNT_NOT_FOUND: faltante de datos, el desempate queda neutro.
            return Map.of();
        }
        Map<UUID, Integer> lostLives = new LinkedHashMap<>();
        if (root.isArray()) {
            accumulateArray(root, lostLives);
            return Collections.unmodifiableMap(lostLives);
        }
        if (root.isObject()) {
            fetchPaginated(new PagedRead(courseId, organizationId, accessToken, deadline), root, lostLives);
            return Collections.unmodifiableMap(lostLives);
        }
        throw new LostLivesUnavailableException("Accounting devolvió un formato no reconocido de cuentas", null);
    }

    private com.fasterxml.jackson.databind.JsonNode requestAccounts(UUID courseId, UUID organizationId,
                                                                    String accessToken, int page) {
        try {
            return restClient.get()
                    // A service token carries no organization. Accounting reads it from
                    // organization_id (decision P9) and returns 403 for an ambiguous cohort.
                    .uri(properties.baseUrl() + properties.path()
                                    + "?page={page}&size={size}&organization_id={organizationId}",
                            courseId, page, properties.pageSize(), organizationId)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .exchange((request, response) -> {
                        if (response.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
                            byte[] errBytes = response.getBody().readAllBytes();
                            String errBody = new String(errBytes, java.nio.charset.StandardCharsets.UTF_8);
                            if (AccountingErrors.isAccountNotFound(errBody)) {
                                log.info("Accounting no tiene cuentas del curso {}; el desempate queda neutro",
                                        courseId);
                                return null;
                            }
                            throw HttpClientErrorException.create(response.getStatusCode(),
                                    response.getStatusText(), response.getHeaders(), errBytes,
                                    java.nio.charset.StandardCharsets.UTF_8);
                        }
                        if (response.getStatusCode().is4xxClientError()) {
                            byte[] errBytes = response.getBody().readAllBytes();
                            throw HttpClientErrorException.create(response.getStatusCode(),
                                    response.getStatusText(), response.getHeaders(), errBytes,
                                    java.nio.charset.StandardCharsets.UTF_8);
                        }
                        if (response.getStatusCode().is5xxServerError()) {
                            byte[] errBytes = response.getBody().readAllBytes();
                            throw org.springframework.web.client.HttpServerErrorException.create(
                                    response.getStatusCode(), response.getStatusText(), response.getHeaders(),
                                    errBytes, java.nio.charset.StandardCharsets.UTF_8);
                        }
                        try {
                            return MAPPER.readTree(response.getBody());
                        } catch (java.io.IOException e) {
                            throw new LostLivesUnavailableException("Error leyendo respuesta de Accounting: "
                                    + e.getMessage(), e);
                        }
                    });
        } catch (HttpClientErrorException clientError) {
            handleClientError(clientError, courseId);
            return null;
        } catch (RestClientException e) {
            throw new LostLivesUnavailableException("Accounting no respondió las vidas perdidas: "
                    + e.getMessage(), e);
        }
    }

    private void fetchPaginated(PagedRead read, com.fasterxml.jackson.databind.JsonNode initialNode,
                                Map<UUID, Integer> lostLives) {
        PageResponse firstPage = parsePage(initialNode);
        accumulateAccounts(firstPage.content(), lostLives);
        boolean hasNext = Boolean.TRUE.equals(firstPage.hasNext());
        int page = 1;
        while (hasNext) {
            if (page >= properties.maxPages()) {
                throw new LostLivesUnavailableException("Accounting excedió el máximo de páginas de cuentas", null);
            }
            if (read.deadline().expired()) {
                throw new LostLivesUnavailableException("Accounting superó el tiempo total de lectura de cuentas", null);
            }
            com.fasterxml.jackson.databind.JsonNode node = requestAccounts(read.courseId(), read.organizationId(),
                    read.accessToken(), page);
            if (node == null || !node.isObject()) {
                throw new LostLivesUnavailableException("Accounting devolvió un corte inesperado en la paginación", null);
            }
            PageResponse pageResponse = parsePage(node);
            accumulateAccounts(pageResponse.content(), lostLives);
            hasNext = Boolean.TRUE.equals(pageResponse.hasNext());
            page++;
        }
    }

    /**
     * Datos fijos de una lectura paginada.
     * @param courseId curso consultado
     * @param organizationId organización propietaria de las cuentas
     * @param accessToken token técnico ya emitido
     * @param deadline tiempo total de la lectura
     */
    private record PagedRead(UUID courseId, UUID organizationId, String accessToken, ReadDeadline deadline) {
    }

    private void accumulateArray(com.fasterxml.jackson.databind.JsonNode arrayNode, Map<UUID, Integer> lostLives) {
        try {
            Account[] accounts = MAPPER.treeToValue(arrayNode, Account[].class);
            if (accounts == null) {
                throw new LostLivesUnavailableException("Accounting devolvió el lote de vidas vacío", null);
            }
            accumulateAccounts(java.util.Arrays.asList(accounts), lostLives);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new LostLivesUnavailableException("Error al deserializar cuentas de Accounting: " + e.getMessage(), e);
        }
    }

    private PageResponse parsePage(com.fasterxml.jackson.databind.JsonNode objectNode) {
        try {
            PageResponse page = MAPPER.treeToValue(objectNode, PageResponse.class);
            if (page == null) {
                throw new LostLivesUnavailableException("Accounting devolvió una página nula de cuentas", null);
            }
            return page;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new LostLivesUnavailableException("Error al deserializar página de cuentas: " + e.getMessage(), e);
        }
    }

    private void accumulateAccounts(java.util.List<Account> accounts, Map<UUID, Integer> lostLives) {
        if (accounts == null) {
            return;
        }
        for (Account account : accounts) {
            if (account == null || account.studentId() == null || account.totalLivesLost() == null
                    || account.totalLivesLost() < 0) {
                throw new LostLivesUnavailableException("Accounting devolvió una cuenta sin alumno o sin "
                        + "vidas perdidas válidas", null);
            }
            if (lostLives.put(account.studentId(), account.totalLivesLost()) != null) {
                throw new LostLivesUnavailableException("Accounting devolvió dos cuentas del mismo alumno", null);
            }
        }
    }

    // Traduce un 4xx de Accounting. Un 404 ACCOUNT_NOT_FOUND permite
    // continuar con lote vacío; un 408 o un 429 siguen siendo
    // indisponibilidad. El resto es una consulta rechazada, con el
    // error y el request_id en el mensaje; quien llama la registra en
    // ERROR. El ranking degrada igual.
    private static void handleClientError(HttpClientErrorException clientError, UUID courseId) {
        HttpStatusCode status = clientError.getStatusCode();
        String body = clientError.getResponseBodyAsString();
        if (status.value() == HttpStatus.NOT_FOUND.value() && AccountingErrors.isAccountNotFound(body)) {
            // Cuenta ausente en Accounting: faltante de datos, no caída. El
            // desempate queda neutro, igual que con el lote vacío.
            log.info("Accounting no tiene cuentas del curso {}; el desempate queda neutro", courseId);
            return;
        }
        if (AccountingErrors.isTransient(status)) {
            throw new LostLivesUnavailableException("Accounting no respondió las vidas perdidas: "
                    + clientError.getMessage(), clientError);
        }
        String hint = AccountingErrors.isAccessRejection(status) ? "; revisar app.clients.lost-lives.token.*" : "";
        throw new LostLivesRejectedException("Accounting rechazó la consulta de vidas perdidas: status="
                + status.value()
                + ", error=" + AccountingErrors.reported(AccountingErrors.errorCode(body))
                + ", request_id=" + AccountingErrors.reported(AccountingErrors.requestId(body))
                + ", body=" + AccountingErrors.truncate(body) + hint, clientError);
    }

    private String technicalToken() {
        try {
            return tokenProvider.requireToken(properties.token().audience(), properties.token().scope());
        } catch (TechnicalTokenUnavailableException e) {
            throw new LostLivesUnavailableException("No hay token técnico para Accounting (revisar "
                    + "app.clients.lost-lives.token.*): " + e.getMessage(), e);
        }
    }

    /**
     * Falla recordada durante su ventana: conserva si fue un rechazo.
     * @param message qué falló
     * @param rejected true si Accounting rechazó la consulta
     */
    private record Failure(String message, boolean rejected) {

        /**
         * @return la falla, con el mismo tipo que tuvo la primera vez
         */
        LostLivesUnavailableException toException() {
            return rejected ? new LostLivesRejectedException(message, null)
                    : new LostLivesUnavailableException(message, null);
        }
    }

    /** Cache key for an organization's course accounts.
     * @param courseId course owning the accounts
     * @param organizationId organization owning the accounts
     */
    private record AccountBatchKey(UUID courseId, UUID organizationId) {
    }

    /**
     * Cuenta de un alumno en el lote de Accounting; solo lo que Roadmap usa.
     * El wire del endpoint es snake_case ({@code student_id},
     * {@code total_lives_lost}, {@code never_lost_a_life}); se acepta también
     * el camelCase del acta v1 §3.5.
     * @param studentId alumno
     * @param totalLivesLost vidas perdidas históricas
     */
    private record Account(@JsonProperty("student_id") @JsonAlias("studentId") UUID studentId,
                           @JsonProperty("total_lives_lost") @JsonAlias("totalLivesLost") Integer totalLivesLost) {
    }

    /**
     * Página de cuentas devuelta por Accounting (#221).
     * @param content lista de cuentas de la página
     * @param page índice de página
     * @param size tamaño de página
     * @param hasNext indica si hay más páginas
     */
    private record PageResponse(@JsonProperty("content") java.util.List<Account> content,
                                @JsonProperty("page") Integer page,
                                @JsonProperty("size") Integer size,
                                @JsonProperty("has_next") @JsonAlias("hasNext") Boolean hasNext) {
    }
}
