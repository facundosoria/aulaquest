package ar.edu.utn.frc.tup.p4.assessment.robotskin.application;

/** The student tried to equip a skin that was not bought. */
@SuppressWarnings("PMD.CommentSize")
public class RobotSkinNotOwnedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Creates the exception. */
    public RobotSkinNotOwnedException() {
        this(null);
    }

    /**
     * Creates the exception keeping the failure that revealed it.
     * @param cause the peer answer, may be null
     */
    public RobotSkinNotOwnedException(Throwable cause) {
        super("The robot skin is not owned by the student", cause);
    }
}
