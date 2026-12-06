package ar.edu.utn.frc.tup.p4.common.integration;

import io.micrometer.observation.ObservationRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Hands out RestClient builders that propagate traceparent: the one managed
 * by Spring Boot when present, otherwise a plain one with the registry.
 */
@Component
@RequiredArgsConstructor
public class ManagedRestClientBuilders {

    /** Builder managed by Spring Boot, absent without its module. */
    private final ObjectProvider<RestClient.Builder> builders;

    /** Registry that turns each call into an observation with traceparent. */
    private final ObjectProvider<ObservationRegistry> observations;

    /**
     * Returns a new builder for one outbound client.
     *
     * @return a builder already wired to the observation registry
     */
    public RestClient.Builder create() {
        RestClient.Builder builder = builders.getIfAvailable(RestClient::builder);
        observations.ifAvailable(builder::observationRegistry);
        return builder;
    }
}
