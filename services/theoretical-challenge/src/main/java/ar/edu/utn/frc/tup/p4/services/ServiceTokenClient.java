package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.ServiceTokenProperties;
import ar.edu.utn.frc.tup.p4.dtos.tokens.ServiceTokenRequest;
import ar.edu.utn.frc.tup.p4.dtos.tokens.ServiceTokenResponse;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pide y guarda el token {@code client_credentials} del servicio para llamar a otro micro (HU23).
 *
 * <p>Sigue el contrato {@code micro-to-micro-calls-with-a-service-token} vigente (el que paso Gateway el
 * 2026-10-09; el de SkillHub esta desactualizado):</p>
 * <ul>
 *   <li>el servicio nunca reenvia la identidad de quien lo llamo: pide su propio token, uno por destino;</li>
 *   <li>se pide por el gateway a {@value #TOKEN_PATH}, sin {@code Authorization}, con el cuerpo en
 *       snake_case y la {@code audience} del destino;</li>
 *   <li>se guarda en memoria por par (audiencia, scope) hasta {@code expires_in}, menos un margen: pedir
 *       uno por llamada suma un viaje y gasta el limite por IP del endpoint, que comparten los servicios
 *       de la misma red;</li>
 *   <li>no se reintenta: un 429 devuelve el {@code Retry-After} recibido para que quien nos llamo espere,
 *       y un 400 o 401 es un error de configuracion que no se arregla reintentando.</li>
 * </ul>
 *
 * <p>Si muchos pedidos encuentran el token vencido a la vez, sale uno solo: los demas esperan a que
 * llegue y lo usan. Asi un vencimiento no se convierte en una rafaga contra el limite.</p>
 *
 * <p>Nunca se escriben en el log el secreto ni el token.</p>
 */
@Slf4j
public class ServiceTokenClient {

    /** El endpoint del token en users-service, detras del gateway. */
    public static final String TOKEN_PATH = "/api/users/public/auth/token";

    /** La configuracion del cliente de servicio. */
    private final ServiceTokenProperties properties;

    /** El cliente apuntado al gateway, con los tiempos limite del token. */
    private final RestClient restClient;

    /** De donde sale la hora para saber si un token vencio. */
    private final Clock clock;

    /** Los tokens guardados, uno por destino y operacion. */
    private final Map<ServiceTokenGrant, CachedToken> tokens = new ConcurrentHashMap<>();

    /** Un candado por destino y operacion, para que un vencimiento haga un solo pedido. */
    private final Map<ServiceTokenGrant, Object> locks = new ConcurrentHashMap<>();

    /**
     * Crea el cliente del token.
     *
     * @param settings la configuracion del cliente de servicio
     * @param client   el cliente {@code serviceTokenRestClient}
     * @param time     el reloj del servicio
     */
    public ServiceTokenClient(final ServiceTokenProperties settings,
                              @Qualifier("serviceTokenRestClient") final RestClient client, final Clock time) {
        this.properties = settings;
        this.restClient = client;
        this.clock = time;
        if (!settings.hasSecret()) {
            log.warn("[HU23] app.client-secret esta vacio: no se puede pedir el token de servicio y las consultas "
                    + "a otros micros van a responder 503. En la plataforma lo deja el agente de Vault en app.env");
        }
    }

    /**
     * El token para el destino y la operacion, el guardado si todavia vale o uno nuevo.
     *
     * @param grant el destino y la operacion
     * @return el token, para {@code Authorization: Bearer}
     * @throws ServiceTokenException si no hay secreto, users-service lo rechazo o no respondio algo usable
     */
    public String token(final ServiceTokenGrant grant) {
        final CachedToken cached = tokens.get(grant);
        if (cached != null && cached.validAt(clock.instant())) {
            return cached.value();
        }
        synchronized (locks.computeIfAbsent(grant, key -> new Object())) {
            final CachedToken current = tokens.get(grant);
            if (current != null && current.validAt(clock.instant())) {
                return current.value();
            }
            final CachedToken fresh = request(grant);
            tokens.put(grant, fresh);
            return fresh.value();
        }
    }

    /**
     * Descarta el token guardado porque el destino lo rechazo con 401, para que el proximo sea nuevo.
     *
     * <p>Solo lo descarta si es el mismo que se uso: si otro pedido ya trajo uno nuevo, ese se conserva.</p>
     *
     * @param grant    el destino y la operacion
     * @param rejected el token que rechazo el destino
     */
    public void invalidate(final ServiceTokenGrant grant, final String rejected) {
        tokens.computeIfPresent(grant, (key, cached) -> cached.value().equals(rejected) ? null : cached);
    }

    private CachedToken request(final ServiceTokenGrant grant) {
        if (!properties.hasSecret()) {
            log.error("[HU23] No se pide el token de servicio para {}: app.client-secret esta vacio", grant.audience());
            throw new ServiceTokenException("falta el secreto del cliente de servicio", null);
        }
        final ServiceTokenResponse response = post(grant);
        if (response == null || response.accessToken() == null || response.accessToken().isBlank()
                || response.expiresIn() <= 0) {
            log.warn("[HU23] users-service respondio el token de servicio para {} sin access_token o sin expires_in",
                    grant.audience());
            throw new ServiceTokenException("la respuesta del token no trae access_token ni expires_in", null);
        }
        final Instant expiresAt = clock.instant()
                .plusSeconds(response.expiresIn())
                .minus(properties.refreshMargin());
        return new CachedToken(response.accessToken(), expiresAt);
    }

    private ServiceTokenResponse post(final ServiceTokenGrant grant) {
        try {
            return restClient.post()
                    .uri(TOKEN_PATH)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(ServiceTokenRequest.clientCredentials(properties.clientId(), properties.clientSecret(),
                            grant.scope(), grant.audience()))
                    .retrieve()
                    .body(ServiceTokenResponse.class);
        } catch (HttpClientErrorException.TooManyRequests ex) {
            final Duration wait = retryAfter(ex.getResponseHeaders());
            log.warn("[HU23] El endpoint del token respondio 429: se pide esperar {}", wait);
            throw new ServiceTokenException("el endpoint del token pidio esperar", wait, ex);
        } catch (HttpClientErrorException ex) {
            log.error("[HU23] users-service rechazo el pedido del token de servicio para {} con {}: revisar "
                            + "app.client-id, app.client-secret y que el registro de la plataforma declare el scope {}",
                    grant.audience(), ex.getStatusCode().value(), grant.scope());
            throw new ServiceTokenException("users-service rechazo el pedido del token", ex);
        } catch (RestClientException ex) {
            log.warn("[HU23] No se pudo pedir el token de servicio para {}: {}", grant.audience(), detail(ex));
            throw new ServiceTokenException("no se pudo pedir el token", ex);
        }
    }

    /**
     * El {@code Retry-After} en segundos que mando el endpoint del token.
     *
     * @param headers los headers del 429
     * @return la espera pedida, o null si no vino o no es un numero de segundos positivo
     */
    private static Duration retryAfter(final HttpHeaders headers) {
        final String value = headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (value == null) {
            return null;
        }
        try {
            final long seconds = Long.parseLong(value.trim());
            return seconds > 0 ? Duration.ofSeconds(seconds) : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String detail(final RestClientException failure) {
        if (failure instanceof HttpStatusCodeException status) {
            return Integer.toString(status.getStatusCode().value());
        }
        return failure.getMostSpecificCause().getClass().getSimpleName();
    }

    /**
     * Un token guardado y hasta cuando se usa.
     *
     * @param value     el token
     * @param expiresAt desde cuando se deja de usar: el vencimiento menos el margen
     */
    private record CachedToken(String value, Instant expiresAt) {

        boolean validAt(final Instant now) {
            return now.isBefore(expiresAt);
        }

        @Override
        public String toString() {
            return "CachedToken[value=****, expiresAt=" + expiresAt + "]";
        }
    }
}
