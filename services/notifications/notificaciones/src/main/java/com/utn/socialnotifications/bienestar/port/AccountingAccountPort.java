package com.utn.socialnotifications.bienestar.port;

import java.util.Optional;
import java.util.UUID;

/**
 * Reads the lives account owned by Accounting.
 */
public interface AccountingAccountPort {

    /**
     * Reads the current account of one student in one course.
     *
     * @param courseId course cohort identifier.
     * @param organizationId organization that owns the course.
     * @param studentId student identifier.
     * @return account snapshot, or empty when Accounting cannot answer.
     */
    Optional<AccountingAccountSnapshot> accountFor(UUID courseId, UUID organizationId, UUID studentId);
}
