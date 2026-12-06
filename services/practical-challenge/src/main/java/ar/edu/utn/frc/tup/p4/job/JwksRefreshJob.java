package ar.edu.utn.frc.tup.p4.job;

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
 * well-known (JWKS) job. It shows that the microservice resolves the
 * users-service `.well-known/jwks.json` and detects `kid` rotation
 * without validating the JWT locally (DEC-08: the gateway does that).
 * Exception to R2: public keys are infrastructure bootstrap, so it
 * goes DIRECTLY to `app.jwks-url`.
 */
@Component
public class JwksRefreshJob {

    /**
     * Job logger.
     */
    private static final Logger LOG = LoggerFactory.getLogger(JwksRefreshJob.class);

    /**
     * HTTP client without baseUrl (the JWKS URL is absolute).
     */
    private final RestClient http;

    /**
     * Absolute URL of the JWKS well-known.
     */
    private final String jwksUrl;

    /**
     * Last known JWKS status.
     */
    private final AtomicReference<Status> lastStatus =
            new AtomicReference<>(new Status("never", 0, List.of(), null));

    /**
     * Whether the internal demo mode is on: nothing external is called then.
     */
    @Value("${app.demo.enabled:false}")
    private boolean demoMode;

    /**
     * Creates the job pointed at the users-service well-known.
     * @param builder RestClient builder
     * @param url absolute JWKS URL
     */
    public JwksRefreshJob(RestClient.Builder builder,
            @Value("${app.jwks-url:http://users-service:8082/.well-known/jwks.json}") String url) {
        this.http = builder.build();
        this.jwksUrl = url;
    }

    /**
     * Refreshes the status by reading the public JWKS.
     */
    @Scheduled(fixedDelayString = "${app.jwks-refresh-ms:300000}")
    public void refresh() {
        if (demoMode) {
            return;
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> jwks = http.get().uri(jwksUrl).retrieve().body(Map.class);
            List<?> keys = jwks == null ? List.of() : (List<?>) jwks.getOrDefault("keys", List.of());
            List<String> kids = keys.stream()
                    .filter(Map.class::isInstance)
                    .map(m -> String.valueOf(((Map<?, ?>) m).get("kid")))
                    .sorted().toList();
            lastStatus.set(new Status("ok", keys.size(), kids, Instant.now().toString()));
            LOG.info("JWKS ok keys={} kids={}", keys.size(), kids);
        } catch (Exception e) {
            LOG.warn("JWKS refresh failed ({})", e.getClass().getSimpleName());
            Status previous = lastStatus.get();
            lastStatus.set(new Status("failure: " + e.getClass().getSimpleName(), previous.count(),
                    previous.kids(), previous.updatedAt()));
        }
    }

    /**
     * Returns the last known status.
     * @return the JWKS status
     */
    public Status status() {
        return lastStatus.get();
    }

    /**
     * Result of a JWKS refresh.
     * @param result ok or the failure reason
     * @param count number of published keys
     * @param kids the key identifiers
     * @param updatedAt timestamp of the last refresh
     */
    public record Status(String result, int count, List<String> kids, String updatedAt) {
    }
}
