package ar.edu.utn.frc.tup.p4.entities;

/** State of a phone enabled to scan exit passes. */
public enum AttendanceExitScannerStatus {
    /** The professor is showing its code and no phone scanned it yet. */
    PENDING,

    /** A phone scanned the code and can scan passes. */
    ENABLED,

    /** Nobody scanned the code in time. */
    EXPIRED,

    /** The professor removed the phone. */
    REVOKED
}
