package ar.edu.utn.frc.tup.p4.vpcr.repositories;

import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Repository for private expected findings. */
public interface ReviewExpectedFindingJpaRepository extends JpaRepository<ReviewExpectedFindingEntity, UUID> {
}
