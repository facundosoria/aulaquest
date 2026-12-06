package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.administration.dtos.catalog.ParameterCatalogEventDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.catalog.ParameterCatalogResponseDto;

/** Application operations for ingesting and reading declared catalogs. */
public interface ParameterCatalogService {
    /** Replaces the persisted catalog snapshot with a newer validated event.
     *
     * @param event catalog event received from the owning microservice
     * @param kafkaKey partition key used to validate event ownership
     * @param sourceTopic domain topic the event was read from, which must
     *     belong to the owner
     */
    void receive(ParameterCatalogEventDto event, String kafkaKey, String sourceTopic);
    /** Returns the current capabilities and rejected entries for an owner.
     *
     * @param ownerMicroservice catalog owner identifier
     * @return the current catalog capabilities
     */
    ParameterCatalogResponseDto findCapabilities(String ownerMicroservice);
}
