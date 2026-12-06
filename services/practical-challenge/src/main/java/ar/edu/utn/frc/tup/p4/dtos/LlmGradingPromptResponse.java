package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * Private creator-only preview with explicit future-attempt placeholders.
 * @param rubricVersionId reviewed immutable content
 * @param promptTemplateVersion pinned platform policy identity
 * @param previewSha256 fingerprint to acknowledge, not the inference request hash
 * @param systemInstructions fixed platform policy shared with inference
 * @param inputJson saved rubric and guidance, with future-attempt placeholders
 * @param outputSchemaJson shared response schema, with future file-path tokens
 * @param editableInstructions rules in force that the teacher may rewrite: their own text or the platform's
 *        editable rules, never the fixed contract
 * @param defaultInstructions platform's editable rules, to restore and to recognize the default text
 * @param approvalStatus PENDING or APPROVED for this exact preview
 * @param approvedBy authenticated creator, null when pending
 * @param approvedAt first acknowledgement time, null when pending
 */
@SuppressWarnings("PMD.CommentSize")
public record LlmGradingPromptResponse(
        @JsonProperty("rubric_version_id") UUID rubricVersionId,
        @JsonProperty("prompt_template_version") String promptTemplateVersion,
        @JsonProperty("preview_sha256") String previewSha256,
        @JsonProperty("system_instructions") String systemInstructions,
        @JsonProperty("input_json") String inputJson,
        @JsonProperty("output_schema_json") String outputSchemaJson,
        @JsonProperty("editable_instructions") String editableInstructions,
        @JsonProperty("default_instructions") String defaultInstructions,
        @JsonProperty("approval_status") String approvalStatus,
        @JsonProperty("approved_by") String approvedBy,
        @JsonProperty("approved_at") Instant approvedAt) {

    @Override
    public String toString() {
        return "LlmGradingPromptResponse[rubricVersionId=" + rubricVersionId + ", approvalStatus=" + approvalStatus + "]";
    }
}
