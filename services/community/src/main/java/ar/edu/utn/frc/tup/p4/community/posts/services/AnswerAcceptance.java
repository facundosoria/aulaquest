package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Encapsulates the accept/unaccept workflow and invariants for answers.
 */
final class AnswerAcceptance {

    /** Answer for accepting an answer that moderation hid. */
    private static final String HIDDEN_ANSWER = "La respuesta fue ocultada por moderacion y no puede aceptarse";

    /** Post answers JPA repository. */
    private final PostAnswerJpaRepository answerRepository;

    /** Post JPA repository for updates and locks. */
    private final PostJpaRepository postJpaRepository;

    /** Post visibility evaluation service. */
    private final PostVisibilityService postVisibilityService;

    /** Cohort permissions service. */
    private final CohortPermissionService cohortPermissionService;

    /** Forum message events notifier. */
    private final ForumMessageEvents messageEvents;

    /** Transaction template for writes. */
    private final TransactionTemplate transaction;

    AnswerAcceptance(final PostAnswerJpaRepository pAnswerRepository,
                     final PostJpaRepository pPostJpaRepository,
                     final PostVisibilityService pPostVisibilityService,
                     final CohortPermissionService pCohortPermissionService,
                     final ForumMessageEvents pMessageEvents,
                     final TransactionTemplate pTransaction) {
        this.answerRepository = pAnswerRepository;
        this.postJpaRepository = pPostJpaRepository;
        this.postVisibilityService = pPostVisibilityService;
        this.cohortPermissionService = pCohortPermissionService;
        this.messageEvents = pMessageEvents;
        this.transaction = pTransaction;
    }

    /**
     * Executes the acceptance workflow, resolving remote access outside the
     * transaction and executing the transition inside a write transaction.
     *
     * @param answerId unique identifier of the answer
     * @param user authenticated caller identity
     * @return unique identifier of the parent post
     */
    UUID acceptAnswer(final UUID answerId, final UserIdentity user) {
        final UUID postId = answerRepository.findPostIdById(answerId)
                .orElseThrow(() -> CommunityException.notFound(AnswerGuards.NOT_FOUND_ANSWER));
        final PostEntity snapshot = postJpaRepository.findById(postId)
                .orElseThrow(() -> CommunityException.notFound(AnswerGuards.NOT_FOUND_POST));

        if (snapshot.isDeleted() || !postVisibilityService.canViewPostThread(snapshot, user)) {
            throw CommunityException.notFound(AnswerGuards.NOT_FOUND_POST);
        }
        cohortPermissionService.requireOwnOrganization(snapshot.getCohortId(), user);
        final PostAnswerEntity answer = requireVisibleAnswer(answerId, user, snapshot.getCohortId());
        AnswerGuards.requireQuestionAuthor(snapshot, user);
        if (!answer.isAccepted()) {
            AnswerGuards.requireNotOwnAnswer(answer, user);
        }
        if (answer.isHidden()) {
            throw CommunityException.conflict(HIDDEN_ANSWER);
        }

        cohortPermissionService.checkCommunityNotReadOnly(snapshot.getCohortId());

        final CommunityRole role = cohortPermissionService.resolveRole(snapshot.getCohortId(), user);
        if (!role.hasAccess()) {
            throw CommunityException.accessDenied("No tienes acceso a esta comunidad");
        }

        return transaction.execute(ignored -> storeAcceptance(answerId, postId, snapshot.getCohortId(), user));
    }

    // Before the question-author check: hidden looks missing
    // to whoever cannot see it.
    private PostAnswerEntity requireVisibleAnswer(final UUID answerId, final UserIdentity user, final UUID cohortId) {
        final PostAnswerEntity answer = answerRepository.findById(answerId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(AnswerGuards.NOT_FOUND_ANSWER));
        if (answer.isHidden()
                && !postVisibilityService.canViewHiddenContent(effectiveUser(user, cohortId), answer.getAuthorUserId())) {
            throw CommunityException.notFound(AnswerGuards.NOT_FOUND_ANSWER);
        }
        return answer;
    }

    // A student moderator sees hidden answers, as in the thread.
    // The role is a remote call: resolved only for a hidden answer.
    private UserIdentity effectiveUser(final UserIdentity user, final UUID cohortId) {
        if (user.bypassesCohortMembership()) {
            return user;
        }
        return user.withRole(cohortPermissionService.resolveRole(cohortId, user).name());
    }

    private UUID storeAcceptance(final UUID answerId,
                                 final UUID postId,
                                 final UUID cohortId,
                                 final UserIdentity user) {
        final PostEntity post = postJpaRepository.findByIdForUpdate(postId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(AnswerGuards.NOT_FOUND_POST));
        CohortPermissionService.requireSameCohort(cohortId, post.getCohortId());
        AnswerGuards.requireQuestionAuthor(post, user);
        cohortPermissionService.checkCommunityNotReadOnly(cohortId);
        AnswerGuards.requireForumNotArchived(postJpaRepository, postId);

        if (AnswerGuards.STATUS_LOCKED.equalsIgnoreCase(post.getStatus())) {
            throw CommunityException.conflict("La publicacion se encuentra bloqueada");
        }

        final PostAnswerEntity targetAnswer = answerRepository.findByIdForUpdate(answerId)
                .filter(found -> !found.isDeleted() && postId.equals(found.getPostId()))
                .orElseThrow(() -> CommunityException.notFound(AnswerGuards.NOT_FOUND_ANSWER));
        if (targetAnswer.isHidden()) {
            throw CommunityException.conflict(HIDDEN_ANSWER);
        }
        if (!targetAnswer.isAccepted()) {
            AnswerGuards.requireNotOwnAnswer(targetAnswer, user);
        }

        final Instant now = Instant.now();

        if (targetAnswer.isAccepted()) {
            targetAnswer.setAccepted(false);
            targetAnswer.setUpdatedAt(now);
            answerRepository.save(targetAnswer);
            return post.getId();
        }

        final Optional<PostAnswerEntity> currentlyAccepted = answerRepository
                .findByPostIdAndIsAcceptedTrue(post.getId());
        if (currentlyAccepted.isPresent()) {
            final PostAnswerEntity previousAnswer = currentlyAccepted.get();
            if (!previousAnswer.getId().equals(targetAnswer.getId())) {
                previousAnswer.setAccepted(false);
                previousAnswer.setUpdatedAt(now);
                answerRepository.saveAndFlush(previousAnswer);
            }
        }

        targetAnswer.setAccepted(true);
        targetAnswer.setUpdatedAt(now);
        answerRepository.save(targetAnswer);

        messageEvents.answerAccepted(post, targetAnswer, user.userId());

        return post.getId();
    }
}
