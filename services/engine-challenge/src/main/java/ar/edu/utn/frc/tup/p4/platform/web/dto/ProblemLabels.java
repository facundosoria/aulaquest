package ar.edu.utn.frc.tup.p4.platform.web.dto;

/** Sanitized problem labels for a given HTTP status.
 * @param type stable type slug
 * @param title human-readable summary
 * @param detail fixed sanitized explanation
 */
public record ProblemLabels(String type, String title, String detail) {
}
