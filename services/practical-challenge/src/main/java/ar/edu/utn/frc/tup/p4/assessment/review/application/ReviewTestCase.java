package ar.edu.utn.frc.tup.p4.assessment.review.application;

/**
 * One test of the correction, as the reviewer screen lists it.
 *
 * @param name the safe display name of the case
 * @param status PASSED, FAILED, SKIPPED or UNKNOWN
 * @param durationMs measured duration, or null when the runner did not report it
 * @param message a safe failure hint, or null
 */
public record ReviewTestCase(String name, String status, Long durationMs, String message) {
}
