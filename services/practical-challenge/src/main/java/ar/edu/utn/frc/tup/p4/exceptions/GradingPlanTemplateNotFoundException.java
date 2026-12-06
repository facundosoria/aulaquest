package ar.edu.utn.frc.tup.p4.exceptions;

/** The template is not one of the caller's; a foreign and an unknown id look exactly the same. */
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanTemplateNotFoundException extends RuntimeException {

    /** Serialization version of the exception. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception without revealing foreign templates. */
    public GradingPlanTemplateNotFoundException() {
        super("Grading plan template not found");
    }

    /**
     * Creates the exception keeping the concurrent failure that revealed the row was gone.
     * @param cause the underlying failure
     */
    public GradingPlanTemplateNotFoundException(Throwable cause) {
        super("Grading plan template not found", cause);
    }
}
