package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.PracticeCourseSummary;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository of the attempt counts of each course, as
 * Practicals (T05) answers them.
 */
@Repository
public interface PracticeCourseSummaryRepository extends JpaRepository<PracticeCourseSummary, String> {

    /**
     * Lists the counts of every course of the scope, for the platform view.
     * Sorted by course id: ordering by a count would rank the courses.
     *
     * @return the counts, empty when no course was refreshed
     */
    List<PracticeCourseSummary> findAllByOrderByCourseIdAsc();

    /**
     * Gives the oldest refresh among the courses of the scope: the counts of
     * every one of them are at least that recent.
     *
     * @return the instant, empty when no course was refreshed
     */
    @Query("select min(s.syncedAt) from PracticeCourseSummary s")
    Optional<OffsetDateTime> findOldestSyncedAt();
}
