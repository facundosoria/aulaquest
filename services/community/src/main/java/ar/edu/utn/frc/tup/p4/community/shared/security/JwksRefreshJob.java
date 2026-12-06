package ar.edu.utn.frc.tup.p4.community.shared.security;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * JWKS canary: proves this service resolves the users-service
 * {@code .well-known/jwks.json} and notices {@code kid} rotation, without
 * validating the JWT locally (DEC-08: the gateway does). Documented exception
 * to R2: reading public keys is infrastructure bootstrap, so it goes straight to
 * {@code app.jwks-url}. Logs only the key count and kids, never key material.
 */
@Component
public class JwksRefreshJob {

    /** Response type of the JWKS document. */
    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() { };

    /** Logger of this job. */
    private static final Logger LOG = LoggerFactory.getLogger(JwksRefreshJob.class);

    /** Client used to read the JWKS document. */
    private final RestClient http;

    /** Where the JWKS document lives. */
    private final String jwksUrl;

    /** Outcome of the last refresh. */
    private final AtomicReference<Status> lastStatus =
            new AtomicReference<>(new Status("never", 0, List.of(), null));

    /**
     * Creates the job.
     * @param builder fresh client builder
     * @param url JWKS document URL
     */
    public JwksRefreshJob(final RestClient.Builder builder, @Value("${app.jwks-url}") final String url) {
        this.http = builder.build();
        this.jwksUrl = url;
    }

    /** Reads the JWKS document and records the outcome. */
    @Scheduled(fixedDelayString = "${app.jwks-refresh-ms:300000}")
    public void refresh() {
        try {
            final Map<String, Object> jwks = http.get().uri(jwksUrl).retrieve().body(MAP_TYPE);
            final Object keys = jwks == null ? null : jwks.get("keys");
            final List<?> list = keys instanceof List<?> l ? l : List.of();
            final List<String> kids = list.stream()
                    .filter(Map.class::isInstance)
                    .map(m -> String.valueOf(((Map<?, ?>) m).get("kid")))
                    .sorted()
                    .toList();
            lastStatus.set(new Status("ok", list.size(), kids, Instant.now().toString()));
            LOG.info("JWKS ok keys={} kids={}", list.size(), kids);
        } catch (RestClientException e) {
            LOG.warn("JWKS refresh failed url={} cause={}", jwksUrl, e.getClass().getSimpleName());
            final Status previous = lastStatus.get();
            lastStatus.set(new Status("failed", previous.keyCount(),
                    previous.kids(), previous.updatedAt()));
        }
    }

    /**
     * Last known outcome.
     * @return the current status
     */
    public Status status() {
        return lastStatus.get();
    }

    /**
     * Outcome of a JWKS refresh.
     * @param result {@code never}, {@code ok} or {@code failed}
     * @param keyCount number of keys last seen
     * @param kids sorted key ids last seen
     * @param updatedAt ISO instant of the last successful refresh, or null
     */
    public record Status(String result, int keyCount, List<String> kids, String updatedAt) {
    }
}
