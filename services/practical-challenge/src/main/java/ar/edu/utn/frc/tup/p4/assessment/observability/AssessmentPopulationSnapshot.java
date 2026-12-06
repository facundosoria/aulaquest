package ar.edu.utn.frc.tup.p4.assessment.observability;

/** One atomically published, process-local view of global DB population.
 * @param active active sessions, not unique students
 * @param online active sessions with ONLINE liveness
 * @param silent active sessions whose signal (or creation) is older than the shared cutoff
 * @param pending all pending dispatch flags, regardless of retry selection
 * @param invalidMetadata pending dispatches with missing/invalid SHA or submission time
 * @param overdue valid pending dispatches older than the configured observation threshold
 * @param oldestAgeSeconds age of the oldest valid pending submission, NaN if only invalid entries exist
 * @param lastSuccessSeconds epoch seconds of successful snapshot collection
 */
@SuppressWarnings("PMD.CommentSize")
public record AssessmentPopulationSnapshot(double active, double online, double silent, double pending,
        double invalidMetadata, double overdue, double oldestAgeSeconds, double lastSuccessSeconds) {
    /** Creates the pre-collection unavailable sample.
     * @return unavailable data, distinct from a measured empty population
     */
    public static AssessmentPopulationSnapshot unavailable() {
        return new AssessmentPopulationSnapshot(Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                Double.NaN, Double.NaN, Double.NaN, 0);
    }
}
