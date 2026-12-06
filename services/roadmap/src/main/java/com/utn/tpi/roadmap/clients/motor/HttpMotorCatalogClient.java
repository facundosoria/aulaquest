package com.utn.tpi.roadmap.clients.motor;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenTarget;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.models.NodeType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Cliente HTTP del catálogo de desafíos del Motor (HU-01, T-01.8).
 * Llama por el Gateway con el token técnico de Roadmap y el timeout
 * configurado, a las rutas de develop de tpi-engine-challenge:
 * {@code GET /challenges/{challengeId}} y {@code GET /challenges?status=PUBLISHED}
 * (scope {@code challenges.catalog.read}, el listado desde #60).
 * Un 404 del Motor es desafío desconocido (se rechaza el alta, CA7) y
 * cualquier otra falla es indisponibilidad (el alta sigue con aviso,
 * RF-NFR-04). Con el token de servicio el Motor solo lista PUBLISHED (cualquier
 * otro filtro devuelve una página vacía), así que no se piden borradores; igual
 * se filtra PUBLISHED acá.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public final class HttpMotorCatalogClient implements MotorCatalogClient {

    /** Estado del Motor que marca un desafío utilizable en un recorrido. */
    private static final String PUBLISHED = "PUBLISHED";

    /** Cantidad máxima de desafíos por lote de lookup que acepta el Motor. */
    private static final int LOOKUP_BATCH_SIZE = 100;

    /** Cliente REST ya configurado. */
    private final RestClient restClient;

    /** Configuración del cliente. */
    private final MotorCatalogProperties properties;

    /** Proveedor desacoplado del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /**
     * Crea el cliente. El builder llega con el timeout configurado por
     * {@code MotorCatalogConfig} sobre un clon: acá solo se fija la base.
     * @param clientBuilder constructor de {@link RestClient} de Spring
     * @param catalogProperties configuración del cliente
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpMotorCatalogClient(RestClient.Builder clientBuilder,
                                  MotorCatalogProperties catalogProperties,
                                  TechnicalTokenProvider technicalTokenProvider) {
        this.properties = catalogProperties;
        this.tokenProvider = technicalTokenProvider;
        this.restClient = clientBuilder.baseUrl(catalogProperties.baseUrl()).build();
    }

    @Override
    public boolean existsChallenge(UUID challengeId) {
        String accessToken = technicalToken();
        try {
            restClient.get()
                    .uri(properties.existsPath() + "?organization_id={organizationId}",
                            challengeId, OrganizationContext.requireCurrent())
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (HttpClientErrorException.NotFound notFound) {
            log.info("El Motor no conoce el desafío {}", challengeId);
            return false;
        } catch (RestClientException exception) {
            log.warn("El Motor no respondió el catálogo para el desafío {}: {}",
                    challengeId, exception.getMessage());
            throw new MotorCatalogUnavailableException(exception);
        }
    }

    @Override
    public Optional<MotorChallengeDetail> findChallenge(UUID challengeId) {
        String accessToken = technicalToken();
        try {
            DetailResponse response = restClient.get()
                    .uri(properties.existsPath() + "?organization_id={organizationId}",
                            challengeId, OrganizationContext.requireCurrent())
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .body(DetailResponse.class);
            return response == null ? Optional.empty() : Optional.of(response.toDetail());
        } catch (HttpClientErrorException.NotFound notFound) {
            log.info("El Motor no conoce el desafío {}", challengeId);
            return Optional.empty();
        } catch (RestClientException exception) {
            log.warn("El Motor no respondió el catálogo para el desafío {}: {}",
                    challengeId, exception.getMessage());
            throw new MotorCatalogUnavailableException(exception);
        }
    }

    @Override
    public List<MotorChallenge> fetchPublishedChallenges() {
        return fetchByStatus(PUBLISHED, null);
    }

    @Override
    public List<MotorChallenge> fetchPublishedChallenges(UUID courseCohortId) {
        // ponytail: un Motor anterior a #600 ignora el parámetro y devuelve todo; el filtro local
        // mantiene la respuesta correcta (este PR debe mergear después de #600 para no traer todo).
        return fetchByStatus(PUBLISHED, courseCohortId).stream()
                .filter(challenge -> courseCohortId.equals(challenge.courseCohortId()))
                .toList();
    }

    @Override
    public List<MotorChallenge> lookupChallenges(List<UUID> challengeIds) {
        if (challengeIds == null || challengeIds.isEmpty()) {
            return List.of();
        }
        String accessToken = technicalToken();
        List<MotorChallenge> items = new ArrayList<>();
        for (int offset = 0; offset < challengeIds.size(); offset += LOOKUP_BATCH_SIZE) {
            List<UUID> chunk = challengeIds.subList(offset,
                    Math.min(offset + LOOKUP_BATCH_SIZE, challengeIds.size()));
            items.addAll(fetchLookupBatch(accessToken, chunk));
        }
        return items;
    }

    /**
     * Consulta un lote de hasta 100 desafíos al endpoint de lookup del Motor.
     * @param accessToken token técnico vigente
     * @param ids lote de identificadores (1..100)
     * @return desafíos publicados devueltos por el Motor
     */
    private List<MotorChallenge> fetchLookupBatch(String accessToken, List<UUID> ids) {
        LookupResponse response;
        try {
            response = restClient.post()
                    .uri(properties.poolPath() + "/catalog/lookup?organization_id={organizationId}",
                            OrganizationContext.requireCurrent())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .body(new LookupRequest(ids))
                    .retrieve()
                    .body(LookupResponse.class);
        } catch (RestClientException exception) {
            log.warn("El Motor no respondió el lookup de desafíos ({} ids): {}",
                    ids.size(), exception.getMessage());
            throw new MotorCatalogUnavailableException(exception);
        }
        if (response == null || response.items() == null) {
            return List.of();
        }
        return response.items().stream()
                .filter(Objects::nonNull)
                .filter(item -> item.id() != null
                        && (item.status() == null || PUBLISHED.equalsIgnoreCase(item.status())))
                .map(item -> new MotorChallenge(item.id(), NodeType.PRACTICAL_CHALLENGE, item.title()))
                .toList();
    }

    /**
     * Lee el listado del Motor filtrado por estado, página a página.
     * @param status estado pedido y conservado
     * @param courseCohortId cohorte a pedir al Motor, o null para todas
     * @return desafíos de ese estado, en el orden del Motor
     */
    private List<MotorChallenge> fetchByStatus(String status, UUID courseCohortId) {
        String accessToken = technicalToken();
        List<MotorChallenge> pool = new ArrayList<>();
        for (int page = 0; page < properties.poolMaxPages(); page++) {
            List<ChallengeItem> content = fetchPoolPage(accessToken, status, courseCohortId, page);
            if (content == null || content.isEmpty()) {
                break;
            }
            appendPage(content, status, pool);
            if (content.size() < properties.poolSize()) {
                break;
            }
            if (page == properties.poolMaxPages() - 1) {
                log.warn("El listado {} del Motor llegó al tope de {} desafíos con la última página llena: "
                        + "los desafíos más allá del tope quedan fuera",
                        status, properties.poolMaxPages() * properties.poolSize());
            }
        }
        return pool;
    }

    /**
     * Traduce los desafíos de una página; descarta los de otro estado, los
     * incompletos y los tipos desconocidos.
     * @param content desafíos crudos de la página
     * @param status estado conservado
     * @param pool destino acumulado
     */
    private void appendPage(List<ChallengeItem> content, String status, List<MotorChallenge> pool) {
        content.stream()
                .filter(Objects::nonNull)
                .filter(item -> item.id() != null && status.equals(item.status()))
                .map(ChallengeItem::toChallenge)
                .filter(Objects::nonNull)
                .forEach(pool::add);
    }

    /**
     * Lee una página del listado filtrado por estado.
     * @param accessToken token técnico vigente
     * @param status estado pedido
     * @param courseCohortId cohorte a filtrar en el Motor, o null
     * @param page índice de página
     * @return contenido de la página
     */
    private List<ChallengeItem> fetchPoolPage(String accessToken, String status, UUID courseCohortId,
                                              int page) {
        ListResponse response;
        try {
            response = restClient.get()
                    .uri(properties.poolPath() + "?status={status}&page={page}&size={size}"
                                    + "&organization_id={organizationId}"
                                    + (courseCohortId == null ? "" : "&course_cohort_id={courseCohortId}"),
                            courseCohortId == null
                                    ? new Object[] {status, page, properties.poolSize(),
                                        OrganizationContext.requireCurrent()}
                                    : new Object[] {status, page, properties.poolSize(),
                                        OrganizationContext.requireCurrent(), courseCohortId})
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .body(ListResponse.class);
        } catch (RestClientException exception) {
            log.warn("El Motor no respondió el listado de desafíos {} (página {}): {}",
                    status, page, exception.getMessage());
            throw new MotorCatalogUnavailableException(exception);
        }
        return response == null ? null : response.content();
    }

    /**
     * Obtiene el token sin conocer el mecanismo de emisión. Sin audience
     * y scope configurados la llamada se degrada en vez de romper el arranque.
     * @return access token no vacío
     */
    private String technicalToken() {
        try {
            TechnicalTokenTarget target = new TechnicalTokenTarget(
                    properties.tokenAudience(), properties.tokenScope());
            String token = tokenProvider.accessToken(target);
            if (token == null || token.isBlank()) {
                throw new TechnicalTokenUnavailableException("El proveedor devolvió un token vacío");
            }
            return token;
        } catch (TechnicalTokenUnavailableException | IllegalArgumentException exception) {
            throw new MotorCatalogUnavailableException(exception);
        }
    }

    /**
     * Traduce el tipo del Motor al tipo de nodo.
     * @param type tipo del Motor ({@code THEORETICAL} o {@code PRACTICAL})
     * @return el tipo de nodo, o null si es desconocido
     */
    private static NodeType challengeNodeType(String type) {
        return switch (type == null ? "" : type) {
            case "THEORETICAL" -> NodeType.THEORETICAL_CHALLENGE;
            case "PRACTICAL" -> NodeType.PRACTICAL_CHALLENGE;
            default -> null;
        };
    }

    /**
     * Página del listado del Motor ({@code ChallengeListResponse}).
     * @param content desafíos de la página
     */
    private record ListResponse(@JsonProperty("content") List<ChallengeItem> content) {
    }

    /**
     * Detalle del catálogo por id del Motor ({@code ChallengeCatalogResponse}).
     * Publica identidad, ciclo de vida y autor ({@code id}, {@code status},
     * {@code current_version}, {@code type}, {@code author_id}); nunca el
     * título, la consigna ni el material. Un Motor anterior a
     * tpi-engine-challenge#334 no manda {@code author_id}: el autor sale null y
     * el validador lo resuelve con el listado. El wire es snake_case: cada
     * nombre se fija explícitamente.
     * @param id identificador
     * @param status estado del ciclo de vida
     * @param type {@code THEORETICAL} o {@code PRACTICAL}
     * @param authorId autor del desafío, o null si el Motor no lo informa
     */
    private record DetailResponse(@JsonProperty("id") UUID id,
                                  @JsonProperty("status") String status,
                                  @JsonProperty("type") String type,
                                  @JsonProperty("author_id") UUID authorId) {

        /**
         * Traduce la respuesta al detalle de dominio.
         * @return el detalle del desafío
         */
        MotorChallengeDetail toDetail() {
            return new MotorChallengeDetail(id, status, challengeNodeType(type), authorId);
        }
    }

    /**
     * Desafío del listado; solo los campos que Roadmap usa. El wire es
     * snake_case: cada nombre se fija explícitamente.
     * @param id identificador
     * @param type {@code THEORETICAL} o {@code PRACTICAL}
     * @param status estado del ciclo de vida
     * @param title título visible
     * @param difficulty dificultad del desafío
     * @param authorId autor del desafío
     * @param courseCohortId cohorte dueña, o null si el Motor no la informa
     */
    private record ChallengeItem(@JsonProperty("id") UUID id,
                                 @JsonProperty("type") String type,
                                 @JsonProperty("status") String status,
                                 @JsonProperty("title") String title,
                                 @JsonProperty("difficulty") String difficulty,
                                 @JsonProperty("author_id") UUID authorId,
                                 @JsonProperty("course_cohort_id") UUID courseCohortId) {

        /**
         * Traduce el tipo del Motor al tipo de nodo.
         * @return el desafío, o null si el tipo es desconocido
         */
        MotorChallenge toChallenge() {
            NodeType nodeType = challengeNodeType(type);
            if (nodeType == null) {
                log.warn("Desafío {} con tipo desconocido del Motor: {}", id, type);
                return null;
            }
            return new MotorChallenge(id, nodeType, title, difficulty, authorId, courseCohortId);
        }
    }

    /**
     * Petición de lookup por lotes al Motor ({@code ChallengeCatalogLookupRequest}).
     * @param ids lista de hasta 100 identificadores
     */
    private record LookupRequest(@JsonProperty("ids") List<UUID> ids) {
    }

    /**
     * Respuesta del lookup por lotes del Motor ({@code ChallengeCatalogLookupResponse}).
     * @param items desafíos encontrados publicados
     */
    private record LookupResponse(@JsonProperty("items") List<LookupItem> items) {
    }

    /**
     * Ítem del catálogo retornado por el lookup del Motor.
     * @param id identificador
     * @param status estado del ciclo de vida
     * @param title título visible
     */
    private record LookupItem(@JsonProperty("id") UUID id,
                              @JsonProperty("status") String status,
                              @JsonProperty("title") String title) {
    }
}
