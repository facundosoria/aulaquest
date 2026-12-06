package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import java.time.Instant;

/**
 * The close of an attempt: when it stopped accepting work and why.
 *
 * @param closedAt when the attempt closed
 * @param reason SUBMIT or EXPIRED
 */
public record AttemptClose(Instant closedAt, SessionEndReason reason) {
}
