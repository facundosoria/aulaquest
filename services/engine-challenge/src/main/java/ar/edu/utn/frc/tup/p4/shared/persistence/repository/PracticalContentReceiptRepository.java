package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalContentReceiptEntity;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persists the first complete practical template notification per challenge. */
public interface PracticalContentReceiptRepository extends JpaRepository<PracticalContentReceiptEntity, UUID> {
}
