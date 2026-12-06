package ar.edu.utn.frc.tup.p4.community.agentnotes.services;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentMention;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteStatus;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.MentionDetector;
import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventPublisher;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns a forum mention of {@code @agente} into a pending agent note and its
 * {@code COMMUNITY_AGENT_MENTIONED} event, inside the transaction that stores
 * the message (D19). Callers already checked that the community is writable;
 * this service applies the rules of the agent itself and stays silent when a
 * rule says no, because the message must be stored anyway. The one exception is
 * the per-user rate limit: it stores a LIMITED note so the user sees why the
 * agent did not answer, and still publishes no event.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AgentNoteRequestService {

    /** Logger of the service. */
    private static final Logger LOG = LoggerFactory.getLogger(AgentNoteRequestService.class);

    /** Post type the agent must never answer, so it does not solve the challenge. */
    private static final String TYPE_CHALLENGE_RESOLUTION = "CHALLENGE_RESOLUTION";

    /** Thread statuses where the agent does not answer. */
    private static final Set<String> CLOSED_STATUSES = Set.of("LOCKED", "CLOSED", "HIDDEN");

    /** Roles sent to llm-service as {@code teacher}. */
    private static final Set<CommunityRole> TEACHER_ROLES = Set.of(
            CommunityRole.ADMIN, CommunityRole.GESTOR, CommunityRole.PROFESSOR, CommunityRole.PROFESSOR_READ_ONLY);

    /** Window of the per-user rate limit on a thread. */
    private static final Duration RATE_WINDOW = Duration.ofHours(1);

    /** Agent note repository. */
    private final PostAgentNoteJpaRepository notes;

    /** Cohort role resolution, for the sender role. */
    private final CohortPermissionService permissionService;

    /** Publisher of the community events. */
    private final CommunityEventPublisher eventPublisher;

    /** Notes a user may request on one thread per hour. */
    private final long maxNotesPerHour;

    /**
     * Constructs the service.
     *
     * @param pNotes agent note repository
     * @param pPermissionService cohort permission service
     * @param pEventPublisher community event publisher
     * @param pMaxNotesPerHour notes a user may request on one thread per hour
     */
    public AgentNoteRequestService(final PostAgentNoteJpaRepository pNotes,
                                   final CohortPermissionService pPermissionService,
                                   final CommunityEventPublisher pEventPublisher,
                                   @Value("${app.agent-notes.max-per-user-thread-hour:3}") final long pMaxNotesPerHour) {
        this.notes = pNotes;
        this.permissionService = pPermissionService;
        this.eventPublisher = pEventPublisher;
        this.maxNotesPerHour = pMaxNotesPerHour;
    }

    /**
     * Requests a note when a new post, answer or comment mentions the agent.
     *
     * @param mention new message and its thread
     * @param requester author of the message
     * @param knownRole cohort role the caller already resolved, or null to resolve it here
     * @return true when a PENDING note was created and the event recorded; false when no event was
     *         recorded, including when the user hit the rate limit and a LIMITED note was stored instead
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean onNewMessage(final AgentMention mention, final UserIdentity requester,
                                final CommunityRole knownRole) {
        return MentionDetector.mentions(mention.text(), mention.textFormat()) && request(mention, requester, knownRole);
    }

    /**
     * Requests a note when an edit adds a mention the message did not have.
     *
     * @param mention edited message, with its new text, and its thread
     * @param previousText text before the edit
     * @param requester user that edited the message
     * @param knownRole cohort role the caller already resolved, or null to resolve it here
     * @return true when a PENDING note was created and the event recorded; false when no event was
     *         recorded, including when the user hit the rate limit and a LIMITED note was stored instead
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean onEditedMessage(final AgentMention mention, final String previousText,
                                   final UserIdentity requester, final CommunityRole knownRole) {
        return onEditedMessage(mention, previousText, mention.textFormat(), requester, knownRole);
    }

    /**
     * Requests a note when an edit adds a mention the message did not have, reading the text
     * before the edit in the format it had then.
     *
     * @param mention edited message, with its new text, and its thread
     * @param previousText text before the edit
     * @param previousFormat format of the text before the edit
     * @param requester user that edited the message
     * @param knownRole cohort role the caller already resolved, or null to resolve it here
     * @return true when a PENDING note was created and the event recorded; false when no event was
     *         recorded, including when the user hit the rate limit and a LIMITED note was stored instead
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean onEditedMessage(final AgentMention mention, final String previousText,
                                   final String previousFormat, final UserIdentity requester,
                                   final CommunityRole knownRole) {
        return MentionDetector.addedMention(previousText, previousFormat, mention.text(), mention.textFormat())
                && request(mention, requester, knownRole);
    }

    private boolean request(final AgentMention mention, final UserIdentity requester,
                            final CommunityRole knownRole) {
        if (requester == null || requester.userId() == null || !allowedOnThread(mention)) {
            return false;
        }
        final Instant now = Instant.now();
        final long recent = notes.countRequestsInWindow(
                mention.postId(), requester.userId(), now.minus(RATE_WINDOW));
        if (recent >= maxNotesPerHour) {
            // The mention must not vanish: a LIMITED note tells the user why nobody answered.
            // It is never sent to llm-service and does not count toward the limit.
            final PostAgentNoteEntity limited = newNote(mention, requester, now, AgentNoteStatus.LIMITED);
            limited.setRateLimited(true);
            final boolean stored = notes.insertRateLimitedIfAbsent(limited);
            LOG.info("Agent note rate limit reached: user={}, post={}, message={}, stored={}",
                    requester.userId(), mention.postId(), mention.triggerId(), stored);
            return false;
        }

        final PostAgentNoteEntity note = newNote(mention, requester, now, AgentNoteStatus.PENDING);
        // One statement for the check and the insert: a concurrent request on the same message
        // waits and then skips, instead of breaking the transaction that stores the message.
        if (!notes.insertPendingIfAbsent(note)) {
            LOG.info("Agent note already pending for message={}", mention.triggerId());
            return false;
        }

        final CommunityRole role = knownRole != null
                ? knownRole : permissionService.resolveRole(mention.cohortId(), requester);
        eventPublisher.agentMentioned(note, mention, TEACHER_ROLES.contains(role) ? "teacher" : "student");
        return true;
    }

    private static PostAgentNoteEntity newNote(final AgentMention mention, final UserIdentity requester,
                                               final Instant now, final AgentNoteStatus status) {
        final PostAgentNoteEntity note = new PostAgentNoteEntity();
        note.setId(UUID.randomUUID());
        note.setCohortId(mention.cohortId());
        note.setPostId(mention.postId());
        note.setAnswerId(mention.answerId());
        note.setCommentId(mention.commentId());
        note.setTriggerType(mention.trigger().name());
        note.setTriggerId(mention.triggerId());
        note.setRequestedByUserId(requester.userId());
        note.setStatus(status.name());
        note.setCreatedAt(now);
        note.setUpdatedAt(now);
        return note;
    }

    private static boolean allowedOnThread(final AgentMention mention) {
        return !TYPE_CHALLENGE_RESOLUTION.equalsIgnoreCase(mention.postType())
                && (mention.postStatus() == null || !CLOSED_STATUSES.contains(mention.postStatus()));
    }
}
