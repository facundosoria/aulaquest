package ar.edu.utn.frc.tup.p4.assessment.session.application;

/**
 * What a successful exchange of a pairing code reveals: the attempt it was issued
 * for and the student it was issued to.
 *
 * @param attemptId the attempt the code opens
 * @param studentId the student the code was issued to
 */
public record ConsumedPairingCode(String attemptId, String studentId) {
}
