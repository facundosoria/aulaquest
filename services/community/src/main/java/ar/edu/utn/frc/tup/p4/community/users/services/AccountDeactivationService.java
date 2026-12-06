package ar.edu.utn.frc.tup.p4.community.users.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortModeratorAssignmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserDisplayNames;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserMiniProfiles;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies an account deactivation published by users-service (HU-C5.1-T2).
 */
@Service
public class AccountDeactivationService {

    /** {@code revocation_reason} of the assignments a deactivation revokes. */
    static final String REVOCATION_REASON = "ACCOUNT_DEACTIVATED";

    /** Cached display names from users-service. */
    private final UserDisplayNames names;

    /** Cached mini profiles from users-service. */
    private final UserMiniProfiles profiles;

    /** Student moderator assignments. */
    private final CohortModeratorAssignmentJpaRepository assignments;

    /**
     * Creates the service.
     * @param userDisplayNames cached display names from users-service
     * @param userMiniProfiles cached mini profiles from users-service
     * @param moderatorAssignments student moderator assignments
     */
    public AccountDeactivationService(final UserDisplayNames userDisplayNames,
                                      final UserMiniProfiles userMiniProfiles,
                                      final CohortModeratorAssignmentJpaRepository moderatorAssignments) {
        this.names = userDisplayNames;
        this.profiles = userMiniProfiles;
        this.assignments = moderatorAssignments;
    }

    /**
     * Forgets what is cached about the account and revokes its moderator assignments.
     * @param userId deactivated account
     * @param deactivatedBy user who deactivated it
     * @param deactivatedAt when it was deactivated
     * @return number of moderator assignments revoked
     */
    // The assignments stop at the deactivation instant, not when the event is
    // read: it may arrive late. Applying it twice changes nothing.
    @Transactional
    public int deactivate(final UUID userId, final UUID deactivatedBy, final Instant deactivatedAt) {
        names.evict(userId);
        profiles.evict(userId);
        return assignments.revokeActiveAssignmentsOf(userId, deactivatedAt, deactivatedBy, REVOCATION_REASON);
    }
}
