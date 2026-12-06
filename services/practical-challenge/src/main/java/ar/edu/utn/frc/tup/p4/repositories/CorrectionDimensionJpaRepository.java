package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * JPA repository for {@link CorrectionDimensionEntity}.
 */
public interface CorrectionDimensionJpaRepository extends JpaRepository<CorrectionDimensionEntity, UUID> {

    /**
     * Lists the dimensions of an engine correction.
     * @param engineCorrectionId the correction's identifier
     * @return the correction's dimensions
     */
    List<CorrectionDimensionEntity> findAllByEngineCorrectionId(UUID engineCorrectionId);
}
