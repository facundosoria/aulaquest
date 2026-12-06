package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.entities.ProcessedInvitationEvent;
import ar.edu.utn.frc.tup.p4.entities.ProcessedInvitationEventId;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.events.MailEventPayloads.MailDeliveryResult;
import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.ClassifiedEntry;
import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.CohortInvitationProgress;
import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.CohortInvitationsClassified;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedInvitationEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Applies to the roster what the other services report about an invitation:
 * how the users service classified each email, how far the student got, and
 * what became of the mail. Each event is applied to an entry once, however
 * many times it is delivered, and an event that does not apply is ignored
 * with a log, never raised, so a stray status cannot stall the topic.
 */
@Service
public class InvitationEventHandler {

    /** Step reported when the student confirmed the email. */
    private static final String REGISTERED_STEP = "REGISTERED";

    /** Step reported when the student entered the course code. */
    private static final String REDEEMED_STEP = "REDEEMED";

    /** Step reported when the student ran out of attempts. */
    private static final String LOCKED_STEP = "LOCKED";

    /** Expiries this close are one link: it absorbs the stored precision. */
    private static final Duration SAME_LINK_TOLERANCE = Duration.ofMillis(1);

    /** Records events that did not apply. */
    private static final Logger LOG = LoggerFactory.getLogger(InvitationEventHandler.class);

    /** Roster persistence access. */
    private final StudentRosterRepository rosterRepository;

    /** Events already applied. */
    private final ProcessedInvitationEventRepository processedEvents;

    /** Enrolls the student that redeemed the invitation. */
    private final InvitationRedeemEnroller redeemEnroller;

    /**
     * Creates the handler.
     * @param rosters roster persistence access
     * @param processed events already applied
     * @param enroller enrolls the student that redeemed the invitation
     */
    public InvitationEventHandler(StudentRosterRepository rosters, ProcessedInvitationEventRepository processed,
                                  InvitationRedeemEnroller enroller) {
        this.rosterRepository = rosters;
        this.processedEvents = processed;
        this.redeemEnroller = enroller;
    }

    /**
     * Applies how the users service classified the emails of a batch.
     * @param eventId identifier of the event
     * @param event classification of the batch
     */
    @Transactional
    public void classified(UUID eventId, CohortInvitationsClassified event) {
        List<ClassifiedEntry> entries = event.entries() == null ? List.of() : event.entries();
        for (ClassifiedEntry entry : entries) {
            claim(eventId, entry.rosterEntryId(), "COHORT_INVITATIONS_CLASSIFIED", event.courseCohortId())
                    .ifPresent(row -> save(row, applyClassification(row, entry)));
        }
    }

    /**
     * Applies one entry. When users says no mail was queued, or an earlier
     * entry of the same cohort and email holds the same link, the link was
     * reused: no mail and no delivery result follow.
     * @param row roster entry the answer is about
     * @param entry classification of the entry
     * @return true when the entry changed
     */
    private boolean applyClassification(StudentRoster row, ClassifiedEntry entry) {
        Instant expiresAt = entry.expiresAt();
        if (InvitationTransitions.mayReuseALink(row, entry.kind(), expiresAt)
                && !Boolean.TRUE.equals(entry.mailQueued())) {
            UUID rosterEntryId = row.getId();
            Optional<StudentRoster> earlier = rosterRepository.findHoldersOfTheSameLink(
                    row.getCourseCohort().getId(), row.getInstitutionalEmail(),
                    expiresAt.minus(SAME_LINK_TOLERANCE), expiresAt.plus(SAME_LINK_TOLERANCE))
                    .stream().filter(holder -> !rosterEntryId.equals(holder.getId())).findFirst();
            if (earlier.isPresent() || Boolean.FALSE.equals(entry.mailQueued())) {
                Instant earlierSentAt = earlier.map(StudentRoster::getLastSentAt).orElse(null);
                LOG.info("Roster entry {} got a live link: no mail was sent for it", rosterEntryId);
                return InvitationTransitions.reusedLink(row, entry.kind(), expiresAt, earlierSentAt);
            }
        }
        return InvitationTransitions.classified(row, entry.kind(), entry.reason(), expiresAt);
    }

    /**
     * Applies a step of a student's invitation.
     * @param eventId identifier of the event
     * @param event step the student reached
     */
    @Transactional
    public void progress(UUID eventId, CohortInvitationProgress event) {
        String step = String.valueOf(event.step());
        if (!List.of(REGISTERED_STEP, REDEEMED_STEP, LOCKED_STEP).contains(step)) {
            LOG.warn("Ignoring invitation progress with unknown step {}", step);
            return;
        }
        claim(eventId, event.rosterEntryId(), "COHORT_INVITATION_PROGRESS", event.courseCohortId())
                .ifPresent(row -> applyStep(row, step, event));
    }

    /**
     * Applies what Notifications reported about a mail.
     * @param eventId identifier of the event
     * @param event delivery result
     */
    @Transactional
    public void deliveryResult(UUID eventId, MailDeliveryResult event) {
        UUID rosterEntryId = parseEntryId(event.correlationId());
        if (rosterEntryId == null) {
            LOG.warn("Ignoring a delivery result whose correlationId is not a roster entry: {}",
                    event.correlationId());
            return;
        }
        claim(eventId, rosterEntryId, "MAIL_DELIVERY_RESULT", null)
                .ifPresent(row -> save(row, InvitationTransitions.deliveryResult(row, event)));
    }

    private void applyStep(StudentRoster row, String step, CohortInvitationProgress event) {
        switch (step) {
            case REGISTERED_STEP -> save(row, InvitationTransitions.registered(row, event.occurredAt()));
            case LOCKED_STEP -> save(row, InvitationTransitions.locked(row));
            default -> redeemEnroller.enroll(row, event.userId(), event.studentNumber());
        }
    }

    /**
     * Finds the entry an event is about and records the event as applied.
     * @param eventId event being applied
     * @param rosterEntryId entry the event is about
     * @param eventType kind of event, for the record
     * @param expectedCohortId cohort the entry must belong to, null to skip the check
     * @return the entry, or empty when the event is a repeat or does not apply
     */
    private Optional<StudentRoster> claim(UUID eventId, UUID rosterEntryId, String eventType,
                                          UUID expectedCohortId) {
        if (eventId == null || rosterEntryId == null) {
            LOG.warn("Ignoring {} without eventId or rosterEntryId", eventType);
            return Optional.empty();
        }
        ProcessedInvitationEventId id = new ProcessedInvitationEventId(eventId, rosterEntryId);
        if (processedEvents.existsById(id)) {
            return Optional.empty();
        }
        Optional<StudentRoster> row = rosterRepository.findByIdAndActiveTrue(rosterEntryId);
        if (row.isEmpty()) {
            LOG.warn("Ignoring {} for roster entry {}: it does not exist or was removed", eventType, rosterEntryId);
            return Optional.empty();
        }
        if (OrganizationScope.current() != null) {
            OrganizationScope.requireVisible(row.get().getCourseCohort().getOrganizationId());
        }
        if (expectedCohortId != null && !expectedCohortId.equals(row.get().getCourseCohort().getId())) {
            LOG.warn("Ignoring {} for roster entry {}: it belongs to another cohort", eventType, rosterEntryId);
            return Optional.empty();
        }
        processedEvents.save(new ProcessedInvitationEvent(id, eventType, Instant.now()));
        return row;
    }

    private void save(StudentRoster row, boolean changed) {
        if (changed) {
            rosterRepository.save(row);
        }
    }

    private UUID parseEntryId(String correlationId) {
        try {
            return correlationId == null ? null : UUID.fromString(correlationId);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
