package ar.edu.utn.frc.tup.p4.platform.stubs.dto;

/** @param motivo rejection reason
 * @param detalle human-readable rejection detail
 */
public record AttemptOpeningRejectionResponse(String motivo, String detalle) {
}
