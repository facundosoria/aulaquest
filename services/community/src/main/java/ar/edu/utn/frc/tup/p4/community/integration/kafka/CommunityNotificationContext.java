package ar.edu.utn.frc.tup.p4.community.integration.kafka;

import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Adds local thread context and frontend destinations without remote calls. */
@Component
public class CommunityNotificationContext {

    /** Payload field carrying the frontend destination. */
    private static final String LINK_FIELD = "link";

    /** Moderation action redirecting to the canonical question. */
    private static final String DUPLICATE_ACTION = "DUPLICATE";

    /** Thread persistence, including managed edits in the current transaction. */
    private final PostJpaRepository posts;
    /** Answer ownership of threads. */
    private final PostAnswerJpaRepository answers;
    /** Comment ownership of threads. */
    private final PostCommentJpaRepository comments;
    /** Agent note ownership of threads. */
    private final PostAgentNoteJpaRepository notes;

    /**
     * Creates the local context resolver.
     * @param pPosts thread repository
     * @param pAnswers answer repository
     * @param pComments comment repository
     * @param pNotes agent note repository
     */
    public CommunityNotificationContext(final PostJpaRepository pPosts, final PostAnswerJpaRepository pAnswers,
                                        final PostCommentJpaRepository pComments, final PostAgentNoteJpaRepository pNotes) {
        this.posts = pPosts;
        this.answers = pAnswers;
        this.comments = pComments;
        this.notes = pNotes;
    }

    /**
     * Completes content notices and preserves explicit cohort destinations.
     * @param cohortId persisted cohort that owns the event
     * @param payload notification fields to enrich
     */
    public void enrich(final UUID cohortId, final Map<String, Object> payload) {
        final UUID postId = payload.get("post_id") instanceof UUID id ? id : postOf(payload).orElse(null);
        final Optional<PostEntity> found = postId == null ? Optional.empty() : posts.findById(postId)
                .filter(post -> cohortId.equals(post.getCohortId()));
        if (found.isEmpty()) {
            payload.putIfAbsent(LINK_FIELD, cohortLink(cohortId));
            return;
        }
        final PostEntity post = found.get();
        if (!available(post)) {
            // Its title may be why it was hidden: send neither title nor id.
            payload.remove("post_id");
            payload.remove("post_title");
            payload.put(LINK_FIELD, cohortLink(cohortId));
            return;
        }
        payload.put("post_id", post.getId());
        payload.put("post_title", post.getTitle());
        UUID destination = post.getId();
        if (DUPLICATE_ACTION.equals(payload.get("action"))) {
            final Optional<PostEntity> canonical = post.getCanonicalPostId() == null ? Optional.empty()
                    : posts.findById(post.getCanonicalPostId()).filter(candidate -> cohortId.equals(candidate.getCohortId()))
                            .filter(CommunityNotificationContext::available);
            if (canonical.isEmpty()) {
                payload.put(LINK_FIELD, cohortLink(cohortId));
                return;
            }
            destination = canonical.get().getId();
            payload.put("canonical_post_id", destination);
        }
        final String fragment = destination.equals(post.getId()) ? fragment(payload) : "";
        payload.put(LINK_FIELD, postLink(cohortId, destination) + fragment);
    }

    private static boolean available(final PostEntity post) {
        return !post.isDeleted() && !"HIDDEN".equalsIgnoreCase(post.getStatus());
    }

    private Optional<UUID> postOf(final Map<String, Object> payload) {
        if (!(payload.get("target_id") instanceof UUID id)) {
            return Optional.empty();
        }
        return switch (String.valueOf(payload.get("target_type"))) {
            case "POST" -> Optional.of(id);
            case "ANSWER" -> answers.findById(id).map(answer -> answer.getPostId());
            case "COMMENT" -> comments.findById(id).map(comment -> comment.getPostId());
            case "AGENT_NOTE" -> notes.findById(id).map(note -> note.getPostId());
            default -> Optional.empty();
        };
    }

    private static String fragment(final Map<String, Object> payload) {
        if (payload.get("comment_id") instanceof UUID commentId) {
            return "#comment-" + commentId;
        }
        final Object targetId = payload.get("target_id");
        return switch (String.valueOf(payload.get("target_type"))) {
            case "ANSWER" -> "#answer-" + targetId;
            case "COMMENT" -> "#comment-" + targetId;
            default -> "";
        };
    }

    /**
     * Returns the cohort landing page, accessible without moderation privileges.
     * @param cohortId cohort identifier
     * @return relative community URL
     */
    public static String cohortLink(final UUID cohortId) {
        return "/courses/" + cohortId + "/community";
    }

    /**
     * Returns the page of one thread inside its cohort community.
     * @param cohortId cohort identifier
     * @param postId thread identifier
     * @return relative thread URL, without any anchor
     */
    public static String postLink(final UUID cohortId, final UUID postId) {
        return cohortLink(cohortId) + "/posts/" + postId;
    }

    /**
     * Returns the moderation screen of a cohort, meant for moderators only.
     * @param cohortId cohort identifier
     * @return relative moderation URL
     */
    public static String moderationLink(final UUID cohortId) {
        return cohortLink(cohortId) + "/moderation";
    }
}
