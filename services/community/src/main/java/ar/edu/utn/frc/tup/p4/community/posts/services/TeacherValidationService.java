package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityActivityPublisher;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventTarget;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventTargetType;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.TeacherValidationResponse;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Gives and removes the official teacher seal of posts and answers. The seal
 * is independent of the accepted answer and of the votes, so it never touches
 * them. Both operations are idempotent: asking for the state the content
 * already has changes nothing.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class TeacherValidationService {

    /** Target type reported for a post. */
    private static final String TARGET_POST = "POST";

    /** Target type reported for an answer. */
    private static final String TARGET_ANSWER = "ANSWER";

    /** Error message when a post is not found or deleted. */
    private static final String MSG_POST_NOT_FOUND = "Publicacion no encontrada";

    /** Error message when an answer is not found or deleted. */
    private static final String MSG_ANSWER_NOT_FOUND = "Respuesta no encontrada";

    /** Lifecycle notification publisher. */
    private final CommunityActivityPublisher notifications;

    /** Post repository. */
    private final PostJpaRepository postJpaRepository;

    /** Post answer repository. */
    private final PostAnswerJpaRepository answerJpaRepository;

    /** Guard checking the cohort permission of the caller. */
    private final CohortAccessGuard cohortAccessGuard;

    /** Cohort permission service, used for the read-only check. */
    private final CohortPermissionService cohortPermissionService;

    /** Starts the write transaction once the caller has been authorized. */
    private final TransactionTemplate transaction;

    /**
     * Creates the service on top of its collaborators.
     *
     * @param pPostRepo post repository
     * @param pAnswerRepo post answer repository
     * @param pCohortAccessGuard guard checking cohort permissions
     * @param pCohortPermissionService cohort permission service
     * @param pNotifications lifecycle notification publisher
     * @param pTransactionManager shared database transaction manager
     */
    public TeacherValidationService(final PostJpaRepository pPostRepo,
                                    final PostAnswerJpaRepository pAnswerRepo,
                                    final CohortAccessGuard pCohortAccessGuard,
                                    final CohortPermissionService pCohortPermissionService,
                                    final CommunityActivityPublisher pNotifications,
                                    final PlatformTransactionManager pTransactionManager) {
        this.notifications = pNotifications;
        this.postJpaRepository = pPostRepo;
        this.answerJpaRepository = pAnswerRepo;
        this.cohortAccessGuard = pCohortAccessGuard;
        this.cohortPermissionService = pCohortPermissionService;
        this.transaction = new TransactionTemplate(pTransactionManager);
    }

    /**
     * Sets the teacher seal of a post. The caller is authorized, which may call tpi-course,
     * before the write transaction opens and the post row is locked.
     *
     * @param postId identifier of the post
     * @param validated true to give the seal, false to remove it
     * @param caller gateway identity
     * @return the seal state of the post after the request
     */
    public TeacherValidationResponse applyPostValidation(final UUID postId, final boolean validated,
                                                       final GatewayPrincipal caller) {
        final UUID cohortId = postJpaRepository.findById(postId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(MSG_POST_NOT_FOUND))
                .getCohortId();
        authorize(cohortId, caller);

        return transaction.execute(ignored -> {
            final PostEntity post = postJpaRepository.findByIdForUpdate(postId)
                    .filter(found -> !found.isDeleted())
                    .orElseThrow(() -> CommunityException.notFound(MSG_POST_NOT_FOUND));
            recheckInsideTransaction(cohortId, post.getCohortId());

            if (post.isTeacherValidated() != validated) {
                post.setTeacherValidated(validated);
                post.setUpdatedAt(Instant.now());
                postJpaRepository.save(post);
                notifications.validationChanged(new CommunityEventTarget(post.getCohortId(),
                        CommunityEventTargetType.POST, postId, post.getAuthorUserId(), null), validated, caller.userId());
            }
            return new TeacherValidationResponse(TARGET_POST, postId, post.isTeacherValidated());
        });
    }

    /**
     * Sets the teacher seal of an answer. The caller is authorized, which may call tpi-course,
     * before the write transaction opens and the answer row is locked.
     *
     * @param answerId identifier of the answer
     * @param validated true to give the seal, false to remove it
     * @param caller gateway identity
     * @return the seal state of the answer after the request
     */
    public TeacherValidationResponse applyAnswerValidation(final UUID answerId, final boolean validated,
                                                         final GatewayPrincipal caller) {
        final UUID cohortId = cohortOfPost(activeAnswer(answerJpaRepository.findById(answerId)));
        authorize(cohortId, caller);

        return transaction.execute(ignored -> {
            final PostAnswerEntity answer = activeAnswer(answerJpaRepository.findByIdForUpdate(answerId));
            recheckInsideTransaction(cohortId, cohortOfPost(answer));

            if (answer.isTeacherValidated() != validated) {
                answer.setTeacherValidated(validated);
                answer.setUpdatedAt(Instant.now());
                answerJpaRepository.save(answer);
                notifications.validationChanged(new CommunityEventTarget(cohortId, CommunityEventTargetType.ANSWER,
                        answerId, answer.getAuthorUserId(), null), validated, caller.userId());
            }
            return new TeacherValidationResponse(TARGET_ANSWER, answerId, answer.isTeacherValidated());
        });
    }

    private PostAnswerEntity activeAnswer(final Optional<PostAnswerEntity> found) {
        return found.filter(answer -> !answer.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(MSG_ANSWER_NOT_FOUND));
    }

    private UUID cohortOfPost(final PostAnswerEntity answer) {
        return postJpaRepository.findById(answer.getPostId())
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(MSG_ANSWER_NOT_FOUND))
                .getCohortId();
    }

    private void authorize(final UUID cohortId, final GatewayPrincipal caller) {
        cohortAccessGuard.require(cohortId, caller, CohortPermission.VALIDATE_OFFICIALLY);
        cohortPermissionService.checkCommunityNotReadOnly(cohortId);
    }

    // What the permission check read may have changed while the roles were being resolved.
    private void recheckInsideTransaction(final UUID authorizedCohortId, final UUID lockedCohortId) {
        CohortPermissionService.requireSameCohort(authorizedCohortId, lockedCohortId);
        cohortPermissionService.checkCommunityNotReadOnly(authorizedCohortId);
    }
}
