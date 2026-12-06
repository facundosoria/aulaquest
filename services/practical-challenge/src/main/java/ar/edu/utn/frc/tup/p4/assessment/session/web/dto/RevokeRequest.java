package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Body of the revocation of a session.
 * @param reason why the session is revoked, between 5 and 500 characters
 */
@Schema(description = "Revocation of a session")
public record RevokeRequest(@Schema(example = "Reported lost laptop") String reason) {
}
