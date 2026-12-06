package ar.edu.utn.frc.tup.p4.clients;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Consulta real a Motor de Desafios, por el gateway y con token de servicio.
 * Contrato (tpi-engine-challenge#125): {@code {"open_count": n}} en
 * {@code GET /api/engine-challenge/courses/{courseId}/attempts/open-count}.
 * Si Motor no responde o falla, no se sabe si hay intentos abiertos: 503.
 * Un 4xx no es una caida sino token, scope o audience mal configurados, y se
 * informa con 502 para no disfrazarlo de "Motor no disponible".
 */
@Component
public class GatewayChallengeAttemptsClient implements ChallengeAttemptsClient {

    /** Mensaje del 503 cuando Motor no esta disponible. */
    static final String ENGINE_UNAVAILABLE = "Motor de Desafios is not available";

    /** Mensaje del 502 cuando el gateway o Motor rechazan las credenciales de servicio. */
    static final String ENGINE_REJECTED = "Motor de Desafios rejected the course-service credentials";

    /** Registra los rechazos de configuracion, que no son caidas de Motor. */
    private static final Logger LOG = LoggerFactory.getLogger(GatewayChallengeAttemptsClient.class);

    /** Audience del token: el serviceId de Motor. */
    private static final String TARGET_AUDIENCE = "engine-challenge-service";

    /** Scope del catalogo que habilita contar intentos abiertos. */
    private static final String OPEN_ATTEMPTS_SCOPE = "attempts.open.read";

    /** Cliente apuntado al gateway, con propagacion de traza. */
    private final RestClient http;

    /** Proveedor de tokens de servicio con cache. */
    private final ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider tokenProvider;

    /**
     * Crea el cliente.
     *
     * @param gatewayRestClient cliente cuyo baseUrl es el gateway
     * @param serviceTokenProvider proveedor de tokens
     */
    public GatewayChallengeAttemptsClient(RestClient gatewayRestClient,
                                          ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider serviceTokenProvider) {
        this.http = gatewayRestClient;
        this.tokenProvider = serviceTokenProvider;
    }

    /**
     * Pide a Motor el conteo de intentos abiertos de la cohorte.
     *
     * @param courseCohortId cohorte, que para Motor es el courseId
     * @param organizationId persisted organization that owns the cohort
     * @return cantidad de intentos abiertos informada por Motor
     */
    @Override
    public long countOpenAttempts(UUID courseCohortId, UUID organizationId) {
        if (organizationId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        try {
            Map<?, ?> response = http.get()
                    .uri("/api/engine-challenge/courses/{courseId}/attempts/open-count"
                                    + "?organization_id={organizationId}",
                            courseCohortId, organizationId)
                    .header("Authorization", "Bearer " + tokenProvider.token(
                            TARGET_AUDIENCE, List.of(OPEN_ATTEMPTS_SCOPE), null, organizationId))
                    .retrieve()
                    .body(Map.class);
            Object openCount = response == null ? null : response.get("open_count");
            if (openCount instanceof Number number) {
                return number.longValue();
            }
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, ENGINE_UNAVAILABLE);
        } catch (HttpClientErrorException rejected) {
            LOG.error("Motor de Desafios answered {} to course-service: check the {} scope and the {} audience",
                    rejected.getStatusCode(), OPEN_ATTEMPTS_SCOPE, TARGET_AUDIENCE);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, ENGINE_REJECTED, rejected);
        } catch (ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException
                | RestClientException | IllegalStateException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, ENGINE_UNAVAILABLE, exception);
        }
    }
}
