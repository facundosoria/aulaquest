package ar.edu.utn.frc.tup.p4.authoring.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One operation of the proposal returned for review.
 * @param operation kind of file change
 * @param path normalized repository relative path
 * @param beforeSha256 hash in the snapshot, null for CREATE
 * @param afterContent final content, null for DELETE
 */
public record AuthoringChangeResponse(
        @JsonProperty("operation") String operation,
        @JsonProperty("path") String path,
        @JsonProperty("before_sha256") String beforeSha256,
        @JsonProperty("after_content") String afterContent) {
}
