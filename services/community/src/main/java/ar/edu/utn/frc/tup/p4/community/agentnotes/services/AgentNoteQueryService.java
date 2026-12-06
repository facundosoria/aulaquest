package ar.edu.utn.frc.tup.p4.community.agentnotes.services;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteTrigger;
import ar.edu.utn.frc.tup.p4.community.agentnotes.dtos.AgentNoteAuthorResponse;
import ar.edu.utn.frc.tup.p4.community.agentnotes.dtos.AgentNoteCitationResponse;
import ar.edu.utn.frc.tup.p4.community.agentnotes.dtos.AgentNoteResponse;
import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostVisibilityService;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Builds the agent notes of a thread for a viewer that may already read it.
 * Masking follows the answers: a deleted note shows no content, and a hidden
 * one only to staff and student moderators. A note also takes the hidden or
 * deleted state of the message that called the agent.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AgentNoteQueryService {

    /** Logger of the service. */
    private static final Logger LOG = LoggerFactory.getLogger(AgentNoteQueryService.class);

    /** Post status of a question hidden by moderation. */
    private static final String STATUS_HIDDEN = "HIDDEN";

    /** Type of the stored citations JSON. */
    private static final TypeReference<List<AgentNoteCitationResponse>> CITATIONS =
            new TypeReference<>() { };

    /** Agent note repository. */
    private final PostAgentNoteJpaRepository notes;

    /** Answer repository, for the state of mentioning answers. */
    private final PostAnswerJpaRepository answers;

    /** Comment repository, for the state of mentioning comments. */
    private final PostCommentJpaRepository comments;

    /** Visibility rules shared with the thread detail. */
    private final PostVisibilityService visibility;

    /** Reader of the stored citations. */
    private final ObjectMapper objectMapper;

    /**
     * Constructs the service.
     *
     * @param pNotes agent note repository
     * @param pAnswers answer repository
     * @param pComments comment repository
     * @param pVisibility post visibility service
     * @param pObjectMapper Jackson mapper
     */
    public AgentNoteQueryService(final PostAgentNoteJpaRepository pNotes,
                                 final PostAnswerJpaRepository pAnswers,
                                 final PostCommentJpaRepository pComments,
                                 final PostVisibilityService pVisibility,
                                 final ObjectMapper pObjectMapper) {
        this.notes = pNotes;
        this.answers = pAnswers;
        this.comments = pComments;
        this.visibility = pVisibility;
        this.objectMapper = pObjectMapper;
    }

    /**
     * Lists the notes of a thread, oldest first, masked for the viewer.
     *
     * @param post thread the viewer may read
     * @param viewer viewer enriched with the effective cohort role
     * @return notes of the thread
     */
    @Transactional(readOnly = true)
    public List<AgentNoteResponse> notesFor(final PostEntity post, final UserIdentity viewer) {
        final List<PostAgentNoteEntity> found = notes.findByPostIdOrderByCreatedAtAsc(post.getId());
        if (found.isEmpty()) {
            return List.of();
        }
        final Map<UUID, TriggerState> triggers = triggerStates(post, found);
        final boolean seesHidden = visibility.seesHiddenContent(viewer);
        return found.stream()
                .map(note -> toResponse(note, triggers.getOrDefault(note.getTriggerId(), TriggerState.VISIBLE),
                        seesHidden))
                .toList();
    }

    private AgentNoteResponse toResponse(final PostAgentNoteEntity note, final TriggerState trigger,
                                         final boolean seesHidden) {
        final boolean deleted = note.isDeleted() || trigger.deleted();
        final boolean hidden = note.isHidden() || trigger.hidden();
        final boolean masked = deleted || hidden && !seesHidden;
        return new AgentNoteResponse(note.getId(), note.getTriggerType(), note.getTriggerId(), note.getAnswerId(),
                note.getCommentId(), note.getStatus(),
                masked ? null : note.getReplyMarkdown(),
                masked ? List.of() : readCitations(note),
                AgentNoteAuthorResponse.AGENT, hidden, note.isRateLimited(), note.getCreatedAt());
    }

    private Map<UUID, TriggerState> triggerStates(final PostEntity post, final List<PostAgentNoteEntity> found) {
        final Map<UUID, TriggerState> states = new HashMap<>();
        states.put(post.getId(), new TriggerState(STATUS_HIDDEN.equals(post.getStatus()), post.isDeleted()));
        final Set<UUID> answerIds = idsOf(found, AgentNoteTrigger.ANSWER);
        if (!answerIds.isEmpty()) {
            answers.findAllById(answerIds).forEach((PostAnswerEntity answer) ->
                    states.put(answer.getId(), new TriggerState(answer.isHidden(), answer.isDeleted())));
        }
        final Set<UUID> commentIds = idsOf(found, AgentNoteTrigger.COMMENT);
        if (!commentIds.isEmpty()) {
            final List<PostCommentEntity> triggers = comments.findAllById(commentIds);
            final Map<UUID, PostAnswerEntity> parents = parentAnswersOf(triggers);
            triggers.forEach(comment -> {
                final PostAnswerEntity parent = comment.getAnswerId() == null ? null : parents.get(comment.getAnswerId());
                states.put(comment.getId(), new TriggerState(
                        comment.isHidden() || parent != null && parent.isHidden(),
                        comment.isDeleted() || parent != null && parent.isDeleted()));
            });
        }
        return states;
    }

    private Map<UUID, PostAnswerEntity> parentAnswersOf(final List<PostCommentEntity> triggers) {
        final Set<UUID> answerIds = triggers.stream()
                .map(PostCommentEntity::getAnswerId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        final Map<UUID, PostAnswerEntity> parents = new HashMap<>();
        answers.findAllById(answerIds).forEach(answer -> parents.put(answer.getId(), answer));
        return parents;
    }

    private static Set<UUID> idsOf(final List<PostAgentNoteEntity> found, final AgentNoteTrigger trigger) {
        return found.stream()
                .filter(note -> trigger.name().equals(note.getTriggerType()))
                .map(PostAgentNoteEntity::getTriggerId)
                .collect(Collectors.toSet());
    }

    private List<AgentNoteCitationResponse> readCitations(final PostAgentNoteEntity note) {
        if (note.getCitations() == null) {
            return List.of();
        }
        try {
            return objectMapper.readValue(note.getCitations(), CITATIONS);
        } catch (final JsonProcessingException e) {
            LOG.warn("Unreadable citations on agent note {}", note.getId(), e);
            return List.of();
        }
    }

    /**
     * Moderation state of the message that called the agent.
     *
     * @param hidden whether the message is hidden
     * @param deleted whether the message is deleted
     */
    private record TriggerState(boolean hidden, boolean deleted) {

        /** State of a message that is neither hidden nor deleted. */
        private static final TriggerState VISIBLE = new TriggerState(false, false);
    }
}
