package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.configs.EngineClientProperties;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import ar.edu.utn.frc.tup.p4.services.ChallengeOriginPort;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Pide al Motor el contexto de autoria de un desafio teorico antes de su primer contenido.
 *
 * <p>{@code GET /api/engine-challenge/challenges/{id}/theoretical-authoring-context?organization_id=} con el token
 * de servicio {@code challenges.catalog.read} para la audiencia {@code engine-challenge-service}: el mismo contrato
 * que ya usa el servicio de practicos con {@code practical-authoring-context}. El Motor responde 404 a un desafio
 * desconocido, de otra organizacion, que no es teorico o que esta archivado.</p>
 *
 * <p>Un 404 del Motor es "no existe el desafio", igual que el 404 de otra organizacion, para no revelar si el id
 * existe. Tambien seria 404 un Motor desplegado sin esta ruta: por eso el 404 queda en el log.</p>
 *
 * <p>Nunca se acepta por defecto: si el Motor no responde, rechaza el token o responde algo que no se puede usar,
 * la composicion es 503.</p>
 */
@Slf4j
@Component
@Profile("!test")
public final class EngineChallengeClient implements ChallengeOriginPort {

    /** La clave de {@code params} con el estado HTTP que respondio el Motor, si respondio. */
    static final String UPSTREAM_STATUS = "upstreamStatus";

    /** El estado del Motor que admite componer un contenido desde un agente. */
    private static final String DRAFT = "DRAFT";

    /** El tipo que tiene que tener el desafio en el Motor. */
    private static final String THEORETICAL = "THEORETICAL";

    /** El mensaje del 503. */
    private static final String UNAVAILABLE_MESSAGE = "el motor no pudo confirmar el desafio; reintenta en unos segundos";
    /** La clave de {@code params} que nombra la dependencia caida. */
    private static final String DEPENDENCY = "dependency";
    /** La dependencia de este cliente. */
    private static final String ENGINE = "engine";

    /** Cliente HTTP hacia el Motor por el gateway. */
    private final RestClient restClient;
    /** Emisor del token propio del servicio. */
    private final ServiceTokenProvider tokens;
    /** Path del contexto de autoria, con la organizacion. */
    private final String path;
    /** Audiencia y scope del token. */
    private final ServiceTokenGrant grant;

    /**
     * Crea el cliente del puerto.
     *
     * @param client        cliente HTTP hacia el Motor
     * @param tokenProvider proveedor compartido de tokens de servicio
     * @param properties    path, audiencia y scope del contrato del Motor
     */
    public EngineChallengeClient(@Qualifier("engineRestClient") final RestClient client,
                                 final ServiceTokenProvider tokenProvider, final EngineClientProperties properties) {
        this.restClient = client;
        this.tokens = tokenProvider;
        this.path = UriComponentsBuilder.fromUriString(properties.authoringPath())
                .queryParam("organization_id", "{organizationId}").build().toUriString();
        this.grant = properties.grant();
    }

    @Override
    public UUID confirmFirstClaim(final UUID organizationId, final UUID challengeId, final String teacherId,
                                  final UUID requestedCohort) {
        final AuthoringContext context = fetch(organizationId, challengeId);
        final UUID cohort = context.courseCohortId();
        // Sin curso el desafio es de su autor en el Motor, la misma regla que aplica el Motor.
        if (cohort == null && !sameUser(context.authorId(), teacherId)) {
            throw notFound(challengeId, null);
        }
        if (requestedCohort != null && !requestedCohort.equals(cohort)) {
            throw new TheoryException(TheoryErrorCode.THEORY_CONTENT_COURSE_COHORT_MISMATCH,
                    CourseCohortBinding.MISMATCH);
        }
        return cohort;
    }

    @Override
    public void requireDraft(final UUID organizationId, final UUID challengeId) {
        final AuthoringContext context = fetch(organizationId, challengeId);
        if (!DRAFT.equals(context.status())) {
            // Un estado ausente o desconocido tampoco es DRAFT: se rechaza, no se asume.
            throw new TheoryException(TheoryErrorCode.CONFLICT, "challenge_id: agent.challenge_not_draft");
        }
    }

    private AuthoringContext fetch(final UUID organizationId, final UUID challengeId) {
        final AuthoringContext context;
        try {
            final String token = tokens.token(grant.audience(), List.of(grant.scope()), null, organizationId);
            context = restClient.get()
                    .uri(path, Map.of("id", challengeId, "organizationId", organizationId))
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).accept(MediaType.APPLICATION_JSON)
                    .retrieve().body(AuthoringContext.class);
        } catch (HttpClientErrorException.NotFound ex) {
            log.warn("El Motor respondio 404 al desafio {}", challengeId);
            throw notFound(challengeId, ex);
        } catch (ServiceTokenException | ServiceTokenUnavailableException | RestClientException ex) {
            throw unavailable(challengeId, ex);
        }
        if (context == null || !challengeId.equals(context.challengeId()) || !THEORETICAL.equals(context.type())) {
            throw unavailable(challengeId, null);
        }
        return context;
    }

    private static boolean sameUser(final UUID authorId, final String teacherId) {
        return authorId != null && authorId.toString().equalsIgnoreCase(Objects.toString(teacherId, ""));
    }

    private static TheoryException notFound(final UUID challengeId, final Exception cause) {
        // El mismo mensaje que el 404 de un desafio de otra organizacion: no revela si el id existe.
        return new TheoryException(TheoryErrorCode.NOT_FOUND, "no existe el desafio " + challengeId, Map.of(), cause);
    }

    /**
     * El 503. Si el Motor llego a responder, su estado va en {@code params.upstreamStatus} (camelCase, como fija el
     * contrato de errores de la issue #93): un 401/403 es configuracion y no se arregla reintentando, un 5xx es una
     * caida, y sin estado el Motor no respondio o Identidad no emitio el token.
     *
     * @param challengeId el desafio
     * @param cause       la falla, o null si la respuesta no se pudo usar
     * @return el 503
     */
    private static TheoryException unavailable(final UUID challengeId, final Exception cause) {
        final Map<String, Object> params = new LinkedHashMap<>();
        params.put(DEPENDENCY, ENGINE);
        String detail = cause == null ? "respuesta inusable" : cause.getClass().getSimpleName();
        if (cause instanceof RestClientResponseException response) {
            final int status = response.getStatusCode().value();
            params.put(UPSTREAM_STATUS, status);
            detail = "HTTP " + status + " (" + detail + ")";
        }
        log.warn("No se pudo confirmar el desafio {} en el Motor: {}", challengeId, detail);
        return new TheoryException(TheoryErrorCode.SERVICE_UNAVAILABLE, UNAVAILABLE_MESSAGE, params, cause);
    }

    /**
     * Lo que se lee del contexto de autoria del Motor.
     *
     * @param challengeId    el desafio
     * @param authorId       el autor en el Motor
     * @param type           el tipo del desafio
     * @param status         el estado del desafio en el Motor
     * @param courseCohortId la cohorte del desafio, o null si no tiene curso
     */
    private record AuthoringContext(@JsonProperty("challenge_id") UUID challengeId,
                                    @JsonProperty("author_id") UUID authorId,
                                    @JsonProperty("type") String type,
                                    @JsonProperty("status") String status,
                                    @JsonProperty("course_cohort_id") UUID courseCohortId) {
    }
}
