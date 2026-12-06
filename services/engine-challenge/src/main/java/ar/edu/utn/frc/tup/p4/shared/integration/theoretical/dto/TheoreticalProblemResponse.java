package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * The stable code of a Tema 04 problem+json error.
 *
 * @param code stable error code
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TheoreticalProblemResponse(String code) {
}
