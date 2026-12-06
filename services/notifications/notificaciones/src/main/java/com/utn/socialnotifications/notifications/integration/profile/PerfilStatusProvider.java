package com.utn.socialnotifications.notifications.integration.profile;

import java.util.List;

/**
 * Port interface defining the contract to retrieve the profile
 * and onboarding status of active students.
 * Isolates the domain from the underlying data retrieval strategy.
 */
@SuppressWarnings("PMD.CommentSize")
public interface PerfilStatusProvider {

    /**
     * Retrieves the account status for all currently active students.
     * Note: This method must not apply any time-based filtering.
     * It assumes the source already filters out inactive accounts.
     *
     * @return a list containing the status of active students.
     */
    List<StudentAccountStatus> findActiveStudentsStatus();
}
