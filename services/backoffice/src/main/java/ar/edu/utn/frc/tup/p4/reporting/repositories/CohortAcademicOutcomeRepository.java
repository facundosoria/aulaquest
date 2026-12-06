package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.CohortAcademicOutcome;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Spring Data JPA repository of the final academic status counts of the
 * archived cohorts (tpi-course#289).
 */
@Repository
public interface CohortAcademicOutcomeRepository
        extends JpaRepository<CohortAcademicOutcome, String> {

    /**
     * Lists the counts of every cohort of the scope, for the platform view.
     * Sorted by cohort id: ordering by a rate would rank the cohorts.
     *
     * @return the counts, empty when no cohort sent them
     */
    List<CohortAcademicOutcome> findAllByOrderByCourseIdAsc();
}
