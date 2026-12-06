package ar.edu.utn.frc.tup.p4.authoring.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;

/**
 * One file of the complete unsaved draft. The size and path rules live in
 * the service validator, so a limit violation answers 422, never 400.
 * @param path repository relative path
 * @param content exact UTF-8 content, including empty files
 */
public record AuthoringDraftFileRequest(
        @NotNull @JsonProperty("path") String path,
        @NotNull @JsonProperty("content") String content) {
}
