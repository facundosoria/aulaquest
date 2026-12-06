package ar.edu.utn.frc.tup.p4.reporting.services.lives;

import ar.edu.utn.frc.tup.p4.reporting.entities.StudentLivesBalance;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentLivesBalanceRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Each method opens its own short transaction (or joins the consumer's) and
// applies the row level security scope itself (V51): the panel calls it after
// its report transaction closed, and neither the consumer nor the background
// seed has a request scope.
/**
 * Reads and writes the current lives of the students (V51).
 */
@Service
@RequiredArgsConstructor
public class StudentLivesBalanceStore {

    /** Balances of the students, by course and student. */
    private final StudentLivesBalanceRepository repository;

    /** Row level security scope of the transaction. */
    private final TenantContext tenantContext;

    /**
     * Balances of one course, in one query.
     *
     * @param courseId course identifier, already authorized by the caller
     * @return the balances by student id, empty when there are none
     */
    @Transactional(readOnly = true)
    public Map<String, StudentLivesBalance> findByCourse(String courseId) {
        tenantContext.apply(ReportScope.ofCourse(courseId));
        Map<String, StudentLivesBalance> balances = new LinkedHashMap<>();
        for (StudentLivesBalance balance : repository.findByCourseId(courseId)) {
            balances.put(balance.getStudentId(), balance);
        }
        return balances;
    }

    /**
     * Writes the balance of an event unless a later event is stored.
     *
     * @param balance EVENT balance built from the event
     * @return true when written, false when a later event is stored
     */
    @Transactional
    public boolean applyEvent(StudentLivesBalance balance) {
        tenantContext.apply(ReportScope.all());
        return repository.upsertFromEvent(balance) > 0;
    }

    /**
     * Writes the answers of T08 that neither an event nor newer data beat.
     *
     * @param courseId course identifier
     * @param seeds answers of T08: FOUND, NO_ACCOUNT or STUDENT_REJECTED
     * @return how many rows were written; an unusable answer is skipped
     */
    @Transactional
    public int saveSeeds(String courseId, List<LivesSeed> seeds) {
        tenantContext.apply(ReportScope.ofCourse(courseId));
        int written = 0;
        for (LivesSeed seed : seeds) {
            if (isWritable(courseId, seed)) {
                written += write(courseId, seed);
            }
        }
        return written;
    }

    /**
     * Writes one answer of T08 with the upsert of its outcome.
     *
     * @param courseId course identifier
     * @param seed the answer
     * @return 1 when written, 0 otherwise; a service failure stores nothing
     */
    private int write(String courseId, LivesSeed seed) {
        return switch (seed.lookup().status()) {
            case FOUND -> repository.upsertSeed(seed.toBalance(courseId));
            case NO_ACCOUNT -> repository.upsertNoAccount(seed.toBalance(courseId));
            case STUDENT_REJECTED -> repository.upsertLookupFailed(seed.toBalance(courseId));
            default -> 0;
        };
    }

    // Checked here, before the statement: a row that breaks a V51 CHECK would
    // abort the whole transaction, so one bad answer would lose the others.
    /**
     * Tells whether an answer can be stored without breaking a V51 rule.
     *
     * @param courseId course identifier
     * @param seed the answer
     * @return false for invalid ids or a FOUND answer without valid lives
     */
    private static boolean isWritable(String courseId, LivesSeed seed) {
        if (!LivesIds.isValidCourse(courseId) || !LivesIds.isValid(seed.studentId()) || seed.asOf() == null) {
            return false;
        }
        Integer lives = seed.lookup().currentLives();
        return seed.lookup().status() != LivesLookupStatus.FOUND || lives != null && lives >= 0;
    }
}
