package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import java.util.Optional;

/**
 * Tells whether an attempt closed, by a submit or by its deadline.
 * The read side is real ({@code AttemptCloseAdapter}); the write side
 * (freeze and deadline job that records the close) is HU-25 and HU-26,
 * and the deadline itself is T03. A dev mock (M8) answers while the
 * mocks are on.
 */
public interface AttemptClosePort {

    /**
     * Gives the close of an attempt.
     * @param attempt the attempt
     * @return the close, or empty while the attempt is open
     */
    Optional<AttemptClose> closeOf(AttemptEntity attempt);
}
