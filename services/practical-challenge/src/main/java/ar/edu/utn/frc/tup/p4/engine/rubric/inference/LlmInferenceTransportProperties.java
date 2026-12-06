package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Peer connection settings, supplied by deployment rather than hard-coded.
 *
 * @param baseUrl absolute base URL of the peer, including any gateway prefix
 * @param serviceId legacy configuration identity; Gateway sets the trusted header
 * @param readTimeout maximum time to wait for one answer
 */
@ConfigurationProperties(prefix = "app.engine.grading.inference")
public record LlmInferenceTransportProperties(
        String baseUrl,
        @DefaultValue("practical-challenge-service") String serviceId,
        @DefaultValue("20s") Duration readTimeout) {

    /** Rejects an unusable endpoint instead of failing at request time. */
    public LlmInferenceTransportProperties {
        if (baseUrl == null || !baseUrl.startsWith("http")) {
            throw new IllegalArgumentException("app.engine.grading.inference.base-url must be an absolute URL");
        }
        if (serviceId == null || serviceId.isBlank()) {
            throw new IllegalArgumentException("app.engine.grading.inference.service-id is required");
        }
        if (readTimeout == null || readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("app.engine.grading.inference.read-timeout must be positive");
        }
    }
}
