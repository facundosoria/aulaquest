package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.LlmGradingPromptApprovalEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/**
 * Approval writes share the owning challenge lock with edits and attempt starts.
 */
public interface LlmGradingPromptApprovalJpaRepository extends JpaRepository<LlmGradingPromptApprovalEntity, UUID> {
}
