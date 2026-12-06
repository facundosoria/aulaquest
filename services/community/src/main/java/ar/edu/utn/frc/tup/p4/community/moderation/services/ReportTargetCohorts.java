package ar.edu.utn.frc.tup.p4.community.moderation.services;

import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostVisibilityService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Finds the cohort a reported piece of content belongs to, so that a report can only point at
 * content of the cohort it is filed in, and applies the read rules of the thread to reports, so
 * that filing a report or reading the tray never reveals content its user cannot open.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ReportTargetCohorts {

    /** Same answer for content that is missing, deleted, elsewhere or unreadable. */
    private static final String NOT_FOUND = "Contenido no encontrado en la cohorte";

    /** Post JPA repository, used to resolve POST targets. */
    private final PostJpaRepository postJpaRepository;

    /** Post answers JPA repository, used to resolve ANSWER targets. */
    private final PostAnswerJpaRepository postAnswerJpaRepository;

    /** Post comments JPA repository, used to resolve COMMENT targets. */
    private final PostCommentJpaRepository postCommentJpaRepository;

    /** Agent notes JPA repository, used to resolve AGENT_NOTE targets (D19). */
    private final PostAgentNoteJpaRepository agentNoteJpaRepository;

    /** Read rules of the thread. */
    private final PostVisibilityService visibility;

    /**
     * Constructs the lookup with the repositories of every reportable content.
     *
     * @param pPostRepo post repository
     * @param pAnswerRepo post answer repository
     * @param pCommentRepo post comment repository
     * @param pAgentNoteRepo agent note repository
     * @param pVisibility read rules of the thread
     */
    public ReportTargetCohorts(final PostJpaRepository pPostRepo,
                               final PostAnswerJpaRepository pAnswerRepo,
                               final PostCommentJpaRepository pCommentRepo,
                               final PostAgentNoteJpaRepository pAgentNoteRepo,
                               final PostVisibilityService pVisibility) {
        this.postJpaRepository = pPostRepo;
        this.postAnswerJpaRepository = pAnswerRepo;
        this.postCommentJpaRepository = pCommentRepo;
        this.agentNoteJpaRepository = pAgentNoteRepo;
        this.visibility = pVisibility;
    }

    /**
     * Verifies that the reported target exists, is not soft-deleted and belongs to the given
     * cohort, returning a 404 problem otherwise. Targets are resolved through their owning post
     * because answers and comments may belong to a different cohort than the one in the path;
     * an answer is not reportable when either the answer itself or its owning post was
     * soft-deleted, since content in that state is neither visible nor interactable.
     *
     * @param cohortId cohort the reported target must belong to
     * @param targetType kind of reported content
     * @param targetId identifier of the reported content
     */
    public void requireInCohort(final UUID cohortId, final ReportTargetType targetType, final UUID targetId) {
        final UUID targetCohortId = switch (targetType) {
            case POST -> postJpaRepository.findById(targetId)
                    .filter(post -> !post.isDeleted())
                    .map(PostEntity::getCohortId)
                    .orElse(null);
            case ANSWER -> postAnswerJpaRepository.findById(targetId)
                    .filter(answer -> !answer.isDeleted())
                    .map(PostAnswerEntity::getPostId)
                    .flatMap(postJpaRepository::findById)
                    .filter(post -> !post.isDeleted())
                    .map(PostEntity::getCohortId)
                    .orElse(null);
            case COMMENT -> postCommentJpaRepository.findById(targetId)
                    .filter(comment -> !comment.isDeleted() && isLivePost(comment.getPostId()))
                    .map(PostCommentEntity::getCohortId)
                    .orElse(null);
            case AGENT_NOTE -> agentNoteJpaRepository.findById(targetId)
                    .filter(note -> !note.isDeleted() && isLivePost(note.getPostId()))
                    .map(PostAgentNoteEntity::getCohortId)
                    .orElse(null);
            default -> null;
        };
        if (targetCohortId == null || !targetCohortId.equals(cohortId)) {
            throw CommunityException.notFound(NOT_FOUND);
        }
    }

    /**
     * Answers 404 when the reporter cannot read the target, as the thread would. The release of a
     * resolution is a remote call, so this runs before the write transaction opens. A target that is
     * missing or deleted passes: {@link #requireInCohort} answers for it with the same 404.
     *
     * @param targetType kind of reported content
     * @param targetId identifier of the reported content
     * @param viewer reporter, enriched with the effective cohort role
     */
    public void requireReadable(final ReportTargetType targetType, final UUID targetId, final UserIdentity viewer) {
        final boolean readable = switch (targetType) {
            case POST -> postJpaRepository.findById(targetId).filter(post -> !post.isDeleted())
                    .map(post -> visibility.canViewPostThread(post, viewer)).orElse(true);
            case ANSWER -> postAnswerJpaRepository.findById(targetId).filter(answer -> !answer.isDeleted())
                    .map(answer -> canRead(answer, viewer)).orElse(true);
            case COMMENT -> postCommentJpaRepository.findById(targetId).filter(comment -> !comment.isDeleted())
                    .map(comment -> canRead(comment, viewer)).orElse(true);
            case AGENT_NOTE -> agentNoteJpaRepository.findById(targetId).filter(note -> !note.isDeleted())
                    .map(note -> canRead(note, viewer)).orElse(true);
            default -> true;
        };
        if (!readable) {
            throw CommunityException.notFound(NOT_FOUND);
        }
    }

    /**
     * Answers 404 when the moderator cannot open the post that owns the content: moderating takes
     * reading it, and a challenge resolution stays closed to students until its release (D18). Missing
     * content passes, so the moderation flow answers for it. The release is a remote call, so this runs
     * before the write transaction opens.
     *
     * @param targetType kind of moderated content
     * @param targetId identifier of the moderated content
     * @param moderator moderator, enriched with the effective cohort role
     */
    public void requireOpenTo(final ReportTargetType targetType, final UUID targetId, final UserIdentity moderator) {
        if (postOf(targetType, targetId).filter(post -> !visibility.canViewPostThread(post, moderator)).isPresent()) {
            throw CommunityException.notFound(NOT_FOUND);
        }
    }

    /**
     * Finds the post that owns a piece of content.
     *
     * @param targetType kind of content
     * @param targetId identifier of the content
     * @return the owning post, empty when the content or its post is missing
     */
    public Optional<PostEntity> postOf(final ReportTargetType targetType, final UUID targetId) {
        final UUID postId = switch (targetType) {
            case POST -> targetId;
            case ANSWER -> postAnswerJpaRepository.findById(targetId).map(PostAnswerEntity::getPostId).orElse(null);
            case COMMENT -> postCommentJpaRepository.findById(targetId).map(PostCommentEntity::getPostId).orElse(null);
            case AGENT_NOTE -> agentNoteJpaRepository.findById(targetId).map(PostAgentNoteEntity::getPostId).orElse(null);
            default -> null;
        };
        return postId == null ? Optional.empty() : postJpaRepository.findById(postId);
    }

    private boolean isLivePost(final UUID postId) {
        return postJpaRepository.findById(postId).filter(post -> !post.isDeleted()).isPresent();
    }

    private boolean canOpenPost(final UUID postId, final UserIdentity viewer) {
        return postJpaRepository.findById(postId).filter(post -> visibility.canViewPostThread(post, viewer)).isPresent();
    }

    private PostAnswerEntity answerOrNull(final UUID answerId) {
        return answerId == null ? null : postAnswerJpaRepository.findById(answerId).orElse(null);
    }

    private boolean canRead(final PostAnswerEntity answer, final UserIdentity viewer) {
        return canOpenPost(answer.getPostId(), viewer)
                && (!answer.isHidden() || visibility.canViewHiddenContent(viewer, answer.getAuthorUserId()));
    }

    private boolean canRead(final PostCommentEntity comment, final UserIdentity viewer) {
        if (!canOpenPost(comment.getPostId(), viewer)) {
            return false;
        }
        final boolean ownComment = visibility.canViewHiddenContent(viewer, comment.getAuthorUserId());
        if (comment.isHidden() && !ownComment) {
            return false;
        }
        final PostAnswerEntity parent = answerOrNull(comment.getAnswerId());
        return parent == null || !parent.isDeleted() && (!parent.isHidden() || ownComment
                || visibility.canViewHiddenContent(viewer, parent.getAuthorUserId()));
    }

    // A note follows the mask of the thread: a hidden or deleted trigger chain masks it for every reader.
    private boolean canRead(final PostAgentNoteEntity note, final UserIdentity viewer) {
        if (!canOpenPost(note.getPostId(), viewer)) {
            return false;
        }
        final PostAnswerEntity answer = answerOrNull(note.getAnswerId());
        final PostCommentEntity comment = note.getCommentId() == null
                ? null : postCommentJpaRepository.findById(note.getCommentId()).orElse(null);
        if (answer != null && answer.isDeleted() || comment != null && comment.isDeleted()) {
            return false;
        }
        final boolean hidden = note.isHidden() || answer != null && answer.isHidden()
                || comment != null && comment.isHidden();
        return !hidden || visibility.seesHiddenContent(viewer);
    }
}
