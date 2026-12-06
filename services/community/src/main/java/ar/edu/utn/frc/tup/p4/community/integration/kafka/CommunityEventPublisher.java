package ar.edu.utn.frc.tup.p4.community.integration.kafka;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentMention;
import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.PendingReportReminder;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentReportEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Single place where the COMMUNITY_* events are assembled and recorded
 * on the outbox for the {@code community.events} topic. Notification events
 * are keyed by {@code recipient_user_id}; {@code COMMUNITY_AGENT_MENTIONED}
 * has no recipient and is keyed by {@code request_id} (D19). Events carrying
 * an {@code actor_user_id} are dropped when that actor is the recipient, so
 * nobody is notified of their own actions.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class CommunityEventPublisher {

    /** Topic the community publishes its notification events to. */
    private static final String TOPIC_COMMUNITY_EVENTS = "community.events";

    /** Event emitted when a forum message mentions {@code @agente} (D19). */
    private static final String EVENT_AGENT_MENTIONED = "COMMUNITY_AGENT_MENTIONED";

    /** Notice emitted when a requested agent reply becomes available. */
    private static final String EVENT_AGENT_REPLY_READY = "COMMUNITY_AGENT_REPLY_READY";

    /** Periodic summary sent to current designated moderators. */
    private static final String EVENT_REPORTS_PENDING = "COMMUNITY_REPORTS_PENDING_REMINDER";

    /** Shared payload field identifying a thread. */
    private static final String FIELD_POST_ID = "post_id";

    /** Shared payload field carrying the thread title. */
    private static final String FIELD_POST_TITLE = "post_title";

    /** Shared payload field identifying a target kind. */
    private static final String FIELD_TARGET_TYPE = "target_type";

    /** Shared payload field identifying a target. */
    private static final String FIELD_TARGET_ID = "target_id";

    /** Longest message text sent to llm-service. */
    private static final int MAX_TEXT_LENGTH = 4000;

    /** Longest parent text sent to llm-service. */
    private static final int MAX_PARENT_TEXT_LENGTH = 2000;

    /** Event emitted when someone answers a question. */
    private static final String EVENT_ANSWER_RECEIVED = "COMMUNITY_ANSWER_RECEIVED";

    /** Event emitted when someone comments a post or an answer. */
    private static final String EVENT_COMMENT_RECEIVED = "COMMUNITY_COMMENT_RECEIVED";

    /** Event emitted when the author of a question accepts one of its answers. */
    private static final String EVENT_ANSWER_ACCEPTED = "COMMUNITY_ANSWER_ACCEPTED";

    /** Event emitted when moderation changes a content. */
    private static final String EVENT_CONTENT_MODERATED = "COMMUNITY_CONTENT_MODERATED";

    /** Event emitted when a report makes the pending queue of a cohort stop being empty. */
    private static final String EVENT_REPORT_CREATED = "COMMUNITY_REPORT_CREATED";

    /** Local context and navigation resolver. */
    private final CommunityNotificationContext context;

    /** Transactional outbox writer that persists the events in the open transaction. */
    private final OutboxWriter outboxWriter;

    /**
     * Creates the publisher on top of the shared outbox writer.
     *
     * @param pContext local thread and navigation resolver
     * @param pOutboxWriter transactional outbox writer
     */
    public CommunityEventPublisher(final OutboxWriter pOutboxWriter, final CommunityNotificationContext pContext) {
        this.outboxWriter = pOutboxWriter;
        this.context = pContext;
    }

    /**
     * Records {@code COMMUNITY_ANSWER_RECEIVED} for the question author.
     *
     * @param post question that received the answer
     * @param answer newly created answer
     */
    public void answerReceived(final PostEntity post, final PostAnswerEntity answer) {
        final UUID recipient = post.getAuthorUserId();
        final UUID actor = answer.getAuthorUserId();
        if (!mustRecord(recipient, actor)) {
            return;
        }
        final Map<String, Object> payload = newPayload(recipient, post.getCohortId());
        payload.put(FIELD_POST_ID, post.getId());
        payload.put(FIELD_POST_TITLE, post.getTitle());
        payload.put("answer_id", answer.getId());
        payload.put(FIELD_TARGET_TYPE, "ANSWER");
        payload.put(FIELD_TARGET_ID, answer.getId());
        payload.put("actor_user_id", actor);
        appendEvent(recipient, post.getCohortId(), EVENT_ANSWER_RECEIVED, payload);
    }

    /**
     * Records {@code COMMUNITY_COMMENT_RECEIVED} for the content author.
     *
     * @param comment newly created comment
     * @param target commented content, a post or an answer
     */
    public void commentReceived(final PostCommentEntity comment, final CommunityEventTarget target) {
        final UUID recipient = target.authorUserId();
        final UUID actor = comment.getAuthorUserId();
        if (!mustRecord(recipient, actor)) {
            return;
        }
        final Map<String, Object> payload = newPayload(recipient, comment.getCohortId());
        payload.put(FIELD_POST_ID, comment.getPostId());
        payload.put(FIELD_POST_TITLE, target.postTitle());
        payload.put(FIELD_TARGET_TYPE, target.targetType().name());
        payload.put(FIELD_TARGET_ID, target.targetId());
        payload.put("comment_id", comment.getId());
        payload.put("actor_user_id", actor);
        appendEvent(recipient, comment.getCohortId(), EVENT_COMMENT_RECEIVED, payload);
    }

    /**
     * Records {@code COMMUNITY_ANSWER_ACCEPTED} for the answer author.
     *
     * @param post question the accepted answer belongs to
     * @param answer accepted answer
     * @param actorUserId user that accepted the answer
     */
    public void answerAccepted(final PostEntity post, final PostAnswerEntity answer, final UUID actorUserId) {
        final UUID recipient = answer.getAuthorUserId();
        if (!mustRecord(recipient, actorUserId)) {
            return;
        }
        final Map<String, Object> payload = newPayload(recipient, post.getCohortId());
        payload.put(FIELD_POST_ID, post.getId());
        payload.put(FIELD_POST_TITLE, post.getTitle());
        payload.put("answer_id", answer.getId());
        payload.put(FIELD_TARGET_TYPE, "ANSWER");
        payload.put(FIELD_TARGET_ID, answer.getId());
        payload.put("actor_user_id", actorUserId);
        appendEvent(recipient, post.getCohortId(), EVENT_ANSWER_ACCEPTED, payload);
    }

    /**
     * Records {@code COMMUNITY_CONTENT_MODERATED} for the content author.
     * The payload carries no actor, so the self-notice rule does not apply.
     *
     * @param target moderated content
     * @param action action applied, such as {@code HIDE} or {@code RESTORE}
     * @param reason reason shown to the content author
     */
    public void contentModerated(final CommunityEventTarget target, final String action, final String reason) {
        final UUID recipient = target.authorUserId();
        if (recipient == null) {
            return;
        }
        final Map<String, Object> payload = newPayload(recipient, target.cohortId());
        payload.put(FIELD_TARGET_TYPE, target.targetType().name());
        payload.put(FIELD_TARGET_ID, target.targetId());
        payload.put(FIELD_POST_TITLE, target.postTitle());
        payload.put("action", action);
        payload.put("action_label", actionLabel(action));
        payload.put("reason", reason);
        appendEvent(recipient, target.cohortId(), EVENT_CONTENT_MODERATED, payload);
    }

    /**
     * Records {@code COMMUNITY_REPORT_CREATED} for one moderator of the cohort.
     * The payload does not name the reporter, who is only used to skip their own notice.
     *
     * @param report newly created report
     * @param recipient moderator that receives the notice
     */
    public void reportCreated(final ContentReportEntity report, final UUID recipient) {
        if (!mustRecord(recipient, report.getReporterUserId())) {
            return;
        }
        final Map<String, Object> payload = newPayload(recipient, report.getCohortId());
        payload.put("report_id", report.getId());
        payload.put("target_type", report.getTargetType());
        payload.put("target_id", report.getTargetId());
        payload.put("reason", report.getReason());
        payload.put("target_url", CommunityNotificationContext.moderationLink(report.getCohortId()));
        outboxWriter.append(TOPIC_COMMUNITY_EVENTS, recipient.toString(), EVENT_REPORT_CREATED, payload,
                report.getCohortId());
    }

    /**
     * Records {@code COMMUNITY_AGENT_MENTIONED} so llm-service answers the
     * pending note. The event has no recipient, so it is keyed by the note id.
     *
     * @param note pending note, whose id is the {@code request_id}
     * @param mention mentioning message and its thread context
     * @param senderRole {@code student} or {@code teacher}
     */
    public void agentMentioned(final PostAgentNoteEntity note, final AgentMention mention,
                               final String senderRole) {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("request_id", note.getId());
        payload.put("course_cohort_id", note.getCohortId());
        payload.put("context_type", mention.trigger().contextType());
        payload.put("context_id", note.getPostId().toString());
        payload.put("message_id", note.getTriggerId().toString());
        payload.put("sender_user_id", note.getRequestedByUserId());
        payload.put("sender_role", senderRole);
        payload.put("text", truncate(mention.text(), MAX_TEXT_LENGTH));
        final Map<String, Object> agentContext = new LinkedHashMap<>();
        agentContext.put("thread_title", mention.threadTitle());
        if (mention.parentText() != null) {
            agentContext.put("parent_text", truncate(mention.parentText(), MAX_PARENT_TEXT_LENGTH));
        }
        payload.put("context", agentContext);
        payload.put("mentioned_at", note.getCreatedAt().toString());
        outboxWriter.append(TOPIC_COMMUNITY_EVENTS, note.getId().toString(), EVENT_AGENT_MENTIONED, payload,
                note.getCohortId());
    }

    /**
     * Appends the event on the outbox, keyed by the recipient.
     *
     * @param recipient user the event is addressed to
     * @param cohortId cohort that owns the event
     * @param eventType name of the community event
     * @param payload event payload in snake_case
     */
    private void appendEvent(final UUID recipient, final UUID cohortId,
            final String eventType, final Map<String, Object> payload) {
        context.enrich(cohortId, payload);
        outboxWriter.append(TOPIC_COMMUNITY_EVENTS, recipient.toString(), eventType, payload, cohortId);
    }

    /**
     * Records a ready notice without copying the generated reply or prompt.
     * @param note completed note requested by the recipient
     * @param post thread containing the note
     */
    public void agentReplyReady(final PostAgentNoteEntity note, final PostEntity post) {
        final UUID recipient = note.getRequestedByUserId();
        final Map<String, Object> payload = newPayload(recipient, note.getCohortId());
        payload.put(FIELD_POST_ID, post.getId());
        payload.put(FIELD_POST_TITLE, post.getTitle());
        payload.put(FIELD_TARGET_TYPE, "AGENT_NOTE");
        payload.put(FIELD_TARGET_ID, note.getId());
        appendEvent(recipient, note.getCohortId(), EVENT_AGENT_REPLY_READY, payload);
    }

    /**
     * Records one summary for a delivery claimed in the current transaction.
     * @param reminder designated moderator and current pending count
     */
    public void reportsPending(final PendingReportReminder reminder) {
        final Map<String, Object> payload = newPayload(reminder.recipientUserId(), reminder.cohortId());
        payload.put("pending_count", reminder.pendingCount());
        payload.put("link", CommunityNotificationContext.moderationLink(reminder.cohortId()));
        appendEvent(reminder.recipientUserId(), reminder.cohortId(), EVENT_REPORTS_PENDING, payload);
    }

    /**
     * Starts a payload with the two keys shared by every event.
     *
     * @param recipient user that receives the event
     * @param cohortId cohort the content belongs to
     * @return payload ready to be completed by the caller
     */
    private Map<String, Object> newPayload(final UUID recipient, final UUID cohortId) {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("recipient_user_id", recipient);
        payload.put("cohort_id", cohortId);
        return payload;
    }

    /**
     * Decides whether an event must be appended for a recipient and actor.
     *
     * @param recipient user that would receive the notice
     * @param actor user that triggered the action
     * @return {@code true} when there is a recipient and it is not the actor
     */
    private static boolean mustRecord(final UUID recipient, final UUID actor) {
        return recipient != null && !recipient.equals(actor);
    }

    /**
     * Spanish copy shown to the content author for a moderation action.
     *
     * @param action moderation action code
     * @return short label, or the code itself when the action is unknown
     */
    private static String actionLabel(final String action) {
        return switch (action) {
            case "HIDE" -> "Ocultamos tu contenido";
            case "RESTORE" -> "Restauramos tu contenido";
            case "DUPLICATE" -> "Marcamos tu pregunta como duplicada";
            case "FEATURE" -> "Destacamos tu pregunta";
            case "CLOSE" -> "Cerramos tu pregunta";
            case "REOPEN" -> "Reabrimos tu pregunta";
            case "LOCK" -> "Bloqueamos tu publicación";
            case "UNLOCK" -> "Desbloqueamos tu publicación";
            default -> action;
        };
    }

    private static String truncate(final String text, final int maxLength) {
        if (text == null || text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, maxLength);
    }
}
