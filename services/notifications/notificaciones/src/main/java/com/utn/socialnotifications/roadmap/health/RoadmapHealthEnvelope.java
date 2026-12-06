package com.utn.socialnotifications.roadmap.health;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

/**
 * Standard Roadmap envelope around the student health snapshot.
 *
 * @param data health snapshot.
 * @param message optional human-readable message.
 * @param success whether the operation succeeded.
 * @param timestamp moment Roadmap produced the envelope.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RoadmapHealthEnvelope(
        RoadmapHealthResponse data,
        String message,
        Boolean success,
        Instant timestamp) {
}
