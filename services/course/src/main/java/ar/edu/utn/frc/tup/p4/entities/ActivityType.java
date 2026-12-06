package ar.edu.utn.frc.tup.p4.entities;

/**
 * Catalog of activity types. Every type is kept in the catalog, but only
 * {@link #QUIZ} is enabled for creation in the current release.
 */
public enum ActivityType {

    /** Fixed-score single-choice questionnaire. */
    QUIZ,

    /** Downloadable or viewable file. */
    FILE,

    /** Link to an external resource. */
    LINK,

    /** Link to a video hosted elsewhere. */
    VIDEO_EXTERNAL,

    /** Git based assignment. */
    GITHUB_REPO
}
