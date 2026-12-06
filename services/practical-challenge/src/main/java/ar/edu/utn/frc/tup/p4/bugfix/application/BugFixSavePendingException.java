package ar.edu.utn.frc.tup.p4.bugfix.application;

import lombok.Getter;

/** A save is waiting for its own execution before any content can be written. */
@Getter
public class BugFixSavePendingException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Stable identifier of this save action. */
    private final String operationId;
    /** Execution the client should follow. */
    private final String validationId;

    /**
     * Describes the pending save validation.
     * @param saveOperationId save identifier
     * @param previewId validation identifier
     */
    public BugFixSavePendingException(String saveOperationId, String previewId) {
        super("The save validation is still running; no template content was saved");
        operationId = saveOperationId;
        validationId = previewId;
    }
}
