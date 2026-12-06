package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Body of a review publication: the optional closing summary.
 *
 * @param summary the summary, or null
 */
public record ReviewPublishRequest(@JsonProperty("summary") String summary) {
}
