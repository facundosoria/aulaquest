package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentVersion;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuditEntry;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ContentRevisionService;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ModerationAuditService;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateAnswerRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAnswerResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateAnswerRequest;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Domain service managing post answer lifecycle rules, moderation audit logs, and mutations.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AnswerService {

    /** Post JPA repository for lookups and atomic counter operations. */
    private final PostJpaRepository postJpaRepository;

    /** Post answers JPA repository. */
    private final PostAnswerJpaRepository answerRepository;

    /** Post visibility evaluation service. */
    private final PostVisibilityService postVisibilityService;

    /** Notification events and agent notes that follow storing an answer. */
    private final ForumMessageEvents messageEvents;

    /** Cohort permissions service. */
    private final CohortPermissionService cohortPermissionService;

    /** Moderation audit logging service. */
    private final ModerationAuditService moderationAuditService;

    /** Version history of edited content. */
    private final ContentRevisionService contentRevisionService;

    /** Time an author has to edit their own answer. */
    private final EditWindow editWindow;

    /** Starts the write transaction of each mutation once its remote checks are done. */
    private final TransactionTemplate transaction;

    /** Collaborator encapsulating answer acceptance workflows. */
    private final AnswerAcceptance answerAcceptance;

    /**
     * Constructs AnswerService with domain, messaging, and audit dependencies.
     *
     * @param pPostJpaRepo post JPA repository
     * @param pAnswerRepo answer JPA repository
     * @param pVisibilityService post visibility service
     * @param pMessageEvents notification events and agent notes of stored answers
     * @param pPermissionService cohort permissions service
     * @param pAuditService moderation audit service
     * @param pContentRevisionService version history service
     * @param pEditWindow time an author has to edit their own answer
     * @param pTransactionManager shared database transaction manager
     */
    public AnswerService(final PostJpaRepository pPostJpaRepo,
                         final PostAnswerJpaRepository pAnswerRepo,
                         final PostVisibilityService pVisibilityService,
                         final ForumMessageEvents pMessageEvents,
                         final CohortPermissionService pPermissionService,
                         final ModerationAuditService pAuditService,
                         final ContentRevisionService pContentRevisionService,
                         final EditWindow pEditWindow,
                         final PlatformTransactionManager pTransactionManager) {
        this.postJpaRepository = pPostJpaRepo;
        this.answerRepository = pAnswerRepo;
        this.postVisibilityService = pVisibilityService;
        this.messageEvents = pMessageEvents;
        this.cohortPermissionService = pPermissionService;
        this.moderationAuditService = pAuditService;
        this.contentRevisionService = pContentRevisionService;
        this.editWindow = pEditWindow;
        this.transaction = new TransactionTemplate(pTransactionManager);
        this.answerAcceptance = new AnswerAcceptance(
                pAnswerRepo,
                pPostJpaRepo,
                pVisibilityService,
                pPermissionService,
                pMessageEvents,
                this.transaction
        );
    }

    /**
     * Submits an answer to a post, validating post state, updating answer counters and notifying
     * the question author through {@link ForumMessageEvents}, which also requests an agent note on a mention.
     * The visibility of the thread and the cohort membership may call remote services, so they are
     * resolved before the write transaction opens; the state they depend on is checked again inside it.
     *
     * @param postId unique identifier of the post being answered
     * @param request answer submission payload
     * @param user authenticated user identity
     * @return created answer representation
     */
    public PostAnswerResponse createAnswer(final UUID postId, final CreateAnswerRequest request,
                                           final UserIdentity user) {
        final PostEntity snapshot = postJpaRepository.findById(postId)
                .orElseThrow(() -> CommunityException.notFound(AnswerGuards.NOT_FOUND_POST));

        if (snapshot.isDeleted() || !postVisibilityService.canViewPostThread(snapshot, user)) {
            throw CommunityException.notFound(AnswerGuards.NOT_AVAILABLE_POST);
        }

        cohortPermissionService.checkCommunityNotReadOnly(snapshot.getCohortId());

        final CommunityRole role = cohortPermissionService.resolveRole(snapshot.getCohortId(), user);
        if (!role.hasAccess()) {
            throw CommunityException.accessDenied("No eres miembro de la cohorte");
        }

        return transaction.execute(ignored -> storeAnswer(postId, snapshot.getCohortId(), request, user, role));
    }

    /**
     * Reads the post again and re-validates what can change since the visibility and the membership
     * were resolved, then stores the answer.
     *
     * @param postId unique identifier of the post being answered
     * @param cohortId cohort the caller was authorized against
     * @param request answer submission payload
     * @param user authenticated user identity
     * @param role cohort role the caller holds
     * @return created answer representation
     */
    private PostAnswerResponse storeAnswer(final UUID postId, final UUID cohortId,
                                           final CreateAnswerRequest request, final UserIdentity user,
                                           final CommunityRole role) {
        final PostEntity post = postJpaRepository.findById(postId)
                .orElseThrow(() -> CommunityException.notFound(AnswerGuards.NOT_FOUND_POST));
        if (post.isDeleted() || postVisibilityService.hidesFrom(post, user)) {
            throw CommunityException.notFound(AnswerGuards.NOT_AVAILABLE_POST);
        }
        CohortPermissionService.requireSameCohort(cohortId, post.getCohortId());
        cohortPermissionService.checkCommunityNotReadOnly(cohortId);
        AnswerGuards.requireForumNotArchived(postJpaRepository, postId);

        final String status = post.getStatus();
        if ("CLOSED".equalsIgnoreCase(status) || "DUPLICATE".equalsIgnoreCase(status)
                || "LOCKED".equalsIgnoreCase(status)) {
            throw CommunityException.conflict("La publicacion no admite respuestas en su estado actual: " + status);
        }

        final Instant now = Instant.now();
        final PostAnswerEntity entity = new PostAnswerEntity();
        entity.setId(UUID.randomUUID());
        entity.setPostId(post.getId());
        entity.setAuthorUserId(user.userId());
        entity.setContentMarkdown(request.contentMarkdown());
        entity.setContentFormat(request.contentFormat());
        entity.setScore(0);
        entity.setUpvotesCount(0);
        entity.setDownvotesCount(0);
        entity.setAccepted(false);
        entity.setTeacherValidated(false);
        entity.setHidden(false);
        entity.setDeleted(false);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);

        answerRepository.save(entity);
        postJpaRepository.incrementAndGetAnswersCount(post.getId());

        messageEvents.answerCreated(post, entity, user, role);

        return mapToResponse(entity);
    }

    /**
     * Partially updates the markdown content of an answer according to the D8 permission matrix and records
     * the moderation audit. The cohort role may call a remote service, so it is resolved before the write
     * transaction opens; the state the permissions depend on is checked again inside it.
     *
     * @param answerId unique identifier of the answer
     * @param request updated markdown payload
     * @param user authenticated user identity
     * @return updated answer representation
     */
    public PostAnswerResponse updateAnswer(final UUID answerId,
                                           final UpdateAnswerRequest request,
                                           final UserIdentity user) {
        final PostAnswerEntity snapshot = AnswerGuards.getActiveAnswer(answerRepository, answerId);
        final PostEntity post = AnswerGuards.getLivePost(postJpaRepository, snapshot.getPostId());

        cohortPermissionService.checkCommunityNotReadOnly(post.getCohortId());

        final CommunityRole role = AnswerGuards.requireAccess(cohortPermissionService, post.getCohortId(), user);

        final boolean isAuthor = user.userId() != null && user.userId().equals(snapshot.getAuthorUserId());
        requireEditable(post, snapshot, isAuthor, user, role);
        AnswerGuards.validateUpdateAnswerPermissions(post, role, isAuthor, request);
        if (isAuthor) {
            editWindow.requireOpen(snapshot.getCreatedAt());
        }
        AnswerGuards.requireContent(request);

        return transaction.execute(ignored -> storeUpdate(answerId, post.getCohortId(), request, user, role));
    }

    private PostAnswerResponse storeUpdate(final UUID answerId, final UUID cohortId,
                                           final UpdateAnswerRequest request, final UserIdentity user,
                                           final CommunityRole role) {
        final PostAnswerEntity answer = answerRepository.findByIdForUpdate(answerId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(AnswerGuards.NOT_FOUND_ANSWER));
        final PostEntity post = AnswerGuards.getLivePost(postJpaRepository, answer.getPostId());
        CohortPermissionService.requireSameCohort(cohortId, post.getCohortId());
        cohortPermissionService.checkCommunityNotReadOnly(cohortId);
        AnswerGuards.requireForumNotArchived(postJpaRepository, post.getId());

        final boolean isAuthor = user.userId() != null && user.userId().equals(answer.getAuthorUserId());
        requireEditable(post, answer, isAuthor, user, role);
        AnswerGuards.validateUpdateAnswerPermissions(post, role, isAuthor, request);
        if (isAuthor) {
            editWindow.requireOpen(answer.getCreatedAt());
        }

        final String oldContent = answer.getContentMarkdown();
        final String oldFormat = answer.getContentFormat();
        answer.setContentMarkdown(request.contentMarkdown());
        if (request.contentFormat() != null) {
            answer.setContentFormat(request.contentFormat());
        }
        answer.setUpdatedAt(Instant.now());
        answerRepository.save(answer);
        messageEvents.answerEdited(post, answer, oldContent, oldFormat, user, role);

        if (!request.contentMarkdown().equals(oldContent) || !answer.getContentFormat().equals(oldFormat)) {
            contentRevisionService.record(post.getCohortId(), ReportTargetType.ANSWER, answerId,
                    user.userId(), new ContentVersion(null, oldContent, oldFormat));
        }
        if (!isAuthor && !request.contentMarkdown().equals(oldContent)) {
            moderationAuditService.recordAudit(new ModerationAuditEntry(
                    post.getCohortId(),
                    user,
                    role,
                    ModerationAuditLogEntity.ACTION_EDIT_BODY,
                    "ANSWER",
                    answerId,
                    request.reason(),
                    oldContent,
                    request.contentMarkdown()
            ));
        }

        return mapToResponse(answer);
    }

    // Moderation can still edit a hidden answer of someone else: that edit is audited.
    private void requireEditable(final PostEntity post, final PostAnswerEntity answer, final boolean isAuthor,
                                 final UserIdentity user, final CommunityRole role) {
        final UserIdentity effectiveUser = user.bypassesCohortMembership() ? user : user.withRole(role.name());
        requireVisibleAnswer(answer, effectiveUser);
        postVisibilityService.requireEditable(post, isAuthor && answer.isHidden(), effectiveUser);
    }

    // A hidden answer looks missing (404) to whoever cannot see it, before any 403 confirms it exists.
    private void requireVisibleAnswer(final PostAnswerEntity answer, final UserIdentity effectiveUser) {
        if (answer.isHidden()
                && !postVisibilityService.canViewHiddenContent(effectiveUser, answer.getAuthorUserId())) {
            throw CommunityException.notFound(AnswerGuards.NOT_FOUND_ANSWER);
        }
    }

    // Deleting follows the edit rule: 404 when the thread is closed to the caller, 409 on the author's hidden answer.
    private void requireDeletable(final PostEntity post, final PostAnswerEntity answer, final UserIdentity user,
                                  final CommunityRole role) {
        final UserIdentity effectiveUser = user.bypassesCohortMembership() ? user : user.withRole(role.name());
        if (!postVisibilityService.canViewPostThread(post, effectiveUser)) {
            throw CommunityException.notFound(AnswerGuards.NOT_FOUND_POST);
        }
        requireVisibleAnswer(answer, effectiveUser);
        final boolean isAuthor = user.userId() != null && user.userId().equals(answer.getAuthorUserId());
        postVisibilityService.requireEditable(post, isAuthor && answer.isHidden(), effectiveUser);
    }

    /**
     * Soft deletes an answer per role permissions and releases its answers_count slot.
     * The cohort role may call a remote service, so it is resolved before the write transaction
     * opens and the answer is locked; the state the permissions depend on is checked again once locked.
     *
     * @param answerId unique identifier of the answer
     * @param user authenticated user identity
     */
    public void deleteAnswer(final UUID answerId, final UserIdentity user) {
        final PostAnswerEntity snapshot = AnswerGuards.getActiveAnswer(answerRepository, answerId);
        final PostEntity post = postJpaRepository.findById(snapshot.getPostId())
                .orElseThrow(() -> CommunityException.notFound(AnswerGuards.NOT_FOUND_POST));

        cohortPermissionService.checkCommunityNotReadOnly(post.getCohortId());

        final CommunityRole role = AnswerGuards.requireAccess(cohortPermissionService, post.getCohortId(), user);
        requireDeletable(post, snapshot, user, role);
        AnswerGuards.requireMayDelete(role, user, snapshot);

        transaction.executeWithoutResult(ignored -> storeDeletion(answerId, post.getCohortId(), user, role));
    }

    private void storeDeletion(final UUID answerId, final UUID cohortId, final UserIdentity user,
                               final CommunityRole role) {
        // The row lock makes a second concurrent delete see is_deleted and answer
        // 404, so the counter is never decremented twice for the same answer.
        final PostAnswerEntity answer = answerRepository.findByIdForUpdate(answerId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(AnswerGuards.NOT_FOUND_ANSWER));
        final PostEntity post = postJpaRepository.findById(answer.getPostId())
                .orElseThrow(() -> CommunityException.notFound(AnswerGuards.NOT_FOUND_POST));
        CohortPermissionService.requireSameCohort(cohortId, post.getCohortId());
        cohortPermissionService.checkCommunityNotReadOnly(cohortId);
        AnswerGuards.requireForumNotArchived(postJpaRepository, post.getId());
        // Moderation may hide the answer after the checks: its author gets the 409 here too.
        final boolean isAuthor = user.userId() != null && user.userId().equals(answer.getAuthorUserId());
        requireEditable(post, answer, isAuthor, user, role);
        AnswerGuards.requireMayDelete(role, user, answer);

        answer.setDeleted(true);
        answer.setUpdatedAt(Instant.now());
        answerRepository.save(answer);
        postJpaRepository.decrementAndGetAnswersCount(post.getId());
    }

    /**
     * Accepts, toggles off, or replaces the accepted answer of a question post.
     * Only the question author is allowed to perform this operation. The visibility of the thread
     * and the cohort role may call remote services, so they are resolved before the write
     * transaction opens and the post lock is taken.
     *
     * @param answerId unique identifier of the answer
     * @param user authenticated user identity
     * @return unique identifier of the parent post
     */
    public UUID acceptAnswer(final UUID answerId, final UserIdentity user) {
        return answerAcceptance.acceptAnswer(answerId, user);
    }

    private PostAnswerResponse mapToResponse(final PostAnswerEntity entity) {
        return new PostAnswerResponse(
                entity.getId(),
                entity.getPostId(),
                entity.getAuthorUserId(),
                entity.getContentMarkdown(),
                entity.getScore(),
                entity.getUpvotesCount(),
                entity.getDownvotesCount(),
                0,
                entity.isAccepted(),
                entity.isTeacherValidated(),
                entity.isHidden(),
                entity.isDeleted(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                List.of(),
                List.of(),
                editWindow.editableUntil(entity.getCreatedAt()),
                entity.getContentFormat()
        );
    }
}
