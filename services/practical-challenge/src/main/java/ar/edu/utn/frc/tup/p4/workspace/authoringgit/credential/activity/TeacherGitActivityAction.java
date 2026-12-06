package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity;

/**
 * Action recorded in the teacher Git credential history. Lifecycle actions
 * describe metadata changes; Git actions describe one Smart HTTP operation.
 */
public enum TeacherGitActivityAction {

    /** A credential was issued by a successful bootstrap exchange. */
    CREATED,

    /** The device label changed. */
    RENAMED,

    /** The credential was moved to another group or ungrouped. */
    GROUP_CHANGED,

    /** Write access was reduced to read-only. */
    ACCESS_REDUCED,

    /** A credential was revoked. */
    REVOKED,

    /** A credential group was created. */
    GROUP_CREATED,

    /** A credential group was renamed. */
    GROUP_RENAMED,

    /** A credential group was deleted, revoking its credentials. */
    GROUP_DELETED,

    /** A Git discovery request was authenticated. */
    GIT_DISCOVERY,

    /** A Git read operation completed. */
    GIT_READ,

    /** A Git write operation completed. */
    GIT_WRITE,

    /** A Git request was refused while authenticating the credential. */
    GIT_AUTHENTICATION
}
