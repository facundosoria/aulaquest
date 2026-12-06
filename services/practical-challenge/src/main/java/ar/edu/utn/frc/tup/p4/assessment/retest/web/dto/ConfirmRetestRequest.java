package ar.edu.utn.frc.tup.p4.assessment.retest.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Set;

/**
 * Confirms the grades of a finished batch, leaving out the attempts the professor does not want changed.
 *
 * @param excludedAttemptIds attempts of the batch to leave out; absent or empty to apply the whole batch
 */
@SuppressWarnings("PMD.CommentSize")
public record ConfirmRetestRequest(@JsonProperty("excluded_attempt_ids") Set<String> excludedAttemptIds) {
}
