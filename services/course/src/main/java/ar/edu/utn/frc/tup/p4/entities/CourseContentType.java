package ar.edu.utn.frc.tup.p4.entities;

/** Kind of academic content published in a cohort. */
public enum CourseContentType {

    /** A file stored in the object storage. */
    FILE,

    /** Self-contained HTML executed only in the platform's sandboxed viewer. */
    HTML_INTERACTIVE,

    /** A link to an external resource. */
    LINK,

    /** A link to a video hosted elsewhere. */
    VIDEO_EXTERNAL,

    /** A public GitHub repository, pinned to one commit. */
    GITHUB_REPO
}
