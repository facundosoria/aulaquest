package ar.edu.utn.frc.tup.p4.models.enums;

import com.fasterxml.jackson.annotation.JsonCreator;

/**
 * Movement type of Accounting's life ledger event (US-7697 T08).
 */
public enum LifeMovementType {

    /** Recovery of lives upon challenge outcome. */
    CHALLENGE_RECOVERY_CREDIT,

    /** Credit of lives awarded from a confirmed life purchase. */
    LIFE_PURCHASE_CREDIT,

    /** Deduction of lives upon entering or failing a challenge. */
    CHALLENGE_DEDUCT,

    /** Administrative reversal of previously credited lives. */
    LIFE_REVERSAL,

    /** Initial lives allocated upon account or course onboarding. */
    INITIAL_CREDIT,

    /** Fallback for unrecognized or future wire codes. */
    UNRECOGNIZED;

    /**
     * Resolves a wire string to the enum constant, returning
     * {@link #UNRECOGNIZED} for null, blank, or unknown values.
     *
     * @param value wire representation
     * @return the matching enum constant or {@link #UNRECOGNIZED}
     */
    @JsonCreator
    public static LifeMovementType fromString(String value) {
        if (value == null || value.isBlank()) {
            return UNRECOGNIZED;
        }
        String normalized = value.trim();
        for (LifeMovementType type : values()) {
            if (type != UNRECOGNIZED && type.name().equalsIgnoreCase(normalized)) {
                return type;
            }
        }
        return UNRECOGNIZED;
    }
}
