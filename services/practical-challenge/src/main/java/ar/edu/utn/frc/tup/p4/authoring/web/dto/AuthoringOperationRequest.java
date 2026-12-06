package ar.edu.utn.frc.tup.p4.authoring.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * Body of a new authoring operation; the draft limits live in the service
 * validator and answer 422.
 * @param instruction the professor instruction
 * @param baseRevision the revision the front saw
 * @param draftFiles the complete unsaved draft, or null for the saved template
 */
public record AuthoringOperationRequest(
        @NotBlank @JsonProperty("instruction") String instruction,
        @JsonProperty("base_revision") String baseRevision,
        @Valid @JsonProperty("draft_files") List<@NotNull AuthoringDraftFileRequest> draftFiles) {
}
