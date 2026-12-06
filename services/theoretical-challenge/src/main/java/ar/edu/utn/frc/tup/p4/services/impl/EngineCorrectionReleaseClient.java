package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.StudentCorrectionReleaseProperties;
import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import ar.edu.utn.frc.tup.p4.services.StudentCorrectionReleasePort;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * HU74 - Cliente del {@link StudentCorrectionReleasePort}: lee del Motor, por el gateway, la liberacion de la
 * correccion del desafio y si la de este intento ya es visible para el alumno.
 *
 * <p>Usa el mismo cliente HTTP del Motor ({@code engineRestClient}, con sus tiempos limite acotados) y el token de
 * servicio propio con la organizacion del intento, igual que {@link EngineChallengeClient}. Nunca el token del
 * navegador.</p>
 *
 * <p>Falla cerrado: un tiempo limite, un 403 o 404, un token que no se pudo emitir, un cuerpo de otro intento, una
 * liberacion desconocida o sin {@code correction_visible} devuelven {@link Decision#WITHHELD}.</p>
 */
@Slf4j
@Component
@Profile("!test")
public final class EngineCorrectionReleaseClient implements StudentCorrectionReleasePort {

    /** Cliente HTTP hacia el Motor por el gateway. */
    private final RestClient restClient;
    /** Emisor del token propio del servicio. */
    private final ServiceTokenProvider tokens;
    /** Path de la decision. */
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
    public EngineCorrectionReleaseClient(@Qualifier("engineRestClient") final RestClient client,
                                         final ServiceTokenProvider tokenProvider,
                                         final StudentCorrectionReleaseProperties properties) {
        this.restClient = client;
        this.tokens = tokenProvider;
        this.path = properties.path();
        this.grant = properties.grant();
    }

    @Override
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public Decision decision(final UUID organizationId, final UUID challengeId, final UUID attemptId) {
        final ReleaseBody body;
        try {
            final String token = tokens.token(grant.audience(), List.of(grant.scope()), null, organizationId);
            body = restClient.get()
                    .uri(path, Map.of("challengeId", challengeId, "attemptId", attemptId))
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).accept(MediaType.APPLICATION_JSON)
                    .retrieve().body(ReleaseBody.class);
        } catch (RuntimeException ex) {
            // Cualquier falla del token, de la red o del cuerpo deja la correccion oculta: nunca se abre por defecto.
            log.warn("[HU74] El Motor no confirmo la liberacion de la correccion del intento {}: {}", attemptId,
                    detail(ex));
            return Decision.WITHHELD;
        }
        if (body == null || !attemptId.equals(body.attemptId()) || !challengeId.equals(body.challengeId())
                || body.correctionVisible() == null) {
            log.warn("[HU74] El Motor respondio una liberacion que no corresponde al intento {}", attemptId);
            return Decision.WITHHELD;
        }
        final CorrectionRelease release = parse(body.correctionRelease());
        if (release == null) {
            return Decision.WITHHELD;
        }
        // NEVER nunca muestra la correccion, aunque el Motor dijera lo contrario.
        return new Decision(release, release != CorrectionRelease.NEVER && body.correctionVisible());
    }

    private static CorrectionRelease parse(final String raw) {
        if (raw == null) {
            log.warn("[HU74] El Motor respondio sin correction_release");
            return null;
        }
        try {
            return CorrectionRelease.valueOf(raw);
        } catch (IllegalArgumentException ex) {
            log.warn("[HU74] El Motor respondio una liberacion desconocida: {}", raw);
            return null;
        }
    }

    private static String detail(final RuntimeException failure) {
        if (failure instanceof RestClientResponseException response) {
            return "HTTP " + response.getStatusCode().value();
        }
        return failure.getClass().getSimpleName();
    }

    /**
     * Lo que se lee de la decision del Motor.
     *
     * @param attemptId         el intento
     * @param challengeId       el desafio
     * @param correctionRelease {@code ON_PASS}, {@code AFTER_NODE_CLOSE} o {@code NEVER}
     * @param correctionVisible si la correccion de este intento ya es visible
     */
    private record ReleaseBody(@JsonProperty("attempt_id") UUID attemptId,
                               @JsonProperty("challenge_id") UUID challengeId,
                               @JsonProperty("correction_release") String correctionRelease,
                               @JsonProperty("correction_visible") Boolean correctionVisible) {
    }
}
