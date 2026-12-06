package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.UUID;

/**
 * Exact preview acknowledged by the creator, not an editable replacement prompt.
 * @param rubricVersionId currently selected immutable rubric identity
 * @param previewSha256 fingerprint returned by the private preview
 */
public record LlmGradingPromptApprovalRequest(
        @NotNull @JsonProperty("rubric_version_id") UUID rubricVersionId,
        @NotNull @Pattern(regexp = "[a-f0-9]{64}") @JsonProperty("preview_sha256") String previewSha256) {
}
