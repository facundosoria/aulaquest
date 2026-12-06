package com.utn.socialnotifications.chat.eligibility;

import com.utn.socialnotifications.chat.conversation.ConversationOffer;
import com.utn.socialnotifications.chat.conversation.CourseSnapshot;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.Person;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import com.utn.socialnotifications.chat.roster.CourseRosterRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Student-to-student eligibility, read from the local roster.
 */
@Service
public class EligibilityService {

    /** Enrollments. */
    private final CourseRosterRepository roster;

    /** Builds a snapshot of one cohort. */
    private final CourseRosterProjector projector;

    /**
     * Creates the service.
     *
     * @param courseRoster enrollments.
     * @param courseRosterProjector snapshots.
     */
    public EligibilityService(final CourseRosterRepository courseRoster,
                              final CourseRosterProjector courseRosterProjector) {
        this.roster = courseRoster;
        this.projector = courseRosterProjector;
    }

    /**
     * Answers whether the caller may start a private chat with the recipient.
     *
     * @param actorId caller.
     * @param recipientId the other student.
     * @return eligible and the smallest shared active cohort, if any.
     */
    @Transactional(readOnly = true)
    public EligibilityResponse check(final UUID actorId, final UUID recipientId) {
        if (actorId == null || recipientId == null || actorId.equals(recipientId)) {
            return new EligibilityResponse(false, null);
        }
        List<UUID> shared = roster.findSharedActiveCourses(actorId, recipientId);
        if (shared.isEmpty()) {
            return new EligibilityResponse(false, null);
        }
        return new EligibilityResponse(true, shared.get(0));
    }

    /**
     * Snapshot of the cohort that legitimizes a student pair.
     *
     * @param actorId one student.
     * @param peerId the other student.
     * @return the snapshot.
     * @throws NotEligibleException when they share no active cohort.
     */
    @Transactional(readOnly = true)
    public CourseSnapshot requireShared(final UUID actorId, final UUID peerId) {
        EligibilityResponse answer = check(actorId, peerId);
        if (!answer.eligible()) {
            throw new NotEligibleException();
        }
        return projector.activeSnapshot(answer.sharedActiveCourseId());
    }

    /**
     * Keeps non-pair offers and adds roster-backed classmate offers.
     *
     * @param actor caller. Only a student is filtered.
     * @param people candidates.
     * @param offers policy offers.
     * @return offers a student may see.
     */
    @Transactional(readOnly = true)
    public List<ConversationOffer> filterClassmates(final Person actor, final List<Person> people,
                                                    final List<ConversationOffer> offers) {
        if (actor == null || actor.role() != ParticipantRole.STUDENT) {
            return offers;
        }
        List<ConversationOffer> kept = new ArrayList<>();
        for (ConversationOffer offer : offers) {
            if (offer.kind() != RoomKind.STUDENT_PAIR) {
                kept.add(offer);
            }
        }
        if (people == null) {
            return kept;
        }
        for (Person peer : people) {
            addClassmate(actor.id(), peer, kept);
        }
        return kept;
    }

    private void addClassmate(final UUID actorId, final Person peer, final List<ConversationOffer> kept) {
        if (peer == null || peer.role() != ParticipantRole.STUDENT || peer.id().equals(actorId)) {
            return;
        }
        List<UUID> shared = roster.findSharedActiveCourses(actorId, peer.id());
        if (!shared.isEmpty()) {
            kept.add(new ConversationOffer(RoomKind.STUDENT_PAIR, shared.get(0), peer.id(), RoomAccess.OPEN));
        }
    }
}
