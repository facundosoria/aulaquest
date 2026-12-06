package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.CohortStudentId;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentLivesBalance;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

// The upserts decide inside the statement which data wins (V51): an event
// replaces any row that is not an event, and between events the one with the
// later timestamp; a seed never replaces an event, and replaces other rows
// only when it is newer. Each one answers 1 when it wrote and 0 otherwise.
/**
 * Spring Data JPA repository of the current lives of the students (V51).
 */
@Repository
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public interface StudentLivesBalanceRepository extends JpaRepository<StudentLivesBalance, CohortStudentId> {

    /**
     * Lists the balances of one course.
     *
     * @param courseId course identifier
     * @return the balances, empty when there are none
     */
    List<StudentLivesBalance> findByCourseId(String courseId);

    /**
     * Writes the balance of a LIFE_CREDITED or LIFE_DEBITED event.
     *
     * @param balance course, student, current lives, as of and event id
     * @return 1 when written, 0 when a later event is stored
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "INSERT INTO reporting.student_lives_balance "
            + "(course_id, student_id, current_lives, source, as_of, last_event_id, updated_at) "
            + "VALUES (:#{#balance.courseId}, :#{#balance.studentId}, :#{#balance.currentLives}, 'EVENT', "
            + ":#{#balance.asOf}, :#{#balance.lastEventId}, now()) "
            + "ON CONFLICT (course_id, student_id) DO UPDATE SET "
            + "current_lives = EXCLUDED.current_lives, source = 'EVENT', "
            + "as_of = EXCLUDED.as_of, last_event_id = EXCLUDED.last_event_id, updated_at = now() "
            + "WHERE reporting.student_lives_balance.source <> 'EVENT' "
            + "OR reporting.student_lives_balance.as_of <= EXCLUDED.as_of", nativeQuery = true)
    int upsertFromEvent(@Param("balance") StudentLivesBalance balance);

    /**
     * Writes the lives answered by the lives-availability read of T08.
     *
     * @param balance course, student, current lives and as of
     * @return 1 when written, 0 when an event or newer data is stored
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "INSERT INTO reporting.student_lives_balance "
            + "(course_id, student_id, current_lives, source, as_of, last_event_id, updated_at) "
            + "VALUES (:#{#balance.courseId}, :#{#balance.studentId}, :#{#balance.currentLives}, 'SEED', "
            + ":#{#balance.asOf}, NULL, now()) "
            + "ON CONFLICT (course_id, student_id) DO UPDATE SET "
            + "current_lives = EXCLUDED.current_lives, source = 'SEED', as_of = EXCLUDED.as_of, "
            + "last_event_id = NULL, updated_at = now() "
            + "WHERE reporting.student_lives_balance.source <> 'EVENT' "
            + "AND reporting.student_lives_balance.as_of < EXCLUDED.as_of", nativeQuery = true)
    int upsertSeed(@Param("balance") StudentLivesBalance balance);

    /**
     * Records that T08 has no account for the student: the lives go null.
     *
     * @param balance course, student and the instant T08 was asked
     * @return 1 when written, 0 when an event or newer data is stored
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "INSERT INTO reporting.student_lives_balance "
            + "(course_id, student_id, current_lives, source, as_of, last_event_id, updated_at) "
            + "VALUES (:#{#balance.courseId}, :#{#balance.studentId}, NULL, 'NO_ACCOUNT', "
            + ":#{#balance.asOf}, NULL, now()) "
            + "ON CONFLICT (course_id, student_id) DO UPDATE SET "
            + "current_lives = NULL, source = 'NO_ACCOUNT', as_of = EXCLUDED.as_of, "
            + "last_event_id = NULL, updated_at = now() "
            + "WHERE reporting.student_lives_balance.source <> 'EVENT' "
            + "AND reporting.student_lives_balance.as_of < EXCLUDED.as_of", nativeQuery = true)
    int upsertNoAccount(@Param("balance") StudentLivesBalance balance);

    // A failed read says nothing about the lives: a SEED row keeps them and
    // only moves its as_of, which is when it is asked again.
    /**
     * Records that T08 rejected the read of the student.
     *
     * @param balance course, student and the instant T08 was asked
     * @return 1 when written, 0 when an event or newer data is stored
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "INSERT INTO reporting.student_lives_balance "
            + "(course_id, student_id, current_lives, source, as_of, last_event_id, updated_at) "
            + "VALUES (:#{#balance.courseId}, :#{#balance.studentId}, NULL, 'LOOKUP_FAILED', "
            + ":#{#balance.asOf}, NULL, now()) "
            + "ON CONFLICT (course_id, student_id) DO UPDATE SET "
            + "source = CASE WHEN reporting.student_lives_balance.source = 'SEED' THEN 'SEED' "
            + "ELSE 'LOOKUP_FAILED' END, "
            + "as_of = EXCLUDED.as_of, updated_at = now() "
            + "WHERE reporting.student_lives_balance.source <> 'EVENT' "
            + "AND reporting.student_lives_balance.as_of < EXCLUDED.as_of", nativeQuery = true)
    int upsertLookupFailed(@Param("balance") StudentLivesBalance balance);
}
