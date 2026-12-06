package ar.edu.utn.frc.tup.p4.reporting.services.lives;

import ar.edu.utn.frc.tup.p4.reporting.entities.StudentLivesBalance;

import java.util.List;
import java.util.Map;

/**
 * Seeds from T08, in the background, the lives of the students of a cohort
 * without a row yet or with a SEED, NO_ACCOUNT or LOOKUP_FAILED row due again.
 */
public interface StudentLivesSeeder {

    // It returns at once: the run happens on its own threads, so the panel
    // never waits for T08 nor holds a connection while T08 answers.
    /**
     * Schedules a seed of the students without a row or with one due again.
     * @param courseId cohort (course) identifier, already authorized
     * @param studentIds students of the cohort shown by the panel
     * @param known balances already stored, by student id
     */
    void requestSeed(String courseId, List<String> studentIds, Map<String, StudentLivesBalance> known);
}
