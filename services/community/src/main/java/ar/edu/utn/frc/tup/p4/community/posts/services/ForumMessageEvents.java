package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentMention;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteTrigger;
import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteRequestService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityActivityPublisher;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventPublisher;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventTarget;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventTargetType;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Records what follows storing an answer or a comment, inside the same
 * transaction: the notification event for the author of the replied content
 * and, when the message mentions {@code @agente}, the agent note (D19).
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ForumMessageEvents {

    /** Lifecycle notifications. */
    private final CommunityActivityPublisher activities;

    /** Publisher of the community notification events. */
    private final CommunityEventPublisher notifications;

    /** Agent note requests on mentions. */
    private final AgentNoteRequestService agentNotes;

    /**
     * Constructs the component.
     *
     * @param pNotifications community event publisher
     * @param pActivities lifecycle notification publisher
     * @param pAgentNotes agent note requests on mentions
     */
    public ForumMessageEvents(final CommunityEventPublisher pNotifications,
                              final AgentNoteRequestService pAgentNotes,
                              final CommunityActivityPublisher pActivities) {
        this.activities = pActivities;
        this.notifications = pNotifications;
        this.agentNotes = pAgentNotes;
    }

    /**
     * Notifies the question author and requests an agent note when the answer mentions it.
     *
     * @param post answered question
     * @param answer stored answer
     * @param author author of the answer
     * @param authorRole cohort role the author already resolved, so that no remote call runs here
     */
    public void answerCreated(final PostEntity post, final PostAnswerEntity answer, final UserIdentity author,
                              final CommunityRole authorRole) {
        notifications.answerReceived(post, answer);
        agentNotes.onNewMessage(answerMention(post, answer), author, authorRole);
    }

    /**
     * Requests an agent note when an edit adds a mention the answer did not have.
     *
     * @param post question the answer belongs to
     * @param answer answer with its new text
     * @param previousText text before the edit
     * @param previousFormat format of the text before the edit
     * @param editor user that edited the answer
     * @param editorRole effective cohort role of the editor
     */
    public void answerEdited(final PostEntity post, final PostAnswerEntity answer, final String previousText,
                             final String previousFormat, final UserIdentity editor,
                             final CommunityRole editorRole) {
        agentNotes.onEditedMessage(answerMention(post, answer), previousText, previousFormat, editor, editorRole);
        if (!Objects.equals(previousText, answer.getContentMarkdown())
                || !Objects.equals(previousFormat, answer.getContentFormat())) {
            activities.contentEdited(new CommunityEventTarget(post.getCohortId(), CommunityEventTargetType.ANSWER,
                    answer.getId(), answer.getAuthorUserId(), null), List.of("body"), editor.userId());
        }
    }

    /**
     * Notifies the author of an accepted answer.
     *
     * @param post question the answer belongs to
     * @param answer accepted answer
     * @param actorUserId user that accepted it
     */
    public void answerAccepted(final PostEntity post, final PostAnswerEntity answer, final UUID actorUserId) {
        notifications.answerAccepted(post, answer, actorUserId);
    }

    /**
     * Notifies the author of the commented content and requests an agent note
     * when the comment mentions it.
     *
     * @param post thread of the comment
     * @param comment stored comment
     * @param target commented post or answer
     * @param parentText text of the commented post or answer
     * @param author author of the comment
     * @param authorRole cohort role the author already resolved, so that no remote call runs here
     */
    public void commentCreated(final PostEntity post, final PostCommentEntity comment,
                               final CommunityEventTarget target, final String parentText,
                               final UserIdentity author, final CommunityRole authorRole) {
        notifications.commentReceived(comment, target);
        agentNotes.onNewMessage(new AgentMention(post.getCohortId(), post.getId(), post.getPostType(),
                post.getStatus(), post.getTitle(), AgentNoteTrigger.COMMENT, comment.getId(), comment.getAnswerId(),
                comment.getId(), comment.getContentText(), parentText, comment.getContentFormat()),
                author, authorRole);
    }

    private static AgentMention answerMention(final PostEntity post, final PostAnswerEntity answer) {
        return new AgentMention(post.getCohortId(), post.getId(), post.getPostType(), post.getStatus(),
                post.getTitle(), AgentNoteTrigger.ANSWER, answer.getId(), answer.getId(), null,
                answer.getContentMarkdown(), post.getContentMarkdown(), answer.getContentFormat());
    }
}
