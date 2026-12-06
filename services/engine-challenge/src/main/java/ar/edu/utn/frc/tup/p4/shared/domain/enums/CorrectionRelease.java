package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/** When a student may see the full correction of a theoretical attempt. */
public enum CorrectionRelease {
    /** Only a passing attempt may release its correction. */
    ON_PASS,
    /** A final attempt may release its correction once the Roadmap node has closed. */
    AFTER_NODE_CLOSE,
    /** The student never sees the correction. */
    NEVER
}
