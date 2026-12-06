package ar.edu.utn.frc.tup.p4.services.impl;

/**
 * Successful result of auction-bid admission.
 *
 * @param sealedPhase whether other students' confirmed bids must stay out of
 *                    the decision and response
 */
public record AuctionBidAdmission(boolean sealedPhase) {
}
