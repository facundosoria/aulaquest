package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Missing acknowledgement or a stale preview, without echoing private data.
 */
public class GradingPromptApprovalException extends RuntimeException {

    /** Serialization identity of this domain rejection. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates a safe conflict message.
     * @param message description without private prompt content
     */
    public GradingPromptApprovalException(String message) {
        super(message);
    }
}
