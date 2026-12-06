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
 * Well-known (JWKS) job — optional but recommended.
 *
 * <p>Purpose: prove that this micro resolves the {@code .well-known/jwks.json}
 * of users-service and detects {@code kid} rotation without validating the
 * JWT locally (the gateway is responsible for that). If the active
 * {@code kid} changes and this job does not see it, the gateway will not see
 * it either: it is the canary of the signing chain.</p>
 *
 * <p>Documented exception: this read is infrastructure bootstrap (public
 * keys), NOT a business call, which is why it goes DIRECTLY to
 * {@code app.jwks-url} and not through the gateway. Everything else keeps
 * going through {@code GATEWAY_URL} without exception.</p>
 *
 * <p>Requires {@code @EnableScheduling} on the {@code Application} class.
 * Never logs keys or tokens: only the key count and the list of kids.</p>
 */
@Component
public class JwksRefreshJob {

    /**
     * Logger for this job.
     */
    private static final Logger LOG = LoggerFactory.getLogger(JwksRefreshJob.class);

    /**
     * HTTP client used to fetch the JWKS document.
     */
    private final RestClient http;

    /**
     * URL of the users-service JWKS endpoint.
     */
    private final String jwksUrl;

    /**
     * Latest known status of the JWKS canary.
     */
    private final AtomicReference<Status> statusRef =
            new AtomicReference<>(new Status("never", 0, List.of(), null));

    /**
     * Builds the job with its own HTTP client and configured JWKS URL.
     *
     * @param builder shared {@link RestClient.Builder}
     * @param jwksUrlProperty the users-service JWKS endpoint
     */
    public JwksRefreshJob(RestClient.Builder builder,
            @Value("${app.jwks-url:http://users-service:8082/.well-known/jwks.json}") String jwksUrlProperty) {
        this.http = builder.build();
        this.jwksUrl = jwksUrlProperty;
    }

    /**
     * Refreshes the JWKS canary status on a fixed delay.
     */
    @Scheduled(fixedDelayString = "${app.jwks-refresh-ms:300000}")
    public void refresh() {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> jwks = http.get().uri(jwksUrl).retrieve().body(Map.class);
            List<?> keys = jwks == null ? List.of() : (List<?>) jwks.getOrDefault("keys", List.of());
            List<String> kids = keys.stream()
                    .filter(Map.class::isInstance)
                    .map(m -> String.valueOf(((Map<?, ?>) m).get("kid")))
                    .sorted().toList();
            statusRef.set(new Status("ok", keys.size(), kids, Instant.now().toString()));
            LOG.info("JWKS ok keys={} kids={}", keys.size(), kids);
        } catch (RuntimeException e) {
            LOG.warn("JWKS refresh failed url={}", jwksUrl, e);
            Status previous = statusRef.get();
            statusRef.set(new Status("failed: " + e.getMessage(), previous.keyCount(),
                    previous.kids(), previous.updatedAt()));
        }
    }

    /**
     * Returns the latest known JWKS canary status.
     *
     * @return the current {@link Status}
     */
    public Status status() {
        return statusRef.get();
    }

    /**
     * Snapshot of the JWKS canary outcome.
     *
     * @param result "ok", "never", or "failed: &lt;message&gt;"
     * @param keyCount number of keys seen in the last successful refresh
     * @param kids sorted list of key ids seen in the last successful refresh
     * @param updatedAt timestamp of the last successful refresh, or {@code null}
     */
    public record Status(String result, int keyCount, List<String> kids, String updatedAt) {
    }
}
