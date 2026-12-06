package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.posts.domain.VoteCounts;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.VoteRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.VoteResponse;
import ar.edu.utn.frc.tup.p4.community.posts.entities.AnswerVoteEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostVoteEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.AnswerVoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostVoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Domain service managing voting operations, toggle transitions and atomic counter updates.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class VoteService {

    /** Value representing a positive upvote. */
    public static final int UPVOTE = 1;

    /** Value representing a negative downvote. */
    public static final int DOWNVOTE = -1;

    /** Value representing no active vote. */
    public static final int NO_VOTE = 0;

    /** Multiplier applied to score delta when switching vote sign. */
    public static final int SWITCH_MULTIPLIER = 2;

    /** Status string representing a locked post. */
    private static final String STATUS_LOCKED = "LOCKED";

    /** Error message when a post is not found or deleted. */
    private static final String MSG_POST_NOT_FOUND = "Publicación no encontrada";

    /** Error message when an answer is not found or deleted. */
    private static final String MSG_ANSWER_NOT_FOUND = "Respuesta no encontrada";

    /** Post repository. */
    private final PostJpaRepository postJpaRepository;

    /** Post answer repository. */
    private final PostAnswerJpaRepository answerJpaRepository;

    /** Post vote repository. */
    private final PostVoteJpaRepository postVoteJpaRepository;

    /** Answer vote repository. */
    private final AnswerVoteJpaRepository answerVoteJpaRepository;

    /** Cohort permission service. */
    private final CohortPermissionService cohortPermissionService;

    /** Thread visibility rules (hidden content and D18 resolutions). */
    private final PostVisibilityService postVisibilityService;

    /** Starts the write transaction once the cohort role has been resolved. */
    private final TransactionTemplate transaction;

    /**
     * Constructs VoteService with required repositories and permission service.
     *
     * @param pPostRepo post repository
     * @param pAnswerRepo answer repository
     * @param pPostVoteRepo post vote repository
     * @param pAnswerVoteRepo answer vote repository
     * @param pCohortPermissionService cohort permission service
     * @param pPostVisibilityService thread visibility rules
     * @param pTransactionManager shared database transaction manager
     */
    public VoteService(final PostJpaRepository pPostRepo,
                       final PostAnswerJpaRepository pAnswerRepo,
                       final PostVoteJpaRepository pPostVoteRepo,
                       final AnswerVoteJpaRepository pAnswerVoteRepo,
                       final CohortPermissionService pCohortPermissionService,
                       final PostVisibilityService pPostVisibilityService,
                       final PlatformTransactionManager pTransactionManager) {
        this.postJpaRepository = pPostRepo;
        this.answerJpaRepository = pAnswerRepo;
        this.postVoteJpaRepository = pPostVoteRepo;
        this.answerVoteJpaRepository = pAnswerVoteRepo;
        this.cohortPermissionService = pCohortPermissionService;
        this.postVisibilityService = pPostVisibilityService;
        this.transaction = new TransactionTemplate(pTransactionManager);
    }

    /**
     * Submits, changes or cancels a vote on a post. The cohort role is resolved, which may call
     * tpi-course, before the write transaction opens, so a slow remote service never holds the post lock.
     *
     * @param postId unique identifier of the post
     * @param request vote request with value 1 or -1
     * @param user authenticated user identity
     * @return updated vote counters and user's current vote
     */
    public VoteResponse votePost(final UUID postId, final VoteRequest request, final UserIdentity user) {
        final PostEntity snapshot = postJpaRepository.findById(postId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(MSG_POST_NOT_FOUND));
        final UserIdentity viewer = requireCohortAccess(snapshot.getCohortId(), user);
        // May call roadmap or the challenge engine for a resolution, so it runs before the transaction.
        if (!postVisibilityService.canViewPostThread(snapshot, viewer)) {
            throw CommunityException.notFound(MSG_POST_NOT_FOUND);
        }
        return transaction.execute(ignored -> applyPostVote(postId, snapshot.getCohortId(), viewer, request, user));
    }

    /**
     * Submits, changes or cancels a vote on an answer. The cohort role is resolved, which may call
     * tpi-course, before the write transaction opens, so a slow remote service never holds the answer lock.
     *
     * @param answerId unique identifier of the answer
     * @param request vote request with value 1 or -1
     * @param user authenticated user identity
     * @return updated vote counters and user's current vote
     */
    public VoteResponse voteAnswer(final UUID answerId, final VoteRequest request, final UserIdentity user) {
        final PostAnswerEntity snapshot = answerJpaRepository.findById(answerId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(MSG_ANSWER_NOT_FOUND));
        final PostEntity snapshotPost = postJpaRepository.findById(snapshot.getPostId())
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(MSG_POST_NOT_FOUND));
        final UserIdentity viewer = requireCohortAccess(snapshotPost.getCohortId(), user);
        // May call roadmap or the challenge engine for a resolution, so it runs before the transaction.
        if (!postVisibilityService.canViewPostThread(snapshotPost, viewer)) {
            throw CommunityException.notFound(MSG_POST_NOT_FOUND);
        }
        requireVisibleAnswer(snapshot, viewer, user);
        return transaction.execute(ignored -> applyAnswerVote(
                answerId, snapshotPost.getCohortId(), viewer, request, user));
    }

    /**
     * Rejects a read-only community and a caller without access to the cohort. It runs with no
     * transaction open because resolving the role may call tpi-course.
     *
     * @param cohortId cohort of the voted content
     * @param user authenticated user identity
     * @return the identity with the cohort role, as the visibility rules evaluate it
     */
    private UserIdentity requireCohortAccess(final UUID cohortId, final UserIdentity user) {
        cohortPermissionService.checkCommunityNotReadOnly(cohortId);
        final CommunityRole role = cohortPermissionService.resolveRole(cohortId, user);
        if (!role.hasAccess()) {
            throw CommunityException.accessDenied("Acceso denegado a la cohorte");
        }
        return user.bypassesCohortMembership() ? user : user.withRole(role.name());
    }

    /**
     * Hidden content reads as missing for whoever cannot see it, as in the thread. It is evaluated
     * again under the lock, where the post may have been hidden since the visibility was resolved.
     * The release of a resolution is not evaluated again because it can call remote services.
     *
     * @param post locked post
     * @param viewer identity with the cohort role
     */
    private void requireStillVisible(final PostEntity post, final UserIdentity viewer) {
        if (postVisibilityService.hidesFrom(post, viewer)) {
            throw CommunityException.notFound(MSG_POST_NOT_FOUND);
        }
    }

    /**
     * Same rule as the thread: a hidden answer reads as missing to whoever cannot see it.
     *
     * @param answer answer being voted
     * @param viewer identity with the cohort role
     * @param user gateway identity of the voter
     */
    private void requireVisibleAnswer(final PostAnswerEntity answer, final UserIdentity viewer,
                                      final UserIdentity user) {
        if (answer.isHidden() && !postVisibilityService.seesHiddenContent(viewer)
                && !user.userId().equals(answer.getAuthorUserId())) {
            throw CommunityException.notFound(MSG_ANSWER_NOT_FOUND);
        }
    }

    /**
     * Locks the post and re-validates what can change since the role was resolved, then stores the vote.
     *
     * @param postId unique identifier of the post
     * @param cohortId cohort the caller was authorized against
     * @param viewer identity with the cohort role, as the visibility rules evaluate it
     * @param request vote request with value 1 or -1
     * @param user authenticated user identity
     * @return updated vote counters and user's current vote
     */
    private VoteResponse applyPostVote(final UUID postId, final UUID cohortId, final UserIdentity viewer,
                                       final VoteRequest request, final UserIdentity user) {
        final PostEntity post = postJpaRepository.findByIdForUpdate(postId)
                .orElseThrow(() -> CommunityException.notFound(MSG_POST_NOT_FOUND));
        if (post.isDeleted()) {
            throw CommunityException.notFound(MSG_POST_NOT_FOUND);
        }
        CohortPermissionService.requireSameCohort(cohortId, post.getCohortId());
        cohortPermissionService.checkCommunityNotReadOnly(cohortId);
        requireStillVisible(post, viewer);

        if (user.userId().equals(post.getAuthorUserId())) {
            throw CommunityException.selfVote("No es posible votar una publicacion propia");
        }

        requireForumNotArchived(postId);
        if (STATUS_LOCKED.equalsIgnoreCase(post.getStatus())) {
            throw CommunityException.conflict("La publicacion se encuentra bloqueada");
        }

        final int requestedValue = request.value();
        final Optional<PostVoteEntity> optVote = postVoteJpaRepository.findByPostIdAndUserId(postId, user.userId());
        final Optional<Short> currentVote = optVote.map(PostVoteEntity::getVoteValue);
        final VoteTransition transition = calculateTransition(currentVote, requestedValue);

        applyPostVotePersistence(optVote, transition, postId, user.userId(), requestedValue);

        final VoteCounts updatedCounts = postJpaRepository.updateVoteCounters(
                postId, transition.deltaScore(), transition.deltaUpvotes(), transition.deltaDownvotes());

        return new VoteResponse(
                updatedCounts.score(),
                updatedCounts.upvotesCount(),
                updatedCounts.downvotesCount(),
                transition.myVote()
        );
    }

    /**
     * Locks the answer and re-validates what can change since the role was resolved, then stores the vote.
     *
     * @param answerId unique identifier of the answer
     * @param cohortId cohort the caller was authorized against
     * @param viewer identity with the cohort role, as the visibility rules evaluate it
     * @param request vote request with value 1 or -1
     * @param user authenticated user identity
     * @return updated vote counters and user's current vote
     */
    private VoteResponse applyAnswerVote(final UUID answerId, final UUID cohortId, final UserIdentity viewer,
                                         final VoteRequest request, final UserIdentity user) {
        final PostAnswerEntity answer = answerJpaRepository.findByIdForUpdate(answerId)
                .orElseThrow(() -> CommunityException.notFound(MSG_ANSWER_NOT_FOUND));
        if (answer.isDeleted()) {
            throw CommunityException.notFound(MSG_ANSWER_NOT_FOUND);
        }

        final PostEntity post = postJpaRepository.findById(answer.getPostId())
                .orElseThrow(() -> CommunityException.notFound(MSG_POST_NOT_FOUND));
        if (post.isDeleted()) {
            throw CommunityException.notFound(MSG_POST_NOT_FOUND);
        }
        CohortPermissionService.requireSameCohort(cohortId, post.getCohortId());
        cohortPermissionService.checkCommunityNotReadOnly(cohortId);
        requireStillVisible(post, viewer);
        requireVisibleAnswer(answer, viewer, user);

        if (user.userId().equals(answer.getAuthorUserId())) {
            throw CommunityException.selfVote("No es posible votar una respuesta propia");
        }

        requireForumNotArchived(post.getId());
        if (STATUS_LOCKED.equalsIgnoreCase(post.getStatus())) {
            throw CommunityException.conflict("La publicacion se encuentra bloqueada");
        }

        final int requestedValue = request.value();
        final Optional<AnswerVoteEntity> optVote = answerVoteJpaRepository
                .findByAnswerIdAndUserId(answerId, user.userId());
        final Optional<Short> currentVote = optVote.map(AnswerVoteEntity::getVoteValue);
        final VoteTransition transition = calculateTransition(currentVote, requestedValue);

        applyAnswerVotePersistence(optVote, transition, answerId, user.userId(), requestedValue);

        final VoteCounts updatedCounts = answerJpaRepository.updateVoteCounters(
                answerId, transition.deltaScore(), transition.deltaUpvotes(), transition.deltaDownvotes());

        return new VoteResponse(
                updatedCounts.score(),
                updatedCounts.upvotesCount(),
                updatedCounts.downvotesCount(),
                transition.myVote()
        );
    }

    /**
     * Calculates the delta changes and the resulting vote state for a given transition.
     *
     * @param currentVote existing vote value if present
     * @param requestedValue requested vote value (1 or -1)
     * @return calculated transition parameters
     */
    private VoteTransition calculateTransition(final Optional<Short> currentVote, final int requestedValue) {
        if (currentVote.isEmpty()) {
            final int deltaUp = requestedValue == UPVOTE ? 1 : 0;
            final int deltaDown = requestedValue == DOWNVOTE ? 1 : 0;
            return new VoteTransition(requestedValue, deltaUp, deltaDown, requestedValue);
        }

        final short existing = currentVote.get();
        if (existing == requestedValue) {
            final int deltaUp = requestedValue == UPVOTE ? -1 : 0;
            final int deltaDown = requestedValue == DOWNVOTE ? -1 : 0;
            return new VoteTransition(-requestedValue, deltaUp, deltaDown, NO_VOTE);
        }

        final int deltaUp = requestedValue == UPVOTE ? 1 : -1;
        final int deltaDown = requestedValue == DOWNVOTE ? 1 : -1;
        final int deltaScore = SWITCH_MULTIPLIER * requestedValue;
        return new VoteTransition(deltaScore, deltaUp, deltaDown, requestedValue);
    }

    /**
     * Persists or deletes a post vote according to the transition state.
     *
     * @param optVote existing vote entity if found
     * @param transition calculated transition
     * @param postId post identifier
     * @param userId user identifier
     * @param requestedValue requested value
     */
    private void applyPostVotePersistence(final Optional<PostVoteEntity> optVote,
                                          final VoteTransition transition,
                                          final UUID postId,
                                          final UUID userId,
                                          final int requestedValue) {
        if (transition.myVote() == NO_VOTE) {
            optVote.ifPresent(postVoteJpaRepository::delete);
        } else if (optVote.isEmpty()) {
            postVoteJpaRepository.save(new PostVoteEntity(postId, userId, (short) requestedValue, Instant.now()));
        } else {
            final PostVoteEntity vote = optVote.get();
            vote.setVoteValue((short) requestedValue);
            postVoteJpaRepository.save(vote);
        }
    }

    /**
     * Persists or deletes an answer vote according to the transition state.
     *
     * @param optVote existing vote entity if found
     * @param transition calculated transition
     * @param answerId answer identifier
     * @param userId user identifier
     * @param requestedValue requested value
     */
    private void applyAnswerVotePersistence(final Optional<AnswerVoteEntity> optVote,
                                            final VoteTransition transition,
                                            final UUID answerId,
                                            final UUID userId,
                                            final int requestedValue) {
        if (transition.myVote() == NO_VOTE) {
            optVote.ifPresent(answerVoteJpaRepository::delete);
        } else if (optVote.isEmpty()) {
            answerVoteJpaRepository.save(new AnswerVoteEntity(answerId, userId, (short) requestedValue, Instant.now()));
        } else {
            final AnswerVoteEntity vote = optVote.get();
            vote.setVoteValue((short) requestedValue);
            answerVoteJpaRepository.save(vote);
        }
    }

    /**
     * Internal transition calculation record.
     *
     * @param deltaScore score delta to apply
     * @param deltaUpvotes upvotes delta to apply
     * @param deltaDownvotes downvotes delta to apply
     * @param myVote resulting active vote of the user
     */
    private record VoteTransition(int deltaScore, int deltaUpvotes, int deltaDownvotes, int myVote) {
    }

    private void requireForumNotArchived(final UUID postId) {
        if (postJpaRepository.lockForumArchived(postId).orElse(false)) {
            throw CommunityException.forumArchived();
        }
    }
}
