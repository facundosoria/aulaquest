package ar.edu.utn.frc.tup.p4.jobs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Canario de la cadena de firma: comprueba que el micro resuelve el JWKS y ve
 * la rotacion de kid, sin validar el JWT localmente (eso lo hace el gateway).
 * Requiere @EnableScheduling. Nunca registra claves ni tokens, solo cuantas
 * claves vio y sus kids.
 */
@Component
public class JwksRefreshJob {

    /** Logger del job. */
    private static final Logger LOG = LoggerFactory.getLogger(JwksRefreshJob.class);

    /** Cliente HTTP hacia el endpoint de claves publicas. */
    private final RestClient http;

    /** URL del JWKS. */
    private final String jwksUrl;

    /** Ultimo resultado conocido. */
    private final AtomicReference<Status> status =
            new AtomicReference<>(new Status("never", 0, List.of(), null));

    /**
     * Crea el job.
     *
     * @param builder builder compartido de RestClient
     * @param url URL del JWKS, siempre a traves del gateway
     */
    public JwksRefreshJob(RestClient.Builder builder,
            @Value("${app.jwks-url}") String url) {
        this.http = builder.build();
        this.jwksUrl = url;
    }

    /** Relee el JWKS y actualiza el estado. Nunca propaga la excepcion. */
    @Scheduled(fixedDelayString = "${app.jwks-refresh-ms}")
    public void refresh() {
        if (jwksUrl == null || jwksUrl.isBlank()) {
            return;
        }
        try {
            Map<?, ?> jwks = http.get().uri(jwksUrl).retrieve().body(Map.class);
            Object rawKeys = jwks == null ? null : jwks.get("keys");
            List<?> keys = rawKeys instanceof List<?> list ? list : List.of();
            List<String> kids = keys.stream()
                    .filter(Map.class::isInstance)
                    .map(key -> String.valueOf(((Map<?, ?>) key).get("kid")))
                    .sorted()
                    .toList();
            status.set(new Status("ok", keys.size(), kids, Instant.now().toString()));
            LOG.info("JWKS ok keys={} kids={}", keys.size(), kids);
        } catch (RuntimeException exception) {
            LOG.warn("JWKS refresh failed url={}", jwksUrl, exception);
            Status previous = status.get();
            status.set(new Status("failed: " + exception.getMessage(),
                    previous.keyCount(), previous.kids(), previous.updatedAt()));
        }
    }

    /**
     * Devuelve el ultimo resultado conocido.
     *
     * @return estado del job
     */
    public Status currentStatus() {
        return status.get();
    }

    /**
     * Resultado de la ultima lectura del JWKS.
     *
     * @param result ok, never, o el motivo de la falla
     * @param keyCount cantidad de claves vistas
     * @param kids identificadores de clave
     * @param updatedAt instante de la ultima lectura exitosa
     */
    public record Status(String result, int keyCount, List<String> kids, String updatedAt) {
    }
}
