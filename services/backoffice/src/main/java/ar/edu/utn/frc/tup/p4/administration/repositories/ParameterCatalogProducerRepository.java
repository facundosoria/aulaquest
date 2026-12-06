package ar.edu.utn.frc.tup.p4.administration.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterCatalogProducer;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterCatalogProducerId;

/** Persistence queries for catalog producer authorization. */
public interface ParameterCatalogProducerRepository
        extends JpaRepository<ParameterCatalogProducer, ParameterCatalogProducerId> {
    /** Checks whether the producer is registered for the given owner.
     *
     * @param ownerMicroservice catalog owner
     * @param producer registered producer identifier
     * @return true when the producer is authorized for the owner
     */
    boolean existsByOwnerMicroserviceAndProducer(String ownerMicroservice, String producer);
}
