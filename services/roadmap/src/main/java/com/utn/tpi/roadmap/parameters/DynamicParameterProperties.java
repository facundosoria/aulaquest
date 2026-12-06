package com.utn.tpi.roadmap.parameters;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.Objects;

/** Dynamic parameter integration configuration.
 * @param httpTimeout bounded duration of each startup HTTP operation
 */
@ConfigurationProperties(prefix = "app.parameters")
public record DynamicParameterProperties(@DefaultValue("2s") Duration httpTimeout) {

    /** Rejects invalid HTTP configuration. */
    public DynamicParameterProperties {
        Objects.requireNonNull(httpTimeout, "httpTimeout");
        if (httpTimeout.isNegative() || httpTimeout.isZero()) {
            throw new IllegalArgumentException("app.parameters.http-timeout must be positive");
        }
    }
}
