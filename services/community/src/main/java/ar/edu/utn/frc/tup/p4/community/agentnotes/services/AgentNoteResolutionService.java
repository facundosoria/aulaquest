package ar.edu.utn.frc.tup.p4.community.agentnotes.services;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteStatus;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentResolution;
import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventPublisher;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Completes a pending agent note with the answer of llm-service. Marking the
 * event as processed and updating the note happen in one transaction, as in
 * {@code ChallengeClosureService}. The answer is stored even when the thread
 * was closed, locked or hidden meanwhile; reads apply the usual masking.
 */
@Service
@Transactional
@SuppressWarnings("PMD.CommentSize")
public class AgentNoteResolutionService {

    /** Logger of the service. */
    private static final Logger LOG = LoggerFactory.getLogger(AgentNoteResolutionService.class);

    /** Agent note repository. */
    private final PostAgentNoteJpaRepository notes;

    /** Deduplication store of processed events. */
    private final ProcessedEventRepository processedEventRepository;

    /** Cohort ownership lookup for validating the response organization. */
    private final CohortCommunityJpaRepository communities;

    /** Threads used for ready notice destinations. */
    private final PostJpaRepository posts;

    /** Publishes inside the completion transaction. */
    private final CommunityEventPublisher publisher;

    /**
     * Constructs the service.
     *
     * @param pNotes agent note repository
     * @param pProcessedEventRepository deduplication store
     * @param pCommunities persisted cohort organizations
     * @param pPosts thread repository
     * @param pPublisher transactional publisher
     */
    public AgentNoteResolutionService(final PostAgentNoteJpaRepository pNotes,
                                      final ProcessedEventRepository pProcessedEventRepository,
                                      final CohortCommunityJpaRepository pCommunities,
                                      final PostJpaRepository pPosts,
                                      final CommunityEventPublisher pPublisher) {
        this.notes = pNotes;
        this.processedEventRepository = pProcessedEventRepository;
        this.communities = pCommunities;
        this.posts = pPosts;
        this.publisher = pPublisher;
    }

    /**
     * Applies an answer to its note. Answers for unknown notes (chat uses the
     * same event), for another cohort, or for notes already completed are
     * acknowledged and ignored.
     *
     * @param eventId event identifier, for deduplication
     * @param topic topic the event came from
     * @param organizationId owning organization from the event envelope
     * @param resolution answer of llm-service
     * @return true when the note changed
     */
    public boolean resolve(final UUID eventId, final String topic, final UUID organizationId,
            final AgentResolution resolution) {
        if (organizationId == null) {
            throw new IllegalArgumentException("Event is missing organization_id");
        }
        if (!processedEventRepository.markProcessed(eventId, topic, organizationId)) {
            LOG.info("Ignoring duplicate event_id={} on {}", eventId, topic);
            return false;
        }
        final Optional<PostAgentNoteEntity> found = notes.findByIdForUpdate(resolution.requestId());
        if (found.isEmpty()) {
            LOG.info("Ignoring AGENT_MENTION_RESOLVED for an unknown note request_id={}", resolution.requestId());
            return false;
        }
        final PostAgentNoteEntity note = found.get();
        final CohortCommunityEntity community = communities.findByCohortId(note.getCohortId())
                .orElseThrow(() -> new IllegalStateException("Agent note cohort has no persisted community"));
        if (!organizationId.equals(community.getOrganizationId())) {
            throw new IllegalArgumentException("AGENT_MENTION_RESOLVED organization_id does not own the note");
        }
        if (!note.getCohortId().equals(resolution.cohortId())) {
            LOG.warn("Ignoring AGENT_MENTION_RESOLVED for request_id={} from another cohort", note.getId());
            return false;
        }
        if (!AgentNoteStatus.PENDING.name().equals(note.getStatus())) {
            LOG.info("Agent note request_id={} already {}", note.getId(), note.getStatus());
            return false;
        }

        final AgentNoteStatus status = resolution.status();
        note.setStatus(status.name());
        note.setReplyMarkdown(status.keepsReply() ? resolution.replyText() : null);
        note.setCitations(status.keepsReply() ? resolution.citationsJson() : null);
        note.setUpdatedAt(Instant.now());
        notes.save(note);
        if (status == AgentNoteStatus.READY && notes.isReplyVisible(note.getId())) {
            posts.findById(note.getPostId()).ifPresent(post -> publisher.agentReplyReady(note, post));
        }
        LOG.info("Agent note request_id={} resolved as {}", note.getId(), status);
        return true;
    }
}
