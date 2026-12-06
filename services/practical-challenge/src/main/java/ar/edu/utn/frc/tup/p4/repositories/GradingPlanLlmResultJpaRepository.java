package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GradingPlanLlmResultEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Private safe components, separate from academic feedback/publication. */
public interface GradingPlanLlmResultJpaRepository extends JpaRepository<GradingPlanLlmResultEntity, UUID> { }
