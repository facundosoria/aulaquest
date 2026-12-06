package ar.edu.utn.frc.tup.p4.assessment.robotskin.application;

/** The skin identifier is not one of the known robot skins. */
@SuppressWarnings("PMD.CommentSize")
public class UnknownRobotSkinException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Creates the exception. */
    public UnknownRobotSkinException() {
        this(null);
    }

    /**
     * Creates the exception keeping the failure that revealed it.
     * @param cause the peer failure, may be null
     */
    public UnknownRobotSkinException(Throwable cause) {
        super("Unknown robot skin", cause);
    }
}
