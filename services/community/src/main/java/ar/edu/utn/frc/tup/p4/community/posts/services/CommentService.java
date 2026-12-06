package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateCommentRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostCommentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Lifecycle of the comments written on questions and answers. Writing one asks roadmap (thread
 * visibility) and tpi-course (cohort role), so those checks run here without a transaction and
 * {@link CommentWriter} stores the comment in its own, re-validating what they depend on.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CommentService {

    /** Error message when the post is missing, deleted or not visible. */
    private static final String NOT_FOUND_POST = "Publicacion no encontrada";

    /** Error message when the answer is missing or deleted. */
    private static final String NOT_FOUND_ANSWER = "Respuesta no encontrada";

    /** Error message when the comment is missing or deleted. */
    private static final String NOT_FOUND_COMMENT = "Comentario no encontrado";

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

    /** Cohort permissions service. */
    private final CohortPermissionService cohortPermissionService;

    /** Stores a new comment in its own write transaction. */
    private final CommentWriter writer;

    /** Cohort access guard enforcing {@link CohortPermission#REPLY}. */
    private final CohortAccessGuard accessGuard;

    /**
     * Constructs the service.
     *
     * @param pPostRepository post repository
     * @param pAnswerRepository answer repository
     * @param pCommentRepository comment repository
     * @param pVisibilityService post visibility service
     * @param pPermissionService cohort permissions service
     * @param pAccessGuard cohort access guard
     * @param pWriter write transaction of a new comment
     */
    public CommentService(final PostJpaRepository pPostRepository,
                          final PostAnswerJpaRepository pAnswerRepository,
                          final PostCommentJpaRepository pCommentRepository,
                          final PostVisibilityService pVisibilityService,
                          final CohortPermissionService pPermissionService,
                          final CohortAccessGuard pAccessGuard,
                          final CommentWriter pWriter) {
        this.postRepository = pPostRepository;
        this.answerRepository = pAnswerRepository;
        this.commentRepository = pCommentRepository;
        this.postVisibilityService = pVisibilityService;
        this.cohortPermissionService = pPermissionService;
        this.accessGuard = pAccessGuard;
        this.writer = pWriter;
    }

    /**
     * Comments a question.
     *
     * @param postId commented post
     * @param request comment payload
     * @param principal authenticated caller
     * @return the created comment
     */
    public PostCommentResponse commentPost(final UUID postId, final CreateCommentRequest request,
                                           final GatewayPrincipal principal) {
        final PostEntity post = postRepository.findById(postId)
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_POST));
        final UserIdentity caller = UserIdentity.from(principal);
        final CommunityRole role = cohortPermissionService.resolveRole(post.getCohortId(), caller);
        final UserIdentity user = effectiveUser(caller, role);
        requireMayComment(post, user, role, principal);
        return writer.commentPost(postId, post.getCohortId(), user, role, request.contentText(),
                request.contentFormat());
    }

    /**
     * Comments an answer.
     *
     * @param answerId commented answer
     * @param request comment payload
     * @param principal authenticated caller
     * @return the created comment
     */
    public PostCommentResponse commentAnswer(final UUID answerId, final CreateCommentRequest request,
                                             final GatewayPrincipal principal) {
        final PostAnswerEntity answer = answerRepository.findById(answerId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_ANSWER));
        final PostEntity post = postRepository.findById(answer.getPostId())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_POST));
        final UserIdentity caller = UserIdentity.from(principal);
        final CommunityRole role = cohortPermissionService.resolveRole(post.getCohortId(), caller);
        final UserIdentity user = effectiveUser(caller, role);
        if (answer.isHidden() && !postVisibilityService.canViewHiddenContent(user, answer.getAuthorUserId())) {
            throw CommunityException.notFound(NOT_FOUND_ANSWER);
        }
        requireMayComment(post, user, role, principal);
        return writer.commentAnswer(answerId, post.getCohortId(), user, role, request.contentText(),
                request.contentFormat());
    }

    private static UserIdentity effectiveUser(final UserIdentity user, final CommunityRole role) {
        return user.bypassesCohortMembership() ? user : user.withRole(role.name());
    }

    // The same checks, in the same order, that the writer repeats once it holds the transaction.
    private void requireMayComment(final PostEntity post, final UserIdentity user, final CommunityRole role,
                                   final GatewayPrincipal principal) {
        if (post.isDeleted() || !postVisibilityService.canViewPostThread(post, user)) {
            throw CommunityException.notFound(NOT_FOUND_POST);
        }
        cohortPermissionService.checkCommunityNotReadOnly(post.getCohortId());
        accessGuard.requireResolved(principal, role, CohortPermission.REPLY);
        if (STATUS_LOCKED.equalsIgnoreCase(post.getStatus())) {
            throw CommunityException.conflict("La publicacion esta bloqueada y no admite comentarios");
        }
    }
}
