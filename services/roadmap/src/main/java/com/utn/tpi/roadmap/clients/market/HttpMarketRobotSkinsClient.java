package com.utn.tpi.roadmap.clients.market;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.models.RobotSkin;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Cliente HTTP de las skins que posee un alumno, por el Gateway y con token técnico
 * de servicio. El token se emite para la organización del contexto, así que Market
 * toma la organización del token firmado y no de un parámetro. Cualquier falla, o una
 * respuesta que no cumple el contrato, es indisponibilidad: nunca se asume "no posee".
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public final class HttpMarketRobotSkinsClient implements MarketRobotSkinsClient {

    /** Cliente REST ya configurado, con timeout y breaker. */
    private final RestClient restClient;

    /** Configuración del cliente. */
    private final MarketRobotSkinsProperties properties;

    /** Proveedor desacoplado del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /**
     * Crea el cliente.
     * @param client cliente REST con timeout y breaker
     * @param marketProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpMarketRobotSkinsClient(RestClient client, MarketRobotSkinsProperties marketProperties,
                                      TechnicalTokenProvider technicalTokenProvider) {
        this.restClient = client;
        this.properties = marketProperties;
        this.tokenProvider = technicalTokenProvider;
    }

    @Override
    public Set<RobotSkin> ownedBy(UUID studentId) {
        String accessToken = technicalToken();
        try {
            OwnedResponse response = restClient.get()
                    .uri(properties.baseUrl() + properties.path(), studentId)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .body(OwnedResponse.class);
            return parse(response);
        } catch (RestClientException failure) {
            log.warn("Market no confirmó las skins del alumno {}: {}", studentId, failure.getMessage());
            throw new MarketRobotSkinsUnavailableException(failure);
        }
    }

    private String technicalToken() {
        try {
            return tokenProvider.requireToken(properties.token().audience(), properties.token().scope());
        } catch (TechnicalTokenUnavailableException failure) {
            throw new MarketRobotSkinsUnavailableException(failure);
        }
    }

    /**
     * Convierte la respuesta en skins. Un identificador desconocido se ignora (un Market más
     * nuevo puede tener skins que este Roadmap no conoce) y la azul nunca cuenta como poseída.
     * @param response cuerpo recibido
     * @return skins de pago reconocidas
     */
    private static Set<RobotSkin> parse(OwnedResponse response) {
        if (response == null || response.owned() == null) {
            throw new MarketRobotSkinsUnavailableException(
                    new IllegalStateException("Market devolvió una respuesta sin el campo owned"));
        }
        Set<RobotSkin> owned = EnumSet.noneOf(RobotSkin.class);
        for (String skinId : response.owned()) {
            RobotSkin.fromSkinId(skinId).filter(RobotSkin::isPaid).ifPresent(owned::add);
        }
        return owned;
    }

    /**
     * Respuesta de Market.
     * @param owned identificadores de las skins de pago que posee el alumno
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record OwnedResponse(@JsonProperty("owned") List<String> owned) {
    }
}
