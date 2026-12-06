package ar.edu.utn.frc.tup.p4.tutor.domain;

import java.time.Instant;

/** Selects reservation metadata without requesting literal exchange content.
 * @param fromTs inclusive reservation timestamp, or null
 * @param toTs exclusive reservation timestamp, or null
 * @param outcome exact local outcome, or null
 */
public record TutorEvidenceSelection(Instant fromTs, Instant toTs, TutorInteractionOutcome outcome) {
}
