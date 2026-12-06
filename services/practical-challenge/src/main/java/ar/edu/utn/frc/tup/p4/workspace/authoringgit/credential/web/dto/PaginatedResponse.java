package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/**
 * Collection envelope of the profile API, matching the frontend
 * {@code PaginatedResponse}.
 *
 * @param data the page items
 * @param pagination the page metadata
 * @param success always {@code true} on a success response
 * @param timestamp server instant
 * @param <T> item type
 */
@SuppressWarnings({"PMD.CommentSize"})
public record PaginatedResponse<T>(
        @JsonProperty("data") List<T> data,
        @JsonProperty("pagination") PaginationResponse pagination,
        @JsonProperty("success") boolean success,
        @JsonProperty("timestamp") Instant timestamp) {

    /**
     * Builds a successful collection envelope.
     * @param data the page items
     * @param pagination the page metadata
     * @param timestamp server instant
     * @param <T> item type
     * @return the envelope
     */
    public static <T> PaginatedResponse<T> of(List<T> data, PaginationResponse pagination, Instant timestamp) {
        return new PaginatedResponse<>(data, pagination, true, timestamp);
    }
}
