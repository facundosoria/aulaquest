package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GradingPlanSelectionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** Candidate/active pointers; callers lock the challenge before any mutation. */
public interface GradingPlanSelectionJpaRepository extends JpaRepository<GradingPlanSelectionEntity, String> {
}
