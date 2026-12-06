package ar.edu.utn.frc.tup.p4.events;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Payload contracts for events consumed from user.events. */
public interface UserEventPayloads {

    /**
     * Student that registered and activated the email. userId is the same
     * identifier that later arrives as X-User-Id from the gateway.
     * @param userId student identifier owned by the users service
     * @param studentNumber roster number declared during registration
     * @param invitationCode code of the Course Cohort chosen when registering
     * @param institutionalEmail email users matches the roster by, may be absent
     */
    record StudentRegistered(
            UUID userId,
            String studentNumber,
            String invitationCode,
            String institutionalEmail) {
    }

    // E2: how users classified each email of an invitation batch.
    record CohortInvitationsClassified(
            UUID batchId,
            UUID courseCohortId,
            List<ClassifiedEntry> entries) {
    }

    // mailQueued: true if users queued a mail, false if it reused a live link
    // and sent none, null if it does not say (older users version).
    record ClassifiedEntry(
            UUID rosterEntryId,
            String kind,
            String reason,
            Instant expiresAt,
            Boolean mailQueued) {
    }

    // E3: a step of one student's invitation: REGISTERED, REDEEMED or LOCKED.
    // studentNumber is the legajo of the account; null on LOCKED, for an account
    // without one and on events from a users version that did not send it.
    record CohortInvitationProgress(
            UUID rosterEntryId,
            UUID courseCohortId,
            String step,
            UUID userId,
            String studentNumber,
            Instant occurredAt) {
    }
}
