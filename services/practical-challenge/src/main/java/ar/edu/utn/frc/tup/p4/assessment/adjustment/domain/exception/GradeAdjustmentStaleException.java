package ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception;

/**
 * A grade adjustment decided on a revision that is no longer the current one, because another adjustment
 * committed first.
 */
@SuppressWarnings("PMD.CommentSize")
public class GradeAdjustmentStaleException extends GradeAdjustmentConflictException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /** Current grade revision read under the attempt lock, when known. */
    private final Integer revision;

    /** Creates the exception without a known current revision. */
    public GradeAdjustmentStaleException() {
        super("The grade changed after it was read.");
        this.revision = null;
    }

    /**
     * Creates the exception carrying the current revision observed under the attempt lock.
     * @param currentRevisionValue the current grade revision of the attempt
     */
    public GradeAdjustmentStaleException(int currentRevisionValue) {
        super("The grade changed after it was read. Current revision is " + currentRevisionValue + ".");
        this.revision = currentRevisionValue;
    }

    /**
     * Returns the current grade revision observed under the attempt lock, if known.
     * @return current revision, or {@code null} when constructed without one
     */
    public Integer currentRevision() {
        return revision;
    }
}
