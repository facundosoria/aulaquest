package ar.edu.utn.frc.tup.p4.entities;

/** How a class takes attendance. */
public enum AttendanceMethod {
    /** The professor marks the list. */
    MANUAL,

    /** Students scan a rotating QR. */
    QR,

    /**
     * Each student shows a personal exit pass; the professor
     * or an enabled phone scans it and sets the student present.
     */
    QR_EXIT;

    /**
     * Whether the class keeps gathering marks while it is open,
     * so it only counts once it is closed.
     *
     * @return true for {@link #QR} and {@link #QR_EXIT}
     */
    public boolean collectsMarksWhileOpen() {
        return this == QR || this == QR_EXIT;
    }
}
