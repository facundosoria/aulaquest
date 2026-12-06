package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GradingRecalculationEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Headers of the bulk grade recalculations (V111). */
public interface GradingRecalculationJpaRepository extends JpaRepository<GradingRecalculationEntity, UUID> {
}
