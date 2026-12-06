package com.utn.tpi.roadmap.clients.motor;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenTarget;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Cliente HTTP de {@code POST /api/engine-challenge/courses/{courseId}/students/{studentId}/next-attempt-stakes}
 * (tpi-engine-challenge#538). Va por el Gateway con el token técnico de Roadmap,
 * audience {@code engine-challenge-service} y scope
 * {@code engine-challenge.attempt.stakes.read}. Cualquier falla, o una respuesta
 * que no se corresponde con el pedido, se informa como
 * {@link MotorAttemptStakesUnavailableException}: el gate decide qué hacer.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public final class HttpMotorAttemptStakesClient implements MotorAttemptStakesClient {

    /** Caracteres del problema del Motor que van al log. */
    private static final int MAX_LOGGED_BODY = 300;

    /** Cliente REST del gate, con su timeout y su breaker. */
    private final RestClient gateClient;

    /** Cliente REST del lote del mapa, con otro breaker. */
    private final RestClient batchClient;

    /** Audience del token del Motor. */
    private final String audience;

    /** Ruta y scope de la consulta. */
    private final MotorAttemptStakesProperties stakes;

    /** Proveedor del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /**
     * Crea el cliente. Cada builder llega con el timeout y el breaker de su camino.
     * @param gateBuilder builder de la consulta de un nodo (gate)
     * @param batchBuilder builder de la consulta por lote (mapa)
     * @param motor base y audience del Motor
     * @param stakesProperties ruta y scope de la consulta
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpMotorAttemptStakesClient(RestClient.Builder gateBuilder, RestClient.Builder batchBuilder,
                                        MotorCatalogProperties motor,
                                        MotorAttemptStakesProperties stakesProperties,
                                        TechnicalTokenProvider technicalTokenProvider) {
        this.gateClient = gateBuilder.baseUrl(motor.baseUrl()).build();
        this.batchClient = batchBuilder.baseUrl(motor.baseUrl()).build();
        this.audience = motor.tokenAudience();
        this.stakes = stakesProperties;
        this.tokenProvider = technicalTokenProvider;
    }

    @Override
    public List<Boolean> lifeAtStake(UUID courseCohortId, UUID studentId, List<StakeQuery> challenges) {
        return ask(gateClient, courseCohortId, studentId, challenges);
    }

    @Override
    public List<Boolean> lifeAtStakeInBatch(UUID courseCohortId, UUID studentId, List<StakeQuery> challenges) {
        return ask(batchClient, courseCohortId, studentId, challenges);
    }

    private List<Boolean> ask(RestClient restClient, UUID courseCohortId, UUID studentId,
                              List<StakeQuery> challenges) {
        if (challenges.isEmpty()) {
            return List.of();
        }
        if (challenges.size() > MAX_CHALLENGES) {
            throw new MotorAttemptStakesUnavailableException("Se pidieron " + challenges.size()
                    + " desafíos y el Motor acepta " + MAX_CHALLENGES + " por consulta");
        }
        UUID organizationId;
        try {
            organizationId = OrganizationContext.requireCurrent();
        } catch (IllegalStateException missingOrganization) {
            throw new MotorAttemptStakesUnavailableException(
                    "No se pudo resolver organization_id para next-attempt-stakes", missingOrganization);
        }
        String accessToken = technicalToken();
        StakesResponse response;
        try {
            response = restClient.post()
                    .uri(stakes.path() + "?organization_id={organizationId}", courseCohortId, studentId,
                            organizationId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .body(new StakesRequest(challenges.stream().map(StakeItem::of).toList()))
                    .retrieve()
                    .body(StakesResponse.class);
        } catch (RestClientResponseException rejected) {
            // Un 403 (falta engine-challenge.attempt.stakes.read) no es un 503 del Motor:
            // el status y el problema quedan en el log para distinguirlos.
            log.warn("El Motor respondió {} a next-attempt-stakes: {}", rejected.getStatusCode(),
                    abbreviate(rejected.getResponseBodyAsString()));
            throw new MotorAttemptStakesUnavailableException(
                    "El Motor respondió " + rejected.getStatusCode() + " a next-attempt-stakes", rejected);
        } catch (RestClientException exception) {
            log.warn("El Motor no respondió next-attempt-stakes: {}", exception.getMessage());
            throw new MotorAttemptStakesUnavailableException(
                    "El Motor no respondió si el próximo intento arriesga una vida", exception);
        }
        return inRequestOrder(challenges, response);
    }

    // El Motor responde en el orden del pedido, una entrada por desafío. Una respuesta
    // más corta o con otro desafío en una posición no se puede emparejar: se descarta
    // entera para no habilitar un nodo con la respuesta de otro.
    private static List<Boolean> inRequestOrder(List<StakeQuery> challenges, StakesResponse response) {
        List<StakeEntry> entries = response == null || response.data() == null
                ? null : response.data().challenges();
        if (entries == null || entries.size() != challenges.size()) {
            throw new MotorAttemptStakesUnavailableException(
                    "El Motor respondió una cantidad de desafíos distinta a la pedida");
        }
        List<Boolean> stakesInOrder = new ArrayList<>(entries.size());
        for (int i = 0; i < entries.size(); i++) {
            StakeEntry entry = entries.get(i);
            if (entry == null || !challenges.get(i).challengeId().equals(entry.challengeId())) {
                throw new MotorAttemptStakesUnavailableException(
                        "El Motor respondió los desafíos en otro orden que el pedido");
            }
            stakesInOrder.add(entry.lifeAtStake());
        }
        return stakesInOrder;
    }

    // El problema del Motor va al log en una línea y acotado.
    private static String abbreviate(String body) {
        String oneLine = body == null ? "" : body.replaceAll("\\s+", " ").strip();
        return oneLine.length() <= MAX_LOGGED_BODY ? oneLine : oneLine.substring(0, MAX_LOGGED_BODY) + "…";
    }

    private String technicalToken() {
        try {
            String token = tokenProvider.accessToken(new TechnicalTokenTarget(audience, stakes.scope()));
            if (token == null || token.isBlank()) {
                throw new TechnicalTokenUnavailableException("El proveedor devolvió un token vacío");
            }
            return token;
        } catch (TechnicalTokenUnavailableException | IllegalArgumentException exception) {
            throw new MotorAttemptStakesUnavailableException(
                    "No hay token para consultar si el próximo intento arriesga una vida", exception);
        }
    }

    /**
     * Cuerpo del pedido ({@code NextAttemptStakesRequest}).
     * @param challenges desafíos a consultar
     */
    private record StakesRequest(@JsonProperty("challenges") List<StakeItem> challenges) {
    }

    /**
     * Un desafío del pedido.
     * @param challengeId desafío del Motor
     * @param allowedRetries override del nodo ya acotado por PAR-13, o {@code null}
     */
    private record StakeItem(@JsonProperty("challenge_id") UUID challengeId,
                             @JsonProperty("allowed_retries") Integer allowedRetries) {

        private static StakeItem of(StakeQuery query) {
            return new StakeItem(query.challengeId(), query.allowedRetries());
        }
    }

    /**
     * Respuesta del Motor ({@code NextAttemptStakesResponse}).
     * @param data cuerpo con las respuestas
     */
    private record StakesResponse(@JsonProperty("data") StakesData data) {
    }

    /**
     * Respuestas en el orden del pedido.
     * @param challenges una por desafío pedido
     */
    private record StakesData(@JsonProperty("challenges") List<StakeEntry> challenges) {
    }

    /**
     * Respuesta de un desafío; solo lo que usa el gate.
     * @param challengeId desafío pedido
     * @param lifeAtStake si el próximo intento arriesga una vida, o {@code null} si no se sabe
     */
    private record StakeEntry(@JsonProperty("challenge_id") UUID challengeId,
                              @JsonProperty("life_at_stake") Boolean lifeAtStake) {
    }
}
