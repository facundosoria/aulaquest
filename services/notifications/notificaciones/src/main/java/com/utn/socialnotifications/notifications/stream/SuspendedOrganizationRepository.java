package com.utn.socialnotifications.notifications.stream;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data JPA repository for {@link SuspendedOrganization}.
 */
public interface SuspendedOrganizationRepository extends JpaRepository<SuspendedOrganization, UUID> {
}
