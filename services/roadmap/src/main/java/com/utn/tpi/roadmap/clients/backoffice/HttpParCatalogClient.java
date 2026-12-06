package com.utn.tpi.roadmap.clients.backoffice;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Cliente HTTP de PAR de Backoffice, con caché por (organización, clave).
 * Pide el valor efectivo de la organización del contexto; sin ella, o si
 * Backoffice no responde, falla cerrado: no hay defaults ni organización de
 * respaldo. {@code GLOBAL_CONFIGURATION_CHANGED} invalida esa organización, o
 * la clave en todas si es de plataforma. Va por el Gateway con token de
 * servicio de la organización: descarta los X-User-* de un micro.
 */
@Slf4j
public final class HttpParCatalogClient implements ParCatalogClient {

    /** Clave del contrato para el XP base. */
    static final String PAR_01 = "PAR-01";

    /** Clave del contrato para la curva de niveles. */
    static final String PAR_09 = "PAR-09";

    /** Clave del contrato para vidas iniciales y techo. */
    static final String PAR_12 = "PAR-12";

    /** Cliente REST ya configurado. */
    private final RestClient restClient;

    /** Configuración del cliente. */
    private final ParCatalogProperties properties;

    /** Para leer el JSON crudo como árbol. */
    private final ObjectMapper objectMapper;

    /** Proveedor desacoplado del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /** Parámetros efectivos por (organización, clave), con expiración corta. */
    private final Cache<OrganizationParameter, JsonNode> cache;

    /** Fallas recientes por (organización, clave), hasta que vence su ventana. */
    private final Cache<OrganizationParameter, Failure> failures;

    /**
     * Crea el cliente con el reloj del sistema.
     * @param clientBuilder constructor de {@link RestClient} de Spring
     * @param parProperties configuración del cliente
     * @param mapper mapper para el JSON crudo
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpParCatalogClient(RestClient.Builder clientBuilder, ParCatalogProperties parProperties,
                                ObjectMapper mapper, TechnicalTokenProvider technicalTokenProvider) {
        this(clientBuilder, parProperties, mapper, technicalTokenProvider, Ticker.systemTicker());
    }

    /**
     * Crea el cliente con un reloj propio, para probar el vencimiento.
     * @param clientBuilder constructor de {@link RestClient} de Spring
     * @param parProperties configuración del cliente
     * @param mapper mapper para el JSON crudo
     * @param technicalTokenProvider proveedor del token técnico
     * @param ticker reloj de la caché
     */
    public HttpParCatalogClient(RestClient.Builder clientBuilder,
                                ParCatalogProperties parProperties,
                                ObjectMapper mapper,
                                TechnicalTokenProvider technicalTokenProvider,
                                Ticker ticker) {
        this.restClient = clientBuilder.build();
        this.properties = parProperties;
        this.objectMapper = mapper;
        this.tokenProvider = technicalTokenProvider;
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(parProperties.cacheTtl())
                .maximumSize(parProperties.maxCacheSize())
                .ticker(ticker)
                .build();
        this.failures = Caffeine.newBuilder()
                .expireAfterWrite(parProperties.failureTtl())
                .maximumSize(parProperties.maxCacheSize())
                .ticker(ticker)
                .build();
    }

    @Override
    public ParBaseXp baseXp() {
        JsonNode value = valueOf(PAR_01);
        int easy = positive(PAR_01, value, "easy");
        int medium = positive(PAR_01, value, "medium");
        int hard = positive(PAR_01, value, "hard");
        return new ParBaseXp(easy, medium, hard);
    }

    @Override
    public java.util.Map<String, Integer> difficultyXp() {
        JsonNode value = valueOf(PAR_01);
        if (!value.isObject()) {
            throw new ParUnavailableException(PAR_01 + " no es un objeto");
        }
        java.util.Map<String, Integer> result = new java.util.LinkedHashMap<>();
        value.fields().forEachRemaining(entry -> {
            if (!entry.getValue().isInt() || entry.getValue().asInt() < 0) {
                throw new ParUnavailableException(PAR_01 + "." + entry.getKey() + " inválido");
            }
            result.put(entry.getKey(), entry.getValue().asInt());
        });
        positive(PAR_01, value, "easy");
        positive(PAR_01, value, "medium");
        positive(PAR_01, value, "hard");
        return java.util.Map.copyOf(result);
    }

    @Override
    public List<ParLevel> levelCurve() {
        return ParLevelCurve.parse(valueOf(PAR_09));
    }

    @Override
    public ParLives lives() {
        JsonNode value = valueOf(PAR_12);
        int initialLives = positive(PAR_12, value, "initial_lives");
        int maxLives = positive(PAR_12, value, "max_lives");
        if (maxLives < initialLives) {
            throw new ParUnavailableException("PAR-12 techo menor que vidas iniciales");
        }
        return new ParLives(initialLives, maxLives);
    }

    /**
     * Olvida el valor cacheado para que el próximo uso lo vuelva a pedir.
     * Lo llama el evento {@code GLOBAL_CONFIGURATION_CHANGED}.
     * @param organizationId organización del evento; null si es de plataforma
     * @param paramKey clave cambiada
     */
    @Override
    public void invalidate(UUID organizationId, String paramKey) {
        java.util.function.Predicate<OrganizationParameter> affected = entry ->
                entry.key().equals(paramKey) && (organizationId == null || organizationId.equals(entry.organizationId()));
        cache.asMap().keySet().removeIf(affected);
        failures.asMap().keySet().removeIf(affected);
        log.info("PAR {} invalidado por evento de Backoffice (organización {})", paramKey,
                organizationId == null ? "todas" : organizationId);
    }

    /**
     * Valor efectivo de un PAR en la organización del contexto.
     * @param paramKey clave del contrato
     * @return el value tal cual lo publica Backoffice
     */
    private JsonNode valueOf(String paramKey) {
        UUID organizationId = OrganizationContext.current().orElseThrow(
                () -> new ParUnavailableException("PAR sin organización en el contexto"));
        OrganizationParameter key = new OrganizationParameter(organizationId, paramKey);
        Failure recentFailure = failures.getIfPresent(key);
        if (recentFailure != null) {
            throw recentFailure.toException();
        }
        return cache.get(key, ignored -> loadParameter(key));
    }

    /**
     * Carga el valor una sola vez y recuerda la falla sin cachear una respuesta
     * parcial o vacía como si fuera un valor válido.
     * @param key organización y clave pedidas
     * @return value tal cual lo publica Backoffice
     */
    private JsonNode loadParameter(OrganizationParameter key) {
        try {
            return requestParameter(key);
        } catch (ParUnavailableException e) {
            failures.put(key, new Failure(e.getMessage()));
            throw e;
        }
    }

    /**
     * Pide el valor efectivo de una clave. La organización viaja en el token; el
     * Gateway la escribe en {@code X-Organization-Id} y el query solo la afirma.
     * @param key organización y clave pedidas
     * @return value tal cual lo publica Backoffice
     */
    private JsonNode requestParameter(OrganizationParameter key) {
        String accessToken;
        try {
            accessToken = tokenProvider.requireToken(properties.tokenAudience(), properties.tokenScope());
        } catch (TechnicalTokenUnavailableException e) {
            throw new ParUnavailableException(e);
        }
        String body;
        try {
            body = restClient.get()
                    .uri(properties.baseUrl() + properties.parametersPath() + "/{key}/effective"
                            + "?organization_id={organizationId}", key.key(), key.organizationId())
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .body(String.class);
        } catch (RestClientException e) {
            log.warn("Backoffice no respondió el parámetro {}: {}", key.key(), e.getMessage());
            throw new ParUnavailableException(e);
        }
        JsonNode response;
        try {
            response = objectMapper.readTree(Objects.toString(body, ""));
        } catch (JsonProcessingException e) {
            throw new ParUnavailableException(e);
        }
        if (response == null || !response.isObject()) {
            throw new ParUnavailableException("Backoffice devolvió un parámetro inválido");
        }
        String answeredOrganization = response.path("organization_id").asText("");
        if (!answeredOrganization.isEmpty() && !key.organizationId().toString().equals(answeredOrganization)) {
            throw new ParUnavailableException("Backoffice respondió otra organización");
        }
        JsonNode value = response.path("value");
        if (value.isMissingNode() || value.isNull()) {
            throw new ParUnavailableException("Backoffice no publica " + key.key());
        }
        return value;
    }

    /**
     * Entero positivo de un objeto.
     * @param paramKey clave del contrato
     * @param node objeto del contrato
     * @param field campo a leer
     * @return el valor validado
     */
    private static int positive(String paramKey, JsonNode node, String field) {
        int value = node.path(field).asInt(-1);
        if (value <= 0) {
            throw new ParUnavailableException(paramKey + "." + field + " debe ser positivo");
        }
        return value;
    }

    /**
     * Clave de caché: un valor nunca se comparte entre organizaciones.
     * @param organizationId organización del contexto
     * @param key clave PAR
     */
    private record OrganizationParameter(UUID organizationId, String key) {
    }

    /**
     * Falla recordada durante su ventana.
     * @param message detalle de la falla
     */
    private record Failure(String message) {

        /**
         * @return la falla como indisponibilidad de Backoffice
         */
        ParUnavailableException toException() {
            return new ParUnavailableException(message);
        }
    }
}
