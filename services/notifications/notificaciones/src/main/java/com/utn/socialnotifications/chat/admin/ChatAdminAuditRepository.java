package com.utn.socialnotifications.chat.admin;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Append-only audit trail of the administrative support actions (HU3/5, T06).
 */
public interface ChatAdminAuditRepository extends JpaRepository<ChatAdminAudit, UUID> {
}
