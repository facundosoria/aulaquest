package ar.edu.utn.frc.tup.p4.enums;

/**
 * Review status of an originality alert.
 */
public enum OriginalityAlertStatus {

    /**
     * The alert has not been reviewed by a teacher yet.
     */
    PENDING,

    /**
     * The alert is suspected of being a copy.
     */
    SUSPECT,

    /**
     * The alert has been reviewed and resolved.
     */
    RESOLVED
}
