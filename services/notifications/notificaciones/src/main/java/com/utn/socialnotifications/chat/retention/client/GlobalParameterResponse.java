package com.utn.socialnotifications.chat.retention.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Payload representing a global configuration parameter (G06).
 *
 * @param key parameter identifier (e.g. PAR-16).
 * @param value configured parameter value.
 * @param unit explicit unit of the parameter (e.g. YEARS, DAYS).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record GlobalParameterResponse(
        @JsonProperty("key") String key,
        @JsonProperty("value") String value,
        @JsonProperty("unit") String unit
) {
}
