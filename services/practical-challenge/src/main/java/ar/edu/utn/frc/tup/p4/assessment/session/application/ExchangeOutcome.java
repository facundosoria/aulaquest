package ar.edu.utn.frc.tup.p4.assessment.session.application;

import java.util.Optional;

/**
 * What opening a session produced.
 *
 * @param result the session and its token
 * @param consumed the attempt and student the pairing code belonged to
 * @param previous the session of the attempt that came before, if any
 */
public record ExchangeOutcome(SessionExchangeResult result, ConsumedPairingCode consumed,
        Optional<PreviousSession> previous) {
}
