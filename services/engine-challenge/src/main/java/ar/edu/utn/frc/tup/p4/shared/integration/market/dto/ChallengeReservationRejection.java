package ar.edu.utn.frc.tup.p4.shared.integration.market.dto;

/**
 * Body of a refused Accounting reservation (4xx). Accounting reserves
 * nothing when it refuses, so there is nothing to release.
 *
 * @param reason stable refusal code, such as {@code INSUFFICIENT_LIVES}
 * @param message human-readable text, only for diagnostics
 */
public record ChallengeReservationRejection(String reason, String message) {
}
