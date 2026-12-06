package ar.edu.utn.frc.tup.p4.clients;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Consulta al evaluador (llm-service) las
 * evaluaciones sin nota de una cohorte.
 */
@Component
public class GatewayLlmPendingEvaluationsClient implements LlmPendingEvaluationsClient {

    /** Mensaje del 503 cuando el evaluador no esta disponible. */
    static final String LLM_UNAVAILABLE = "LLM evaluator is not available";

    /**
     * Mensaje del 502 cuando el gateway o el evaluador
     * rechazan las credenciales de servicio.
     */
    static final String LLM_REJECTED = "LLM evaluator rejected the course-service credentials";

    /** Registra los rechazos de configuracion, que no son caidas del evaluador. */
    private static final Logger LOG = LoggerFactory.getLogger(GatewayLlmPendingEvaluationsClient.class);

    /** Scope del catalogo que habilita contar evaluaciones pendientes. */
    private static final String PENDING_SCOPE = "llm.evaluation.pending.read";

    /** Cliente apuntado al gateway, con propagacion de traza. */
    private final RestClient http;

    /** Proveedor de tokens de servicio con cache. */
    private final ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider tokenProvider;

    /** Audience del token: el serviceId del evaluador. */
    private final String audience;

    /**
     * Crea el cliente.
     *
     * @param gatewayRestClient cliente cuyo baseUrl es el gateway
     * @param serviceTokenProvider proveedor de tokens de servicio
     * @param llmAudience serviceId del evaluador, audience del token
     */
    public GatewayLlmPendingEvaluationsClient(RestClient gatewayRestClient,
            ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider serviceTokenProvider,
            @Value("${app.llm.audience:llm-service}") String llmAudience) {
        this.http = gatewayRestClient;
        this.tokenProvider = serviceTokenProvider;
        this.audience = llmAudience;
    }

    /**
     * Pide al evaluador el conteo de evaluaciones pendientes de la cohorte.
     *
     * @param courseCohortId cohorte, que para el evaluador es el courseId
     * @param organizationId persisted organization that owns the cohort
     * @return cantidad de pendientes y fecha del mas antiguo
     */
    @Override
    public PendingEvaluations countPending(UUID courseCohortId, UUID organizationId) {
        if (organizationId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        try {
            Map<?, ?> response = http.get()
                    .uri("/api/llm/courses/{courseId}/pending-evaluations/count?organization_id={organizationId}",
                            courseCohortId, organizationId)
                    .header("Authorization", "Bearer " + tokenProvider.token(
                            audience, List.of(PENDING_SCOPE), null, organizationId))
                    .retrieve()
                    .body(Map.class);
            return toPendingEvaluations(response);
        } catch (HttpClientErrorException rejected) {
            LOG.error("llm-service answered {} to course-service: check the {} scope and the {} audience",
                    rejected.getStatusCode(), PENDING_SCOPE, audience);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, LLM_REJECTED, rejected);
        } catch (ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException
                | RestClientException | IllegalStateException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, LLM_UNAVAILABLE, exception);
        }
    }

    private PendingEvaluations toPendingEvaluations(Map<?, ?> response) {
        Object count = response == null ? null : response.get("pending_count");
        // Solo enteros: un decimal truncado esconderia una respuesta rota.
        if (!(count instanceof Integer || count instanceof Long) || ((Number) count).longValue() < 0) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, LLM_UNAVAILABLE);
        }
        long pendingCount = ((Number) count).longValue();
        Object oldest = response.get("oldest_pending_at");
        if (oldest == null) {
            return new PendingEvaluations(pendingCount, null);
        }
        try {
            return new PendingEvaluations(pendingCount, OffsetDateTime.parse(String.valueOf(oldest)));
        } catch (DateTimeParseException invalid) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, LLM_UNAVAILABLE, invalid);
        }
    }
}
