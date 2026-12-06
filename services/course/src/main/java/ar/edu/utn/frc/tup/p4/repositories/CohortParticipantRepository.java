package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CohortParticipantView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Read-only repository for querying cohort participants from the view.
 */
@Repository
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public interface CohortParticipantRepository extends JpaRepository<CohortParticipantView, UUID>,
        JpaSpecificationExecutor<CohortParticipantView> {

    /**
     * Finds one page of the participants matching the filter, in the stable order.
     *
     * @param filter normalized filters
     * @param pageable page number and size; its sort is ignored
     * @return page of participant view entities
     */
    default Page<CohortParticipantView> findParticipants(CohortParticipantFilter filter, Pageable pageable) {
        Pageable sorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                CohortParticipantSpecifications.PARTICIPANT_ORDER);
        return findAll(CohortParticipantSpecifications.matching(filter), sorted);
    }

    /**
     * Lists every participant matching the filter, in the same order as the pages.
     *
     * @param filter normalized filters
     * @return all matching participants
     */
    default List<CohortParticipantView> findAllParticipants(CohortParticipantFilter filter) {
        return findAll(CohortParticipantSpecifications.matching(filter),
                CohortParticipantSpecifications.PARTICIPANT_ORDER);
    }

    /**
     * Lists the students the attendance roster is made of: the validated, still enrolled
     * students of the cohort that already have a user account.
     *
     * @param cohortId course cohort identifier
     * @return the roster students
     */
    @Query("""
        SELECT p FROM CohortParticipantView p
        WHERE p.courseCohortId = :cohortId
          AND p.role = 'STUDENT'
          AND p.status = 'VALIDATED'
          AND p.userId IS NOT NULL
        ORDER BY p.lastName ASC, p.firstName ASC, p.id ASC
    """)
    List<CohortParticipantView> findAttendanceRoster(@Param("cohortId") UUID cohortId);

    /**
     * Counts the students of the attendance roster.
     *
     * @param cohortId course cohort identifier
     * @return number of roster students
     */
    @Query("""
        SELECT COUNT(p) FROM CohortParticipantView p
        WHERE p.courseCohortId = :cohortId
          AND p.role = 'STUDENT'
          AND p.status = 'VALIDATED'
          AND p.userId IS NOT NULL
    """)
    long countAttendanceRoster(@Param("cohortId") UUID cohortId);

    /**
     * Tells whether a user is a student of the attendance roster of a cohort.
     *
     * @param cohortId course cohort identifier
     * @param userId user identifier
     * @return true when the user is a validated, enrolled student
     */
    @Query("""
        SELECT COUNT(p) > 0 FROM CohortParticipantView p
        WHERE p.courseCohortId = :cohortId
          AND p.role = 'STUDENT'
          AND p.status = 'VALIDATED'
          AND p.userId = :userId
    """)
    boolean existsAttendanceStudent(@Param("cohortId") UUID cohortId, @Param("userId") UUID userId);
}
