package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Single-object envelope of the profile API, matching the frontend
 * {@code ApiResponse}.
 *
 * @param data the payload
 * @param success always {@code true} on a success response
 * @param timestamp server instant
 * @param <T> payload type
 */
@SuppressWarnings({"PMD.CommentSize"})
public record ApiResponse<T>(
        @JsonProperty("data") T data,
        @JsonProperty("success") boolean success,
        @JsonProperty("timestamp") Instant timestamp) {

    /**
     * Builds a successful envelope.
     * @param data the payload
     * @param timestamp server instant
     * @param <T> payload type
     * @return the envelope
     */
    public static <T> ApiResponse<T> of(T data, Instant timestamp) {
        return new ApiResponse<>(data, true, timestamp);
    }
}
