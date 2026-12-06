package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentMention;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteTrigger;
import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteRequestService;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentVersion;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ContentRevisionService;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostCommentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateCommentRequest;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Edits the text of a comment. Only its author may do it, and only while the
 * comment has not been moderated and the thread is not locked, as the spec
 * asks for the content of every role.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CommentEditService {

    /** Post status of a locked thread. */
    private static final String STATUS_LOCKED = "LOCKED";

    /** Comment JPA repository. */
    private final PostCommentJpaRepository commentRepository;

    /** Post JPA repository, to check the thread the comment belongs to. */
    private final PostJpaRepository postRepository;

    /** Cohort permission service, owner of the read-only check. */
    private final CohortPermissionService permissionService;

    /** Cohort access guard enforcing {@link CohortPermission#REPLY}. */
    private final CohortAccessGuard accessGuard;

    /** Revision history, keeps the text a comment had before the edit. */
    private final ContentRevisionService revisionService;

    /** Time an author has to edit their own comment. */
    private final EditWindow editWindow;

    /** Answer JPA repository, to send the answer a comment replies to. */
    private final PostAnswerJpaRepository answerRepository;

    /** Answer for a comment that is missing or that the caller cannot reach. */
    private static final String COMMENT_NOT_FOUND = "Comentario no encontrado";

    /** Rule for editing moderated content. */
    private final PostVisibilityService postVisibilityService;

    /** Requests an agent note when an edit adds {@code @agente} (D19). */
    private final AgentNoteRequestService agentNoteRequestService;

    /** Starts the write transaction once the cohort role has been resolved. */
    private final TransactionTemplate transaction;

    /**
     * Constructs the service with its collaborators.
     * @param pCommentRepository comment repository
     * @param pPostRepository post repository
     * @param pPermissionService cohort permission service
     * @param pAccessGuard cohort access guard
     * @param pRevisionService revision history of edited content
     * @param pAnswerRepository answer repository
     * @param pVisibilityService rule for editing moderated content
     * @param pAgentNoteRequestService agent note requests on mentions
     * @param pEditWindow time an author has to edit their own comment
     * @param pTransactionManager shared database transaction manager
     */
    public CommentEditService(final PostCommentJpaRepository pCommentRepository,
                              final PostJpaRepository pPostRepository,
                              final CohortPermissionService pPermissionService,
                              final CohortAccessGuard pAccessGuard,
                              final ContentRevisionService pRevisionService,
                              final PostAnswerJpaRepository pAnswerRepository,
                              final PostVisibilityService pVisibilityService,
                              final AgentNoteRequestService pAgentNoteRequestService,
                              final EditWindow pEditWindow,
                              final PlatformTransactionManager pTransactionManager) {
        this.commentRepository = pCommentRepository;
        this.postRepository = pPostRepository;
        this.permissionService = pPermissionService;
        this.accessGuard = pAccessGuard;
        this.revisionService = pRevisionService;
        this.editWindow = pEditWindow;
        this.answerRepository = pAnswerRepository;
        this.postVisibilityService = pVisibilityService;
        this.agentNoteRequestService = pAgentNoteRequestService;
        this.transaction = new TransactionTemplate(pTransactionManager);
    }

    /**
     * Replaces the text of the caller's own comment; sending the same text
     * changes nothing. The cohort role is a call to tpi-course, so it is resolved before the
     * write transaction opens; the state it depends on is checked again inside it.
     * @param commentId comment to edit
     * @param request new text
     * @param principal authenticated caller
     * @return the edited comment
     */
    public PostCommentResponse edit(final UUID commentId, final UpdateCommentRequest request,
                                    final GatewayPrincipal principal) {
        final PostCommentEntity snapshot = findComment(commentId);
        final PostEntity post = findPost(snapshot.getPostId());
        final UserIdentity user = UserIdentity.from(principal);
        permissionService.requireOwnOrganization(snapshot.getCohortId(), user);
        final CommunityRole role = permissionService.resolveRole(snapshot.getCohortId(), user);
        requireVisibleComment(snapshot, user.bypassesCohortMembership() ? user : user.withRole(role.name()));
        requireAuthor(user, snapshot);
        permissionService.checkCommunityNotReadOnly(snapshot.getCohortId());
        accessGuard.requireResolved(principal, role, CohortPermission.REPLY);
        requireEditable(snapshot, post, user, role);
        editWindow.requireOpen(snapshot.getCreatedAt());

        return transaction.execute(ignored -> store(commentId, snapshot.getCohortId(), request, user, role));
    }

    /**
     * Soft deletes the caller's own comment with the edit rule: 404 when the thread is closed to the caller or
     * the comment hangs from a deleted answer, 409 when moderation hid it, 403 for anyone but its author.
     * @param commentId comment to delete
     * @param principal authenticated caller
     */
    public void delete(final UUID commentId, final GatewayPrincipal principal) {
        final PostCommentEntity snapshot = findComment(commentId);
        final PostEntity post = findPost(snapshot.getPostId());
        final UserIdentity user = UserIdentity.from(principal);
        permissionService.requireOwnOrganization(snapshot.getCohortId(), user);
        final CommunityRole role = permissionService.resolveRole(snapshot.getCohortId(), user);
        final UserIdentity effectiveUser = user.bypassesCohortMembership() ? user : user.withRole(role.name());
        if (!postVisibilityService.canViewPostThread(post, effectiveUser)) {
            throw CommunityException.notFound(COMMENT_NOT_FOUND);
        }
        requireNotUnderDeletedAnswer(snapshot);
        requireVisibleComment(snapshot, effectiveUser);
        requireDeletingAuthor(user, snapshot);
        requireUnmoderated(snapshot, post, effectiveUser);
        permissionService.checkCommunityNotReadOnly(snapshot.getCohortId());

        transaction.executeWithoutResult(ignored -> storeDeletion(commentId, snapshot.getCohortId(), user,
                effectiveUser));
    }

    private void storeDeletion(final UUID commentId, final UUID cohortId, final UserIdentity user,
                               final UserIdentity effectiveUser) {
        final PostCommentEntity comment = findComment(commentId);
        final PostEntity post = findPost(comment.getPostId());
        CohortPermissionService.requireSameCohort(cohortId, comment.getCohortId());
        requireDeletingAuthor(user, comment);
        requireUnmoderated(comment, post, effectiveUser);
        permissionService.checkCommunityNotReadOnly(cohortId);
        requireForumNotArchived(post.getId());
        comment.setDeleted(true);
        commentRepository.save(comment);
    }

    private static void requireDeletingAuthor(final UserIdentity user, final PostCommentEntity comment) {
        if (user.userId() == null || !user.userId().equals(comment.getAuthorUserId())) {
            throw CommunityException.accessDenied("Solo el autor puede eliminar su comentario");
        }
    }

    private PostCommentResponse store(final UUID commentId, final UUID cohortId, final UpdateCommentRequest request,
                                      final UserIdentity user, final CommunityRole role) {
        final PostCommentEntity comment = findComment(commentId);
        final PostEntity post = findPost(comment.getPostId());
        requireAuthor(user, comment);
        CohortPermissionService.requireSameCohort(cohortId, comment.getCohortId());
        permissionService.checkCommunityNotReadOnly(cohortId);
        requireForumNotArchived(post.getId());
        requireEditable(comment, post, user, role);
        editWindow.requireOpen(comment.getCreatedAt());

        if (!request.contentText().equals(comment.getContentText())) {
            final String previousText = comment.getContentText();
            final String previousFormat = comment.getContentFormat();
            revisionService.record(comment.getCohortId(), ReportTargetType.COMMENT, commentId, user.userId(),
                    new ContentVersion(null, previousText, previousFormat));
            comment.setContentText(request.contentText());
            comment.setContentFormat(request.contentFormat());
            commentRepository.save(comment);
            agentNoteRequestService.onEditedMessage(new AgentMention(post.getCohortId(), post.getId(),
                    post.getPostType(), post.getStatus(), post.getTitle(), AgentNoteTrigger.COMMENT, comment.getId(),
                    comment.getAnswerId(), comment.getId(), comment.getContentText(), parentText(post, comment),
                    comment.getContentFormat()), previousText, previousFormat, user, role);
        }
        return PostCommentResponse.from(comment).withEditableUntil(editWindow.editableUntil(comment.getCreatedAt()));
    }

    private PostCommentEntity findComment(final UUID commentId) {
        return commentRepository.findById(commentId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(COMMENT_NOT_FOUND));
    }

    private PostEntity findPost(final UUID postId) {
        return postRepository.findById(postId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound("Publicacion no encontrada"));
    }

    private static void requireAuthor(final UserIdentity user, final PostCommentEntity comment) {
        if (user.userId() == null || !user.userId().equals(comment.getAuthorUserId())) {
            throw CommunityException.accessDenied("Solo el autor puede editar su comentario");
        }
    }

    private void requireEditable(final PostCommentEntity comment, final PostEntity post, final UserIdentity user,
                                 final CommunityRole role) {
        final UserIdentity effectiveUser = user.bypassesCohortMembership() ? user : user.withRole(role.name());
        requireUnmoderated(comment, post, effectiveUser);
        if (STATUS_LOCKED.equalsIgnoreCase(post.getStatus())) {
            throw CommunityException.conflict("La publicacion esta bloqueada y no admite modificaciones");
        }
    }

    private void requireUnmoderated(final PostCommentEntity comment, final PostEntity post,
                                    final UserIdentity effectiveUser) {
        requireNotUnderDeletedAnswer(comment);
        postVisibilityService.requireEditable(post,
                comment.isHidden() || isUnderAnswerHiddenFrom(comment, effectiveUser), effectiveUser);
    }

    // A hidden comment, or one under an answer hidden from the caller, looks missing (404) to anyone but its
    // author and who sees hidden content, before any 403 confirms it exists.
    private void requireVisibleComment(final PostCommentEntity comment, final UserIdentity effectiveUser) {
        final boolean ownOrModerator =
                postVisibilityService.canViewHiddenContent(effectiveUser, comment.getAuthorUserId());
        if (!ownOrModerator && (comment.isHidden() || isUnderAnswerHiddenFrom(comment, effectiveUser))) {
            throw CommunityException.notFound(COMMENT_NOT_FOUND);
        }
    }

    // A deleted answer masks its comments for everyone (404).
    private void requireNotUnderDeletedAnswer(final PostCommentEntity comment) {
        if (comment.getAnswerId() != null && answerRepository.findById(comment.getAnswerId())
                .filter(PostAnswerEntity::isDeleted).isPresent()) {
            throw CommunityException.notFound(COMMENT_NOT_FOUND);
        }
    }

    private boolean isUnderAnswerHiddenFrom(final PostCommentEntity comment, final UserIdentity user) {
        return comment.getAnswerId() != null && answerRepository.findById(comment.getAnswerId())
                .filter(PostAnswerEntity::isHidden)
                .filter(answer -> !postVisibilityService.canViewHiddenContent(user, answer.getAuthorUserId()))
                .isPresent();
    }

    private String parentText(final PostEntity post, final PostCommentEntity comment) {
        if (comment.getAnswerId() == null) {
            return post.getContentMarkdown();
        }
        return answerRepository.findById(comment.getAnswerId())
                .map(PostAnswerEntity::getContentMarkdown)
                .orElse(null);
    }

    private void requireForumNotArchived(final UUID postId) {
        if (postRepository.lockForumArchived(postId).orElse(false)) {
            throw CommunityException.forumArchived();
        }
    }
}
