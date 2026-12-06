package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * JPA repository for {@link ProfileDimensionWeightEntity}.
 */
public interface ProfileDimensionWeightJpaRepository extends JpaRepository<ProfileDimensionWeightEntity, UUID> {

    /**
     * Lists the dimension weights of an evaluation profile.
     * @param evaluationProfileId the profile's identifier
     * @return the profile's weights
     */
    List<ProfileDimensionWeightEntity> findAllByEvaluationProfileId(UUID evaluationProfileId);
}
