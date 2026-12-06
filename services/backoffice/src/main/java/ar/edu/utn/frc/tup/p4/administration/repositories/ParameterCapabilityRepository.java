package ar.edu.utn.frc.tup.p4.administration.repositories;

import ar.edu.utn.frc.tup.p4.administration.entities.ParameterCapability;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterCapabilityId;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence queries for declared parameter capabilities. */
public interface ParameterCapabilityRepository extends JpaRepository<ParameterCapability, ParameterCapabilityId> {
    /** Finds capabilities belonging to an owner, ordered by parameter key.
     *
     * @param ownerMicroservice capability owner
     * @return matching capabilities in key order
     */
    List<ParameterCapability> findByOwnerMicroserviceOrderByParamKeyAsc(String ownerMicroservice);
    /** Finds a capability by owner and parameter key.
     *
     * @param ownerMicroservice capability owner
     * @param paramKey parameter key
     * @return the matching capability when present
     */
    Optional<ParameterCapability> findByOwnerMicroserviceAndParamKey(String ownerMicroservice, String paramKey);
}
