package ar.edu.utn.frc.tup.p4.platform.job;

import ar.edu.utn.frc.tup.p4.platform.job.dto.JwksStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Well-known (JWKS) job — proving that the microservice resolves
 * {@code .well-known/jwks.json} and detects key rotation.
 */
@Component
public class JwksRefreshJob {

    /** Logger instance for JWKS probing events. */
    private static final Logger LOG = LoggerFactory.getLogger(JwksRefreshJob.class);

    /** HTTP client used for querying the public keys endpoint. */
    private final RestClient http;

    /** Public JWKS endpoint URL. */
    private final String jwksUrl;

    /** Current atomic status of key resolution. */
    private final AtomicReference<JwksStatus> currentStatus =
            new AtomicReference<>(new JwksStatus("never", 0, List.of(), null));

    /**
     * Creates the JWKS refresh job. It shares the default scheduler pool with
     * expiration, openings and copy workers, so a hung endpoint must not hold
     * its thread. The bounded client is cloned, so the deadline stays local.
     * @param builder RestClient builder to derive this job's client from
     * @param configuredJwksUrl JWKS endpoint URL
     * @param timeoutMs connect and read deadline in milliseconds
     */
    public JwksRefreshJob(RestClient.Builder builder,
            @Value("${app.jwks-url:http://api-gateway:8080/.well-known/jwks.json}") String configuredJwksUrl,
            @Value("${app.jwks-timeout-ms:5000}") long timeoutMs) {
        if (timeoutMs <= 0) {
            throw new IllegalArgumentException(
                    "app.jwks-timeout-ms must be positive, came " + timeoutMs);
        }
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(timeoutMs));
        requestFactory.setReadTimeout(Duration.ofMillis(timeoutMs));
        this.http = builder.clone().requestFactory(requestFactory).build();
        this.jwksUrl = configuredJwksUrl;
    }

    /**
     * Periodically queries the JWKS endpoint to verify public key reachability.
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
            currentStatus.set(new JwksStatus("ok", keys.size(), kids, Instant.now().toString()));
            LOG.info("JWKS ok keys={} kids={}", keys.size(), kids);
        } catch (Exception e) {
            LOG.warn("JWKS refresh failed url={}", jwksUrl, e);
            JwksStatus previous = currentStatus.get();
            currentStatus.set(new JwksStatus("failed: " + e.getMessage(), previous.keyCount(),
                    previous.kids(), previous.updatedAt()));
        }
    }

    /**
     * Returns the latest JWKS inspection status.
     *
     * @return current status
     */
    public JwksStatus status() {
        return currentStatus.get();
    }
}
