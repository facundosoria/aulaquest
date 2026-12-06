package ar.edu.utn.frc.tup.p4.community.moderation.services;

import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentStateChange;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAction;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuthorization;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns the hidden state of moderated content: loads a post, answer or comment
 * with a pessimistic write lock (so concurrent HIDEs on the same target
 * serialize and the second one gets a 409), authorizes the moderator against
 * the D8 matrix ({@code HIDE_CONTENT}) and flips the hidden flag, returning
 * what changed so the caller can audit it and notify the author. A question
 * hides through its status column, answers and comments through their own
 * {@code is_hidden} flag; restoring a question goes back to the status
 * captured by the last hide audit entry. WARNING for HU-C6.3/C6.5: the
 * {@code status} column is shared with the future CLOSE/LOCK actions, which
 * must check for {@code HIDDEN} before overwriting it or they would make
 * hidden questions visible again.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ContentHiddenStateService {

    /** Error message when the moderated content's thread is missing or deleted. */
    private static final String NOT_FOUND_POST = "Publicacion no encontrada";

    /** Error message when the moderated answer is missing or deleted. */
    private static final String NOT_FOUND_ANSWER = "Respuesta no encontrada";

    /** Error message when the moderated comment is missing or deleted. */
    private static final String NOT_FOUND_COMMENT = "Comentario no encontrado";

    /** Error message when the moderated agent note is missing or deleted. */
    private static final String NOT_FOUND_NOTE = "Nota del agente no encontrada";

    /** Status a hidden question falls back to when nothing was audited. */
    private static final String DEFAULT_POST_STATUS = "OPEN";

    /** Post status meaning the content was hidden by moderation. */
    private static final String STATUS_HIDDEN = "HIDDEN";

    /** Audit details field carrying the post status. */
    private static final String STATUS_FIELD = "status";

    /** Audit details field carrying the hidden flag of answers and comments. */
    private static final String IS_HIDDEN_FIELD = "is_hidden";

    /** Post JPA repository. */
    private final PostJpaRepository posts;

    /** Post answer JPA repository. */
    private final PostAnswerJpaRepository answers;

    /** Post comment JPA repository. */
    private final PostCommentJpaRepository comments;

    /** Cohort access guard checking membership and permissions. */
    private final CohortAccessGuard accessGuard;

    /** Cohort permission service with the D8 matrix and read-only checks. */
    private final CohortPermissionService permissionService;

    /** Audit service reading the state captured before the last hide. */
    private final ModerationAuditService moderationAuditService;

    /** Agent note JPA repository (D19). */
    private final PostAgentNoteJpaRepository agentNotes;

    /**
     * Creates the service on top of the content repositories and the cohort
     * security collaborators.
     *
     * @param pPosts post JPA repository
     * @param pAnswers post answer JPA repository
     * @param pComments post comment JPA repository
     * @param pAccessGuard cohort access guard
     * @param pPermissionService cohort permission service
     * @param pModerationAuditService moderation audit service
     * @param pAgentNotes agent note JPA repository
     */
    public ContentHiddenStateService(final PostJpaRepository pPosts,
                                     final PostAnswerJpaRepository pAnswers,
                                     final PostCommentJpaRepository pComments,
                                     final CohortAccessGuard pAccessGuard,
                                     final CohortPermissionService pPermissionService,
                                     final ModerationAuditService pModerationAuditService,
                                     final PostAgentNoteJpaRepository pAgentNotes) {
        this.posts = pPosts;
        this.answers = pAnswers;
        this.comments = pComments;
        this.accessGuard = pAccessGuard;
        this.permissionService = pPermissionService;
        this.moderationAuditService = pModerationAuditService;
        this.agentNotes = pAgentNotes;
    }

    /**
     * Authorizes the moderator to hide or restore a piece of content of the given kind. It reads the
     * content without locking it and runs with no transaction open, because resolving the cohort role
     * may call tpi-course. The moderator needs {@code HIDE_CONTENT} on the cohort and the cohort must
     * not be read only.
     *
     * @param targetType kind of content being moderated
     * @param targetId identifier of the content being moderated
     * @param caller gateway identity
     * @return the cohort the moderator was authorized against and the role held in it
     */
    public ModerationAuthorization authorize(final ReportTargetType targetType, final UUID targetId,
                                             final GatewayPrincipal caller) {
        if (targetType == null) {
            throw CommunityException.validationFailed("target_type must not be null");
        }
        final UUID cohortId = switch (targetType) {
            case POST -> activePost(targetId).getCohortId();
            case ANSWER -> postOfAnswer(answers.findById(targetId)).getCohortId();
            case COMMENT -> {
                final PostCommentEntity comment = comments.findById(targetId)
                        .filter(existing -> !existing.isDeleted())
                        .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_COMMENT));
                activePost(comment.getPostId());
                requireLiveAnswer(comment.getAnswerId(), NOT_FOUND_COMMENT);
                yield comment.getCohortId();
            }
            case AGENT_NOTE -> {
                final PostAgentNoteEntity note = agentNotes.findById(targetId)
                        .filter(existing -> !existing.isDeleted())
                        .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_NOTE));
                activePost(note.getPostId());
                requireLiveAnswer(note.getAnswerId(), NOT_FOUND_NOTE);
                yield note.getCohortId();
            }
        };
        accessGuard.require(cohortId, caller, CohortPermission.HIDE_CONTENT);
        permissionService.checkCommunityNotReadOnly(cohortId);
        return new ModerationAuthorization(cohortId,
                permissionService.resolveRole(cohortId, UserIdentity.from(caller)));
    }

    /**
     * Hides or restores a piece of content of the given kind, locking it first and checking again
     * that it still belongs to the authorized cohort and that the cohort is not read only. Hiding
     * already hidden content (or restoring visible content) is a conflict, never a silent no-op.
     *
     * @param targetType kind of content being moderated
     * @param targetId identifier of the content being moderated
     * @param action action to apply, HIDE or RESTORE
     * @param authorization cohort and role resolved by {@link #authorize}
     * @return what the action changed on the content
     */
    @Transactional
    public ContentStateChange apply(final ReportTargetType targetType, final UUID targetId,
                                    final ModerationAction action, final ModerationAuthorization authorization) {
        if (targetType == null) {
            throw CommunityException.validationFailed("target_type must not be null");
        }
        return switch (targetType) {
            case POST -> applyPost(targetId, action, authorization);
            case ANSWER -> applyAnswer(targetId, action, authorization);
            case COMMENT -> applyComment(targetId, action, authorization);
            case AGENT_NOTE -> applyAgentNote(targetId, action, authorization);
        };
    }

    private ContentStateChange applyAgentNote(final UUID noteId, final ModerationAction action,
                                              final ModerationAuthorization authorization) {
        final PostAgentNoteEntity note = agentNotes.findByIdForUpdate(noteId)
                .filter(existing -> !existing.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_NOTE));
        activePost(note.getPostId());
        requireLiveAnswer(note.getAnswerId(), NOT_FOUND_NOTE);
        revalidate(authorization, note.getCohortId());

        final boolean hiding = action == ModerationAction.HIDE;
        if (hiding == note.isHidden()) {
            throw CommunityException.conflict(hiding
                    ? "La nota del agente ya esta oculta" : "La nota del agente no esta oculta");
        }
        note.setHidden(hiding);
        note.setUpdatedAt(Instant.now());
        agentNotes.save(note);
        return new ContentStateChange(ReportTargetType.AGENT_NOTE, noteId, note.getCohortId(),
                null, authorization.role(), hiding,
                Map.of(IS_HIDDEN_FIELD, !hiding), Map.of(IS_HIDDEN_FIELD, hiding), null);
    }

    private ContentStateChange applyPost(final UUID postId, final ModerationAction action,
                                         final ModerationAuthorization authorization) {
        final PostEntity post = posts.findByIdForUpdate(postId)
                .filter(existing -> !existing.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_POST));
        revalidate(authorization, post.getCohortId());

        final boolean hiding = action == ModerationAction.HIDE;
        if (hiding == STATUS_HIDDEN.equals(post.getStatus())) {
            throw CommunityException.conflict(hiding
                    ? "La publicacion ya esta oculta" : "La publicacion no esta oculta");
        }
        final Map<String, Object> before = Map.of(STATUS_FIELD, post.getStatus());
        // A hidden post leaves the trending tags until it is restored (HU-C6.2-T15).
        if (hiding) {
            post.setStatus(STATUS_HIDDEN);
            posts.adjustTagUsage(postId, -1);
        } else {
            post.setStatus(restoredPostStatus(postId));
            posts.adjustTagUsage(postId, 1);
        }
        post.setUpdatedAt(Instant.now());
        posts.save(post);
        return new ContentStateChange(ReportTargetType.POST, postId, post.getCohortId(),
                post.getAuthorUserId(), authorization.role(), hiding, before,
                Map.of(STATUS_FIELD, post.getStatus()), post.getTitle());
    }

    private ContentStateChange applyAnswer(final UUID answerId, final ModerationAction action,
                                           final ModerationAuthorization authorization) {
        final PostAnswerEntity answer = answers.findByIdForUpdate(answerId)
                .filter(existing -> !existing.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_ANSWER));
        final PostEntity post = activePost(answer.getPostId());
        revalidate(authorization, post.getCohortId());

        final boolean hiding = action == ModerationAction.HIDE;
        if (hiding == answer.isHidden()) {
            throw CommunityException.conflict(hiding
                    ? "La respuesta ya esta oculta" : "La respuesta no esta oculta");
        }
        answer.setHidden(hiding);
        answer.setUpdatedAt(Instant.now());
        answers.save(answer);
        return new ContentStateChange(ReportTargetType.ANSWER, answerId, post.getCohortId(),
                answer.getAuthorUserId(), authorization.role(), hiding,
                Map.of(IS_HIDDEN_FIELD, !hiding), Map.of(IS_HIDDEN_FIELD, hiding), post.getTitle());
    }

    // A deleted answer masks its comments and notes for everyone, so they cannot be moderated either (404).
    private void requireLiveAnswer(final UUID answerId, final String notFound) {
        if (answerId != null && answers.findById(answerId).filter(PostAnswerEntity::isDeleted).isPresent()) {
            throw CommunityException.notFound(notFound);
        }
    }

    private ContentStateChange applyComment(final UUID commentId, final ModerationAction action,
                                            final ModerationAuthorization authorization) {
        final PostCommentEntity comment = comments.findByIdForUpdate(commentId)
                .filter(existing -> !existing.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_COMMENT));
        final PostEntity post = activePost(comment.getPostId());
        requireLiveAnswer(comment.getAnswerId(), NOT_FOUND_COMMENT);
        revalidate(authorization, comment.getCohortId());

        final boolean hiding = action == ModerationAction.HIDE;
        if (hiding == comment.isHidden()) {
            throw CommunityException.conflict(hiding
                    ? "El comentario ya esta oculto" : "El comentario no esta oculto");
        }
        comment.setHidden(hiding);
        comments.save(comment);
        return new ContentStateChange(ReportTargetType.COMMENT, commentId, comment.getCohortId(),
                comment.getAuthorUserId(), authorization.role(), hiding,
                Map.of(IS_HIDDEN_FIELD, !hiding), Map.of(IS_HIDDEN_FIELD, hiding), post.getTitle());
    }

    private PostEntity activePost(final UUID postId) {
        return posts.findById(postId)
                .filter(existing -> !existing.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_POST));
    }

    private PostEntity postOfAnswer(final Optional<PostAnswerEntity> found) {
        return activePost(found
                .filter(existing -> !existing.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_ANSWER))
                .getPostId());
    }

    // The content may have changed while the role was being resolved without a lock.
    private void revalidate(final ModerationAuthorization authorization, final UUID lockedCohortId) {
        CohortPermissionService.requireSameCohort(authorization.cohortId(), lockedCohortId);
        permissionService.checkCommunityNotReadOnly(authorization.cohortId());
    }

    private String restoredPostStatus(final UUID postId) {
        final String previous = moderationAuditService.previousStatusBeforeHide(
                ReportTargetType.POST.name(), postId, DEFAULT_POST_STATUS);
        if (previous == null || previous.isBlank() || STATUS_HIDDEN.equals(previous)) {
            return DEFAULT_POST_STATUS;
        }
        return previous;
    }
}
