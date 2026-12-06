package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeHoldReleaseEntity;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Accounting life-hold releases recorded for Motor attempts. */
public interface AttemptLifeHoldReleaseRepository
        extends JpaRepository<AttemptLifeHoldReleaseEntity, UUID> {
}
