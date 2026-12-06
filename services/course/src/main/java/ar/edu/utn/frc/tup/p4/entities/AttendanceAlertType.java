package ar.edu.utn.frc.tup.p4.entities;

/** Kind of suspicion alert. */
public enum AttendanceAlertType {
    /** The same device confirmed for another student of the class. */
    SHARED_DEVICE,

    /** The device was used by another student of the cohort. */
    OTHER_STUDENT_DEVICE,

    /** No known device and a very recent session. */
    POSSIBLE_INCOGNITO,

    /** A device the student never used. */
    NEW_DEVICE,

    /** The network changed between the scan and the confirmation. */
    NETWORK_CHANGED,

    /** The student is not on the network of the professor. */
    EXTERNAL_NETWORK
}
