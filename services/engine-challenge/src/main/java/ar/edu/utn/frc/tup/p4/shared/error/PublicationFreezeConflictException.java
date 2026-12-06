package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** A practical publication freeze that cannot proceed without changing something already settled. */
@SuppressWarnings("PMD.CommentSize")
public class PublicationFreezeConflictException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Why the freeze conflicts, with the public error code and HTTP status each cause maps to. */
    public enum Reason {
        /** The publication revision gate is disabled. */
        DISABLED(EngineErrorCode.ENGINE_PUBLICATION_FREEZE_DISABLED),
        /** Only practical challenges are frozen. */
        NOT_PRACTICAL(EngineErrorCode.ENGINE_PUBLICATION_FREEZE_NOT_PRACTICAL),
        /** Published content is frozen already and is never frozen again. */
        NOT_DRAFT(EngineErrorCode.ENGINE_PUBLICATION_FREEZE_NOT_DRAFT),
        /** The operation identity belongs to another challenge. */
        OPERATION_REUSED(EngineErrorCode.ENGINE_PUBLICATION_FREEZE_OPERATION_REUSED),
        /** The peer answered with a different identity than the one already confirmed. */
        IDENTITY_CONFLICT(EngineErrorCode.ENGINE_PUBLICATION_FREEZE_IDENTITY_CONFLICT);

        /** Public error code of this cause. */
        private final EngineErrorCode errorCode;

        Reason(EngineErrorCode publicCode) {
            this.errorCode = publicCode;
        }

        /**
         * Returns the public error code of this cause.
         *
         * @return stable error code
         */
        public EngineErrorCode publicCode() {
            return errorCode;
        }

        /**
         * Returns the HTTP status of this cause: every one is a state conflict, none is retryable as is.
         *
         * @return conflict status
         */
        public HttpStatus status() {
            return HttpStatus.CONFLICT;
        }
    }

    /** Conflict reason. */
    private final Reason reason;

    /**
     * Creates the exception.
     *
     * @param conflict why the freeze conflicts
     */
    public PublicationFreezeConflictException(Reason conflict) {
        super("Practical publication freeze refused: " + conflict);
        this.reason = conflict;
    }

    /**
     * Creates the exception from the failure that revealed the conflict.
     *
     * @param conflict why the freeze conflicts
     * @param cause failure that revealed the conflict
     */
    public PublicationFreezeConflictException(Reason conflict, Throwable cause) {
        super("Practical publication freeze refused: " + conflict, cause);
        this.reason = conflict;
    }

    /**
     * Returns why the freeze conflicts.
     *
     * @return conflict reason
     */
    public Reason getReason() {
        return reason;
    }
}
