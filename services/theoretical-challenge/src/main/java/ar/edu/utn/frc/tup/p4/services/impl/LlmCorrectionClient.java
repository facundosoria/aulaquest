package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.LlmClientProperties;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionRequest;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionResponse;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.models.AiOutcome;
import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.services.LlmCorrectionPort;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * HU91 (#8455): pide al Tema 07 por el gateway la sugerencia de correccion de una respuesta abierta.
 *
 * <p>Hace {@code POST /api/llm/v1/courses/{courseCohortId}/open-answer-corrections} con el token de servicio
 * propio ({@code llm.open-answer.grade}, audiencia {@code llm-service}), la {@code Idempotency-Key} y un
 * {@code X-Request-Id} propio: el pedido sale fuera de una request, asi que no hay uno que propagar.</p>
 *
 * <p>HU112: the gateway removes {@code X-Organization-Id} for service tokens, so the persisted content
 * organization is sent as {@code ?organization_id=}. LLM uses that value when checking course ownership under
 * organization enforcement. A Courses lookup failure can also result in a 404 while an unknown course is being
 * resolved, so the same status does not always mean the route is disabled.</p>
 *
 * <p>Como interpreta lo que responde el Tema 07 (contrato 4.14.0, PR tpi-llm#287, seccion 6):</p>
 * <ul>
 *   <li>200 con {@code ai_outcome: UNAVAILABLE} o un valor desconocido (D19/D20): la IA debia corregir y no
 *       pudo; no es una sugerencia, se reintenta con la misma clave hasta {@code give-up-after}. Si trae
 *       {@code correct} y {@code review_reason} (el resultado sin IA) se devuelve como {@link AiUnavailable}, el
 *       respaldo que queda como sugerencia al rendirse; si no, como {@code Unavailable(AI_UNAVAILABLE)};</li>
 *   <li>200 con {@code correct} y {@code review_reason}: la sugerencia;</li>
 *   <li>409 {@code request_in_progress}: el primer pedido sigue en curso, se reintenta despues con la misma clave;</li>
 *   <li>401 o 403: un error de configuracion nuestro (scope o alta del cliente). No se renueva el token ni se
 *       repite el pedido: queda sin sugerencia al toque ({@code REJECTED}) y se loguea como ERROR;</li>
 *   <li>404 (the operation is disabled, or course ownership is unresolved or rejected under organization
 *       enforcement), any other 4xx, 5xx, timeout, connection failure or unusable 200: no suggestion (HU91-CA3).</li>
 * </ul>
 *
 * <p>Nunca escribe en el log el enunciado, la respuesta, la respuesta modelo ni lo que responde el Tema
 * 07: solo el resultado y el status. Cada pedido suma uno en {@value #REQUESTS_METRIC} con la etiqueta
 * {@code outcome}.</p>
 */
@Slf4j
@Component
public final class LlmCorrectionClient implements LlmCorrectionPort {

    /** Contador de los pedidos de sugerencia: el del puerto, para que el servicio sume en la misma serie. */
    public static final String REQUESTS_METRIC = LlmCorrectionPort.REQUESTS_METRIC;

    /** Etiqueta del contador con el resultado del pedido. */
    public static final String OUTCOME_TAG = LlmCorrectionPort.OUTCOME_TAG;

    /** El valor de la etiqueta cuando llego la sugerencia. */
    public static final String SUGGESTED_TAG = "suggested";

    /** El valor de la etiqueta cuando el pedido sigue en curso. */
    public static final String IN_PROGRESS_TAG = "in_progress";

    /** El header de la clave de idempotencia del contrato del Tema 07. */
    static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    /** El cliente hacia el Tema 07, apuntado al gateway. */
    private final RestClient restClient;

    /** Quien pide y guarda el token de servicio. */
    private final ServiceTokenProvider tokens;

    /** El path del corrector. */
    private final String path;

    /** El token que pide el corrector. */
    private final ServiceTokenGrant grant;

    /** Un contador por resultado, creados al arrancar para que la alerta tenga contra que comparar. */
    private final Map<String, Counter> outcomes = new HashMap<>();

    /**
     * Crea el cliente del puerto.
     *
     * @param client      el cliente {@code llmRestClient}
     * @param tokenProvider proveedor compartido de tokens
     * @param properties  el path, la audiencia y el scope del corrector
     * @param registry    donde se cuentan los pedidos
     */
    public LlmCorrectionClient(@Qualifier("llmRestClient") final RestClient client,
                     final ServiceTokenProvider tokenProvider,
                     final LlmClientProperties properties, final MeterRegistry registry) {
        this.restClient = client;
        this.tokens = tokenProvider;
        this.path = UriComponentsBuilder.fromUriString(properties.openAnswerPath())
                .replaceQueryParam(OrganizationGuard.ORGANIZATION_PARAM, "{organizationId}")
                .build().toUriString();
        this.grant = properties.grant();
        outcomes.put(SUGGESTED_TAG, registry.counter(REQUESTS_METRIC, OUTCOME_TAG, SUGGESTED_TAG));
        outcomes.put(IN_PROGRESS_TAG, registry.counter(REQUESTS_METRIC, OUTCOME_TAG, IN_PROGRESS_TAG));
        for (final Failure failure : Failure.values()) {
            outcomes.put(failure.tag(), registry.counter(REQUESTS_METRIC, OUTCOME_TAG, failure.tag()));
        }
    }

    @Override
    public Outcome suggest(final UUID organizationId, final UUID courseCohortId,
                           final OpenAnswerCorrectionRequest request, final UUID idempotencyKey) {
        Objects.requireNonNull(organizationId, "organizationId");
        Objects.requireNonNull(courseCohortId, "courseCohortId");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        try {
            final OpenAnswerCorrectionResponse correction = withToken(organizationId, token -> post(token, organizationId,
                    courseCohortId, request, idempotencyKey));
            return read(correction);
        } catch (ServiceTokenException | ServiceTokenUnavailableException ex) {
            log.warn("[HU91] No se pidio la sugerencia al Tema 07: {}", ex.getMessage());
            return unavailable(Failure.TOKEN);
        } catch (HttpClientErrorException.Conflict ex) {
            log.info("[HU91] El Tema 07 respondio 409: el pedido con esa clave sigue en curso");
            outcomes.get(IN_PROGRESS_TAG).increment();
            return new InProgress();
        } catch (HttpClientErrorException.NotFound ex) {
            log.info("[HU91] LLM returned 404: the route may be disabled or course ownership may be unresolved or "
                    + "rejected for the supplied organization");
            return unavailable(Failure.DISABLED);
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden ex) {
            log.error("[HU91] El gateway o el Tema 07 rechazaron nuestro token de servicio con {}: revisar el scope "
                    + "{} y el alta del cliente de servicio", status(ex.getStatusCode()), grant.scope());
            return unavailable(Failure.REJECTED);
        } catch (HttpClientErrorException.TooManyRequests ex) {
            log.info("[HU91] El corrector limito los pedidos: se reintentara en otro barrido");
            return unavailable(Failure.RATE_LIMITED);
        } catch (HttpClientErrorException ex) {
            log.warn("[HU91] El Tema 07 rechazo el pedido de sugerencia con {}", status(ex.getStatusCode()));
            return unavailable(Failure.CLIENT_ERROR);
        } catch (HttpServerErrorException ex) {
            log.warn("[HU91] El Tema 07 fallo con {}", status(ex.getStatusCode()));
            return unavailable(Failure.SERVER_ERROR);
        } catch (ResourceAccessException ex) {
            log.warn("[HU91] No se pudo llegar al Tema 07: {}", ex.getMostSpecificCause().getClass().getSimpleName());
            return unavailable(Failure.TRANSPORT);
        } catch (RestClientException ex) {
            log.warn("[HU91] La respuesta del Tema 07 no se puede leer: {}",
                    ex.getMostSpecificCause().getClass().getSimpleName());
            return unavailable(Failure.INVALID_RESPONSE);
        }
    }

    /**
     * HU91 - Interpreta una respuesta 200 del Tema 07.
     *
     * @param correction el cuerpo de la respuesta, o {@code null} si vino vacio
     * @return la sugerencia, el respaldo sin IA o la falla que corresponde
     */
    private Outcome read(final OpenAnswerCorrectionResponse correction) {
        if (correction == null) {
            log.warn("[HU91] El Tema 07 respondio la sugerencia con un cuerpo vacio");
            return unavailable(Failure.INVALID_RESPONSE);
        }
        final boolean hasVerdict = correction.correct() != null && correction.reviewReason() != null;
        // D19/D20: la IA debia corregir y no pudo (o un ai_outcome desconocido, que se trata igual). Llega
        // como 200, pero no es una sugerencia: no se guarda bajo la clave y se reintenta con la misma clave,
        // asi una falla tecnica nunca termina en una nota. No se loguea el motivo: el contrato no lo dice.
        // Si trae el veredicto sin IA, se devuelve como respaldo para usarlo al rendirse (HU91, respaldo lexico).
        if (AiOutcome.of(correction.aiOutcome()) == AiOutcome.UNAVAILABLE) {
            log.info("[HU91] El Tema 07 informo ai_outcome UNAVAILABLE: se reintenta con la misma clave");
            if (hasVerdict) {
                outcomes.get(Failure.AI_UNAVAILABLE.tag()).increment();
                return new AiUnavailable(correction);
            }
            // Avisos de IA: el corte de politica (4.70.0) viaja para que el profesor sepa que puede hacer.
            outcomes.get(Failure.AI_UNAVAILABLE.tag()).increment();
            return new Unavailable(Failure.AI_UNAVAILABLE, correction.unavailableReason());
        }
        if (!hasVerdict) {
            log.warn("[HU91] El Tema 07 respondio la sugerencia sin correct o sin review_reason");
            return unavailable(Failure.INVALID_RESPONSE);
        }
        outcomes.get(SUGGESTED_TAG).increment();
        return new Suggested(correction);
    }

    private OpenAnswerCorrectionResponse withToken(final UUID organizationId, final TokenCall call) {
        final String token = tokens.token(grant.audience(), List.of(grant.scope()), null, organizationId);
        return call.apply(token);
    }

    private OpenAnswerCorrectionResponse post(final String token, final UUID organizationId, final UUID courseCohortId,
                                              final OpenAnswerCorrectionRequest request, final UUID idempotencyKey) {
        return restClient.post()
                .uri(path, Map.of("courseCohortId", courseCohortId, "organizationId", organizationId))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(IDEMPOTENCY_KEY, idempotencyKey.toString())
                .header(IdentityHeaders.REQUEST_ID, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(OpenAnswerCorrectionResponse.class);
    }

    private Unavailable unavailable(final Failure failure) {
        outcomes.get(failure.tag()).increment();
        return new Unavailable(failure);
    }

    private static int status(final HttpStatusCode code) {
        return code.value();
    }

    /** La llamada al corrector, que recibe el token para el header {@code Authorization}. */
    @FunctionalInterface
    private interface TokenCall {

        /**
         * Hace la llamada.
         *
         * @param token el token de servicio
         * @return lo que respondio el Tema 07
         */
        OpenAnswerCorrectionResponse apply(String token);
    }
}
