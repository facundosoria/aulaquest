package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.io.IOException;

/** Raised when a streamed assessment JSON body exceeds CON-204. */
public class AssessmentRequestBodyTooLargeException extends IOException {

    private static final long serialVersionUID = 1L;

    /** Creates the size-limit exception. */
    public AssessmentRequestBodyTooLargeException() {
        super("Assessment request body exceeds the 1 MiB CON-204 limit");
    }
}
