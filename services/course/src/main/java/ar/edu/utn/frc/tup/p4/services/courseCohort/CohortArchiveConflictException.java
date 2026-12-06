package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CohortArchiveConflictCodeDto;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;

/**
 * 409 raised when a Course Cohort cannot be archived yet. Carries the reason
 * so the API answers it in the code field instead of the generic CONFLICT.
 */
public class CohortArchiveConflictException extends ResponseStatusException {

    private static final long serialVersionUID = 1L;

    /** Reason the cohort cannot be archived. */
    private final CohortArchiveConflictCodeDto conflictCode;

    /** Evaluations still without a grade in llm-service; null for other reasons. */
    private final Long pendingCount;

    /** Instant of the oldest pending evaluation; null when unknown or not applicable. */
    private final OffsetDateTime oldestPendingAt;

    /**
     * Creates the exception.
     *
     * @param code reason the cohort cannot be archived
     * @param message human readable detail
     */
    public CohortArchiveConflictException(CohortArchiveConflictCodeDto code, String message) {
        this(code, message, null, null);
    }

    /**
     * Creates the exception with the evaluator snapshot that blocked the archive.
     *
     * @param code reason the cohort cannot be archived
     * @param message human readable detail
     * @param pending evaluations still without a grade, or null
     * @param oldest instant of the oldest pending evaluation, or null
     */
    public CohortArchiveConflictException(CohortArchiveConflictCodeDto code, String message,
                                          Long pending, OffsetDateTime oldest) {
        super(HttpStatus.CONFLICT, message);
        this.conflictCode = code;
        this.pendingCount = pending;
        this.oldestPendingAt = oldest;
    }

    /**
     * Returns the reason the cohort cannot be archived.
     *
     * @return the conflict code
     */
    public CohortArchiveConflictCodeDto getConflictCode() {
        return conflictCode;
    }

    /**
     * Returns the evaluations still without a grade in llm-service.
     *
     * @return the pending count, or null when the reason is not about evaluations
     */
    public Long getPendingCount() {
        return pendingCount;
    }

    /**
     * Returns the instant of the oldest pending evaluation.
     *
     * @return the instant, or null when unknown or not applicable
     */
    public OffsetDateTime getOldestPendingAt() {
        return oldestPendingAt;
    }
}
