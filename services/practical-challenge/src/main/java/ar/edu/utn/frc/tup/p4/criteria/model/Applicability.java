package ar.edu.utn.frc.tup.p4.criteria.model;

/**
 * Whether a criterion can be evaluated for a language.
 */
@SuppressWarnings("PMD.CommentSize")
public enum Applicability {

    /** The language has a full adapter for the criterion. */
    APPLICABLE,

    /** The adapter covers only a part of what the criterion means; the evidence says which. */
    PARTIAL,

    /** The criterion does not exist or cannot be evaluated for the language. It is left out, not scored zero. */
    NOT_APPLICABLE
}
