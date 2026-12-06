package ar.edu.utn.frc.tup.p4.inline.domain;

/**
 * How the student answers a blank of a code completion challenge.
 */
public enum BlankKind {

    /**
     * The student picks one of the options the professor wrote.
     */
    OPTIONS,

    /**
     * The student writes the answer, compared with the expected text and the
     * other accepted ones, ignoring extra whitespace.
     */
    FREE_TEXT
}
