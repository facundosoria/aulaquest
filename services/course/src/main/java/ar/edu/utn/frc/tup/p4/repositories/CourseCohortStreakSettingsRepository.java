package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseCohortStreakSettings;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/**
 * Streak settings of the cohorts, by cohort identifier. The cohort is looked
 * up first, scoped to the organization, so a lookup here never crosses one.
 */
@Repository
public interface CourseCohortStreakSettingsRepository extends JpaRepository<CourseCohortStreakSettings, UUID> {
}
