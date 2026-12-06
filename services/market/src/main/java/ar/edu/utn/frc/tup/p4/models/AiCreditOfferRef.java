package ar.edu.utn.frc.tup.p4.models;

import java.util.Objects;

/**
 * Commercial reference of an AI credits offer sent to LLM and Accounting as
 * {@code offer_id} (contract {@code b8-candidate-2}, agreed in tpi-llm#416).
 * The value is the canonical positive decimal of the catalog offer id
 * ({@code "42"}: no sign, no leading zeros, no prefix). G03 provisions each
 * capacity pool with this same value and compares it strictly against the
 * {@code offer_id} of the Accounting hold, so it must stay stable while the
 * offer exists.
 */
public final class AiCreditOfferRef {

    private AiCreditOfferRef() {
    }

    /**
     * Builds the reference of an offer.
     *
     * @param offerId id of the catalog offer, strictly positive
     * @return the canonical positive decimal of {@code offerId}, e.g. {@code "42"}
     * @throws NullPointerException if {@code offerId} is null
     * @throws IllegalArgumentException if {@code offerId} is zero or negative
     */
    public static String of(Long offerId) {
        Objects.requireNonNull(offerId, "offerId must not be null");
        if (offerId <= 0) {
            throw new IllegalArgumentException("offerId must be positive: " + offerId);
        }
        return Long.toString(offerId);
    }
}
