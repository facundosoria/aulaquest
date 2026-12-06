package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventTarget;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventTargetType;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostCommentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Write transaction of a new comment. {@link CommentService} resolves the visibility of the thread and
 * the role of the author (calls to roadmap and tpi-course) before it calls this bean, so none of them
 * runs while the transaction holds a connection. The state those checks depend on can change while
 * they run, so each method reads the rows again and re-validates it before it writes.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CommentWriter {

    /** Error message when the post is missing, deleted or not visible. */
    private static final String NOT_FOUND_POST = "Publicacion no encontrada";

    /** Error message when the answer is missing, deleted or hidden from the author. */
    private static final String NOT_FOUND_ANSWER = "Respuesta no encontrada";

    /** Post status of a locked thread. */
    private static final String STATUS_LOCKED = "LOCKED";

    /** Post JPA repository. */
    private final PostJpaRepository postRepository;

    /** Answer JPA repository. */
    private final PostAnswerJpaRepository answerRepository;

    /** Comment JPA repository. */
    private final PostCommentJpaRepository commentRepository;

    /** Post visibility evaluation service. */
    private final PostVisibilityService postVisibilityService;

    /** Cohort permissions service, owner of the read-only check. */
    private final CohortPermissionService cohortPermissionService;

    /** Notification events and agent notes that follow storing a comment. */
    private final ForumMessageEvents messageEvents;

    /** Time an author has to edit their own comment. */
    private final EditWindow editWindow;

    /**
     * Constructs the writer.
     *
     * @param pPostRepository post repository
     * @param pAnswerRepository answer repository
     * @param pCommentRepository comment repository
     * @param pVisibilityService post visibility service
     * @param pPermissionService cohort permissions service
     * @param pMessageEvents notification events and agent notes of stored comments
     * @param pEditWindow time an author has to edit their own comment
     */
    public CommentWriter(final PostJpaRepository pPostRepository,
                         final PostAnswerJpaRepository pAnswerRepository,
                         final PostCommentJpaRepository pCommentRepository,
                         final PostVisibilityService pVisibilityService,
                         final CohortPermissionService pPermissionService,
                         final ForumMessageEvents pMessageEvents,
                         final EditWindow pEditWindow) {
        this.postRepository = pPostRepository;
        this.answerRepository = pAnswerRepository;
        this.commentRepository = pCommentRepository;
        this.postVisibilityService = pVisibilityService;
        this.cohortPermissionService = pPermissionService;
        this.messageEvents = pMessageEvents;
        this.editWindow = pEditWindow;
    }

    /**
     * Stores a comment on a question.
     *
     * @param postId commented post
     * @param cohortId cohort the author was authorized against
     * @param author author of the comment, with the effective cohort role
     * @param role cohort role the author holds
     * @param contentText text of the comment
     * @param contentFormat format of the text: MARKDOWN
     * @return the stored comment
     */
    @Transactional
    public PostCommentResponse commentPost(final UUID postId, final UUID cohortId, final UserIdentity author,
                                           final CommunityRole role, final String contentText,
                                           final String contentFormat) {
        final PostEntity post = postRepository.findById(postId)
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_POST));
        return store(post, cohortId, null, author, role, contentText, contentFormat);
    }

    /**
     * Stores a comment on an answer.
     *
     * @param answerId commented answer
     * @param cohortId cohort the author was authorized against
     * @param author author of the comment, with the effective cohort role
     * @param role cohort role the author holds
     * @param contentText text of the comment
     * @param contentFormat format of the text: MARKDOWN
     * @return the stored comment
     */
    @Transactional
    public PostCommentResponse commentAnswer(final UUID answerId, final UUID cohortId, final UserIdentity author,
                                             final CommunityRole role, final String contentText,
                                             final String contentFormat) {
        final PostAnswerEntity answer = answerRepository.findById(answerId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_ANSWER));
        final PostEntity post = postRepository.findById(answer.getPostId())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_POST));
        if (answer.isHidden() && !postVisibilityService.canViewHiddenContent(author, answer.getAuthorUserId())) {
            throw CommunityException.notFound(NOT_FOUND_ANSWER);
        }
        return store(post, cohortId, answer, author, role, contentText, contentFormat);
    }

    private PostCommentResponse store(final PostEntity post, final UUID cohortId, final PostAnswerEntity answer,
                                      final UserIdentity author, final CommunityRole role,
                                      final String contentText, final String contentFormat) {
        if (post.isDeleted() || postVisibilityService.hidesFrom(post, author)) {
            throw CommunityException.notFound(NOT_FOUND_POST);
        }
        CohortPermissionService.requireSameCohort(cohortId, post.getCohortId());
        cohortPermissionService.checkCommunityNotReadOnly(cohortId);
        requireForumNotArchived(post.getId());
        if (STATUS_LOCKED.equalsIgnoreCase(post.getStatus())) {
            throw CommunityException.conflict("La publicacion esta bloqueada y no admite comentarios");
        }

        final PostCommentEntity comment = new PostCommentEntity();
        comment.setId(UUID.randomUUID());
        comment.setCohortId(post.getCohortId());
        comment.setPostId(post.getId());
        comment.setAnswerId(answer == null ? null : answer.getId());
        comment.setAuthorUserId(author.userId());
        comment.setContentText(contentText);
        comment.setContentFormat(contentFormat);
        comment.setCreatedAt(Instant.now());
        commentRepository.save(comment);
        messageEvents.commentCreated(post, comment, targetOf(post, answer), parentTextOf(post, answer), author, role);
        return PostCommentResponse.from(comment).withEditableUntil(editWindow.editableUntil(comment.getCreatedAt()));
    }

    private static CommunityEventTarget targetOf(final PostEntity post, final PostAnswerEntity answer) {
        return answer == null
                ? new CommunityEventTarget(post.getCohortId(), CommunityEventTargetType.POST, post.getId(),
                        post.getAuthorUserId(), post.getTitle())
                : new CommunityEventTarget(post.getCohortId(), CommunityEventTargetType.ANSWER, answer.getId(),
                        answer.getAuthorUserId(), post.getTitle());
    }

    private static String parentTextOf(final PostEntity post, final PostAnswerEntity answer) {
        return answer == null ? post.getContentMarkdown() : answer.getContentMarkdown();
    }

    private void requireForumNotArchived(final UUID postId) {
        if (postRepository.lockForumArchived(postId).orElse(false)) {
            throw CommunityException.forumArchived();
        }
    }
}
