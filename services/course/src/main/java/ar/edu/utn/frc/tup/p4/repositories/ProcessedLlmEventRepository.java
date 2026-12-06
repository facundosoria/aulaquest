package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ProcessedLlmEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/**
 * Spring Data repository for the idempotency records of consumed LLM events.
 */
@Repository
public interface ProcessedLlmEventRepository extends JpaRepository<ProcessedLlmEvent, UUID> {
}
