package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Where the code of an attempt came from, as an estimate over the characters the edits added. It says how the text
 * appeared, never who wrote it.
 *
 * @param attemptId the attempt read
 * @param estimated always true: the figures are attributed by timing, not observed
 * @param typedChars characters that appeared as typing, including text moved inside the editor
 * @param pastedChars characters that appeared next to an outside paste or insertion
 * @param aiSimilarChars characters that appeared next to a paste that resembles a tutor response
 * @param unexplainedChars characters of one large edit that no paste explains
 * @param agentAppliedChars characters an agent edit added, which nobody typed or pasted
 * @param totalChars the five figures added up
 */
@SuppressWarnings("PMD.CommentSize")
public record CodeProvenanceResponse(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("estimated") boolean estimated,
        @JsonProperty("typed_chars") long typedChars,
        @JsonProperty("pasted_chars") long pastedChars,
        @JsonProperty("ai_similar_chars") long aiSimilarChars,
        @JsonProperty("unexplained_chars") long unexplainedChars,
        @JsonProperty("agent_applied_chars") long agentAppliedChars,
        @JsonProperty("total_chars") long totalChars) {
}
