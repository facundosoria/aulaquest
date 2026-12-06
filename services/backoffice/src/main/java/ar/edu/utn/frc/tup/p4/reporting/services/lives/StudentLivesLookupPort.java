package ar.edu.utn.frc.tup.p4.reporting.services.lives;

/**
 * Port to the lives of one student kept by accounting-service (T08).
 */
public interface StudentLivesLookupPort {

    /**
     * Asks T08 for the current lives of a student. It never
     * throws: any failure is answered as UNAVAILABLE.
     *
     * @param courseId cohort (course) identifier
     * @param studentId student identifier
     * @return the answer, never null
     */
    LivesLookup lookUp(String courseId, String studentId);
}
