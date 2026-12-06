package ar.edu.utn.frc.tup.p4.entities;

/** What a selection rule of a repository does with the path it names. */
public enum RepositoryRuleType {

    /** Only what the include rules name is published. */
    INCLUDE,

    /** What it names is left out, even inside something included. */
    EXCLUDE
}
