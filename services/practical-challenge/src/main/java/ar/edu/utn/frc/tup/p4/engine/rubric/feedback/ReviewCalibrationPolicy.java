package ar.edu.utn.frc.tup.p4.engine.rubric.feedback;

import java.util.UUID;

/**
 * Calibration policy for automatic publication.
 *
 * <p>The first corrections of each rubric version are always reviewed; after that only a
 * deterministic sample is reviewed. Sampling is derived from the inference identity, so a
 * replay takes the same decision and the sample needs no stored state.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ReviewCalibrationPolicy {

    /** Corrections reviewed before sampling starts. */
    private final long calibrationSize;
    /** One reviewed correction out of this many after calibration. */
    private final long samplingEvery;

    /**
     * Creates the default policy.
     * @param calibrationSize corrections always reviewed
     * @param samplingEvery sampling divisor after calibration
     */
    public ReviewCalibrationPolicy(long calibrationSize, long samplingEvery) {
        if (calibrationSize < 0 || samplingEvery < 1) {
            throw new IllegalArgumentException("The calibration limits must be positive");
        }
        this.calibrationSize = calibrationSize;
        this.samplingEvery = samplingEvery;
    }

    /**
     * Decides whether one correction must be reviewed.
     * @param inferenceId stable inference identity
     * @param reviewedCorrections corrections of this rubric version already reviewed
     * @return whether the reviewer must run before publication
     */
    public boolean requiresReview(UUID inferenceId, long reviewedCorrections) {
        if (inferenceId == null || reviewedCorrections < 0) {
            throw new IllegalArgumentException("A valid inference identity and count are required");
        }
        return reviewedCorrections < calibrationSize
                || Math.floorMod(inferenceId.hashCode(), (int) samplingEvery) == 0;
    }
}
