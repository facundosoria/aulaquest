package ar.edu.utn.frc.tup.p4.assessment.review.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** References to the one stored ZIP of a frozen submission. */
public interface ReviewArchiveRefJpaRepository extends JpaRepository<ReviewArchiveRefEntity, UUID> {
}
