package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.OriginalityAlertEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/**
 * JPA repository for {@link OriginalityAlertEntity}.
 */
public interface OriginalityAlertJpaRepository extends JpaRepository<OriginalityAlertEntity, UUID> {
}
