package com.utn.socialnotifications.notifications.iagovernance.repository;

import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceProcessedEvent;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Repository for the idempotency rows of the IA governance consumers.
 */
@Repository
public interface IaGovernanceProcessedEventRepository extends JpaRepository<IaGovernanceProcessedEvent, UUID> {
}
