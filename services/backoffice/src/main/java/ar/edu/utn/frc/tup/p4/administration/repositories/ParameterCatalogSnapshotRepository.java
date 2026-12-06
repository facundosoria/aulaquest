package ar.edu.utn.frc.tup.p4.administration.repositories;

import ar.edu.utn.frc.tup.p4.administration.entities.ParameterCatalogSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence queries for the latest catalog snapshot by owner. */
public interface ParameterCatalogSnapshotRepository extends JpaRepository<ParameterCatalogSnapshot, String> {
}
