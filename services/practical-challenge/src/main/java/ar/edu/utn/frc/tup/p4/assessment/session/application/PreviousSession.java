package ar.edu.utn.frc.tup.p4.assessment.session.application;

import java.util.UUID;

/**
 * The session of the attempt that came before the one just opened.
 *
 * @param id the previous session
 * @param installId the installation it was paired from
 * @param deviceKeyId the device key it was paired with
 * @param superseded true when it was still active and this exchange replaced it
 */
public record PreviousSession(UUID id, UUID installId, String deviceKeyId, boolean superseded) {
}
