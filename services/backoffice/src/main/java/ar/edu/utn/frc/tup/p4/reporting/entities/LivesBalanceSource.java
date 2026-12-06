package ar.edu.utn.frc.tup.p4.reporting.entities;

/**
 * Where the current lives of a student came from (V51).
 */
public enum LivesBalanceSource {

    /** A LIFE_CREDITED or LIFE_DEBITED event of accounting-service (T08). */
    EVENT,

    /** The lives-availability read of T08: a student without lives or a row due again. */
    SEED,

    /** T08 answered that the student has no account in the cohort. */
    NO_ACCOUNT,

    /** T08 rejected the read of that student; no lives, asked again later. */
    LOOKUP_FAILED
}
