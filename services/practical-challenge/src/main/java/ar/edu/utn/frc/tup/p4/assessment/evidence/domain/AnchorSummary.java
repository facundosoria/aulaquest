package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

import java.time.LocalDate;

/**
 * Per-day anchor status of the summary (CON-109).
 *
 * @param day the day
 * @param status {@code VERIFIED}, {@code MISMATCH} or {@code UNANCHORED}
 */
public record AnchorSummary(LocalDate day, String status) {
}
