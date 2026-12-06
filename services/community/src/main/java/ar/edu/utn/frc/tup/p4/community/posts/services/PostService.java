package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.agentnotes.dtos.AgentNoteListResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.CanonicalPostResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAnswerResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAttachmentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAuthorResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostCommentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostDetailResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.ThreadAnswerResponse;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Domain service for community post thread operations.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class PostService {

    /** Post JPA repository for entity lookups and custom operations. */
    private final PostJpaRepository postJpaRepository;

    /** Post answers JPA repository. */
    private final PostAnswerJpaRepository answerRepository;

    /** Post comments JPA repository. */
    private final PostCommentJpaRepository commentRepository;

    /** Supplemental post metadata service for tags and attachments. */
    private final PostSupplementalDataService supplementalDataService;

    /** Active votes resolution service for thread post and answers. */
    private final PostThreadVoteService threadVoteService;

    /** Post visibility evaluation service. */
    private final PostVisibilityService postVisibilityService;

    /** Cohort permission resolver aligning the thread with the D8 matrix. */
    private final CohortPermissionService cohortPermissionService;

    /** Time an author has to edit their own content, for {@code editable_until}. */
    private final EditWindow editWindow;

    /** Decides which reads count as views (issue 118). */
    private final ThreadViewCounter viewCounter;

    /** Opens the transaction of the database reads once the access checks are done (issue 111). */
    private final TransactionTemplate transaction;

    /** Same, for the reads that write nothing. */
    private final TransactionTemplate readTransaction;

    /**
     * Constructs a PostService with required repositories and domain ports.
     *
     * @param pPostJpaRepo post JPA repository
     * @param pAnswerRepo post answers repository
     * @param pCommentRepo post comments repository
     * @param pSupplementalDataService supplemental metadata service
     * @param pThreadVoteService active vote resolution service
     * @param pVisibilityService visibility evaluation service
     * @param pPermissionService cohort permission resolver
     * @param pEditWindow time an author has to edit their own content
     * @param pViewCounter decides which reads count as views
     * @param pTransactionManager shared database transaction manager
     */
    public PostService(final PostJpaRepository pPostJpaRepo,
                       final PostAnswerJpaRepository pAnswerRepo,
                       final PostCommentJpaRepository pCommentRepo,
                       final PostSupplementalDataService pSupplementalDataService,
                       final PostThreadVoteService pThreadVoteService,
                       final PostVisibilityService pVisibilityService,
                       final CohortPermissionService pPermissionService,
                       final EditWindow pEditWindow,
                       final ThreadViewCounter pViewCounter,
                       final PlatformTransactionManager pTransactionManager) {
        this.postJpaRepository = pPostJpaRepo;
        this.answerRepository = pAnswerRepo;
        this.commentRepository = pCommentRepo;
        this.supplementalDataService = pSupplementalDataService;
        this.threadVoteService = pThreadVoteService;
        this.postVisibilityService = pVisibilityService;
        this.cohortPermissionService = pPermissionService;
        this.editWindow = pEditWindow;
        this.viewCounter = pViewCounter;
        this.transaction = new TransactionTemplate(pTransactionManager);
        this.readTransaction = new TransactionTemplate(pTransactionManager);
        this.readTransaction.setReadOnly(true);
    }

    /**
     * Lists only the agent notes of a thread, with the permissions and masking
     * of the thread detail. The front polls it while a note is pending.
     *
     * @param postId post unique identifier
     * @param user current authenticated user identity
     * @return agent notes of the thread
     */
    public AgentNoteListResponse getAgentNotes(final UUID postId, final UserIdentity user) {
        final PostEntity snapshot = findPost(postId);
        // The role and the visibility may call tpi-course and roadmap, so they are resolved
        // before the read transaction opens.
        final UserIdentity effectiveUser = resolveEffectiveUser(snapshot, user);
        requireVisible(snapshot, effectiveUser);
        return readTransaction.execute(ignored -> {
            final PostEntity post = revalidate(postId, snapshot, effectiveUser);
            return new AgentNoteListResponse(supplementalDataService.findAgentNotes(post, effectiveUser));
        });
    }

    /**
     * Checks, without a transaction, that the user can read the thread of a post. It answers
     * the same 404 as {@link #getPostThread}, so a caller can reject the request before it
     * writes something that the thread read that follows would turn into a 404.
     *
     * @param postId post unique identifier
     * @param user current authenticated user identity
     */
    public void requireThreadAccess(final UUID postId, final UserIdentity user) {
        final PostEntity post = findPost(postId);
        requireVisible(post, resolveEffectiveUser(post, user));
    }

    /**
     * Retrieves the complete thread of a post, incrementing views count and sorting answers.
     *
     * @param postId post unique identifier
     * @param page answers page number
     * @param size answers page size
     * @param user current authenticated user identity
     * @return post thread details
     */
    public PostDetailResponse getPostThread(final UUID postId, final int page, final int size,
                                            final UserIdentity user) {
        return getPostThread(postId, page, size, user, true);
    }

    /**
     * Retrieves the complete thread of a post, optionally incrementing views count and sorting answers.
     *
     * @param postId post unique identifier
     * @param page answers page number
     * @param size answers page size
     * @param user current authenticated user identity
     * @param trackView whether to increment views count
     * @return post thread details
     */
    public PostDetailResponse getPostThread(final UUID postId, final int page, final int size,
                                            final UserIdentity user, final boolean trackView) {
        final PostEntity snapshot = findPost(postId);
        // The role and the visibility may call tpi-course and roadmap, so they are resolved
        // before the transaction opens and its connection is taken.
        final UserIdentity effectiveUser = resolveEffectiveUser(snapshot, user);
        requireVisible(snapshot, effectiveUser);
        return transaction.execute(ignored -> readThread(
                revalidate(postId, snapshot, effectiveUser), page, size, effectiveUser, trackView));
    }

    private PostEntity findPost(final UUID postId) {
        return postJpaRepository.findById(postId)
                .orElseThrow(() -> CommunityException.notFound("Publicacion no encontrada"));
    }

    private void requireVisible(final PostEntity post, final UserIdentity effectiveUser) {
        if (!postVisibilityService.canViewPostThread(post, effectiveUser)) {
            throw CommunityException.notFound("Publicacion no encontrada o no visible");
        }
    }

    /**
     * Reads the post again inside the transaction and re-validates what can change since the access
     * checks ran: that it still exists, still belongs to the cohort the role was resolved for and is
     * not hidden from the reader. The release of a challenge resolution is not asked again: it is
     * the only remote check, and a release is never undone.
     *
     * @param postId post being read
     * @param snapshot post as read before the transaction
     * @param effectiveUser reader with the role resolved for the cohort of the snapshot
     * @return the post as it is now
     */
    private PostEntity revalidate(final UUID postId, final PostEntity snapshot, final UserIdentity effectiveUser) {
        final PostEntity post = findPost(postId);
        CohortPermissionService.requireSameCohort(snapshot.getCohortId(), post.getCohortId());
        if (postVisibilityService.hidesFrom(post, effectiveUser) || postVisibilityService.deletedFrom(post, effectiveUser)) {
            throw CommunityException.notFound("Publicacion no encontrada o no visible");
        }
        return post;
    }

    private PostDetailResponse readThread(final PostEntity post, final int page, final int size,
                                          final UserIdentity effectiveUser, final boolean trackView) {
        final UUID postId = post.getId();
        List<TagResponse> tags = supplementalDataService.findTags(postId);
        List<PostAttachmentResponse> attachments = supplementalDataService.findAttachments(postId, post.isDeleted());

        List<PostCommentEntity> directCommentEntities = commentRepository.findDirectCommentsByPostId(postId);

        Pageable pageable = PageRequest.of(page, size);
        Page<PostAnswerEntity> answersPage = answerRepository.findAnswersByPostId(postId, pageable);

        List<UUID> answerIds = answersPage.getContent().stream()
                .map(PostAnswerEntity::getId)
                .toList();

        List<PostCommentEntity> answerCommentEntities = answerIds.isEmpty()
                ? List.of()
                : commentRepository.findCommentsByPostIdAndAnswerIds(postId, answerIds);

        List<UUID> allCommentIds = Stream.concat(
                directCommentEntities.stream().map(PostCommentEntity::getId),
                answerCommentEntities.stream().map(PostCommentEntity::getId)
        ).toList();

        Map<UUID, List<PostAttachmentResponse>> attachmentsByCommentId =
                supplementalDataService.findAttachmentsForComments(allCommentIds);
        Map<UUID, List<PostAttachmentResponse>> attachmentsByAnswerId =
                supplementalDataService.findAttachmentsForAnswers(answerIds);

        List<PostCommentResponse> postComments = directCommentEntities.stream()
                .map(c -> mapComment(c, effectiveUser, attachmentsByCommentId.getOrDefault(c.getId(), List.of()),
                        false, false))
                .toList();

        Set<UUID> answersHiddenFromUser = answersPage.getContent().stream()
                .filter(a -> a.isHidden() && !canViewHiddenContent(effectiveUser, a.getAuthorUserId()))
                .map(PostAnswerEntity::getId)
                .collect(Collectors.toSet());
        Set<UUID> deletedAnswers = answersPage.getContent().stream()
                .filter(PostAnswerEntity::isDeleted)
                .map(PostAnswerEntity::getId)
                .collect(Collectors.toSet());
        Map<UUID, List<PostCommentResponse>> commentsByAnswerId = answerIds.isEmpty()
                ? Map.of()
                : answerCommentEntities.stream()
                        .map(c -> mapComment(c, effectiveUser, attachmentsByCommentId.getOrDefault(c.getId(), List.of()),
                                answersHiddenFromUser.contains(c.getAnswerId()), deletedAnswers.contains(c.getAnswerId())))
                        .collect(Collectors.groupingBy(PostCommentResponse::answerId));

        int postVote = threadVoteService.getPostVote(postId, effectiveUser.userId());
        Map<UUID, Integer> answerVotes = threadVoteService.getAnswerVotes(effectiveUser.userId(), answerIds);

        List<ThreadAnswerResponse> answers = answersPage.getContent().stream()
                .map(a -> mapAnswer(a, commentsByAnswerId.getOrDefault(a.getId(), List.of()),
                        attachmentsByAnswerId.getOrDefault(a.getId(), List.of()),
                        effectiveUser, answerVotes.getOrDefault(a.getId(), 0)))
                .map(ThreadAnswerResponse::of)
                .toList();

        // A read that does not count writes nothing, so it never waits for the row lock
        // that votes, accept and moderation take on the post.
        int views = trackView && viewCounter.shouldCount(postId, effectiveUser.userId(), post.getAuthorUserId())
                ? postJpaRepository.incrementAndGetViewsCount(postId)
                : post.getViewsCount();

        return new PostDetailResponse(
                post.getId(),
                post.getCohortId(),
                post.getForumId(),
                post.getAuthorUserId(),
                new PostAuthorResponse(post.getAuthorUserId()),
                post.getPostType(),
                post.getChallengeId(),
                post.getTitle(),
                post.isDeleted() ? null : post.getContentMarkdown(),
                post.getStatus(),
                post.getCanonicalPostId(),
                findCanonicalPost(post.getCanonicalPostId()),
                post.getScore(),
                post.getUpvotesCount(),
                post.getDownvotesCount(),
                postVote,
                post.getAnswersCount(),
                views,
                post.isFeatured(),
                post.isTeacherValidated(),
                post.isDeleted(),
                post.getCreatedAt(),
                post.getUpdatedAt(),
                tags,
                attachments,
                postComments,
                answers,
                answersPage.getNumber(),
                answersPage.getSize(),
                answersPage.getTotalElements(),
                answersPage.getTotalPages(),
                supplementalDataService.findAgentNotes(post, effectiveUser),
                editWindow.editableUntil(post.getCreatedAt()),
                postJpaRepository.findForumArchived(post.getId()).orElse(false),
                post.isDeleted() ? null : post.getContentFormat()
        );
    }

    private UserIdentity resolveEffectiveUser(PostEntity post, UserIdentity user) {
        if (user.bypassesCohortMembership()) {
            cohortPermissionService.requireOwnOrganization(post.getCohortId(), user);
            return user;
        }
        CommunityRole role = cohortPermissionService.resolveRole(post.getCohortId(), user);
        if (!role.hasAccess()) {
            throw CommunityException.notFound("Publicacion no encontrada o no visible");
        }
        return user.withRole(role.name());
    }

    private boolean canViewHiddenContent(UserIdentity user, UUID authorUserId) {
        return user != null && (postVisibilityService.seesHiddenContent(user)
                || (user.userId() != null && user.userId().equals(authorUserId)));
    }

    // A deleted answer takes its comments down for everyone, their author included.
    private PostCommentResponse mapComment(PostCommentEntity entity, UserIdentity user,
                                           List<PostAttachmentResponse> attachments,
                                           boolean answerHiddenFromUser, boolean answerDeleted) {
        boolean canViewHidden = canViewHiddenContent(user, entity.getAuthorUserId());
        boolean hidden = entity.isHidden() || answerHiddenFromUser;
        boolean isHiddenFromUser = answerDeleted || hidden && !canViewHidden;
        boolean withheld = entity.isDeleted() || isHiddenFromUser;
        String contentText = withheld ? null : entity.getContentText();
        List<PostAttachmentResponse> visibleAttachments = (entity.isDeleted() || isHiddenFromUser)
                ? List.of()
                : attachments;
        return new PostCommentResponse(
                entity.getId(),
                entity.getCohortId(),
                entity.getPostId(),
                entity.getAnswerId(),
                entity.getAuthorUserId(),
                new PostAuthorResponse(entity.getAuthorUserId()),
                contentText,
                entity.isHidden() || isHiddenFromUser,
                entity.isDeleted(),
                entity.getCreatedAt(),
                visibleAttachments,
                editWindow.editableUntil(entity.getCreatedAt()),
                withheld ? null : entity.getContentFormat()
        );
    }

    private PostAnswerResponse mapAnswer(PostAnswerEntity a, List<PostCommentResponse> comments,
                                         List<PostAttachmentResponse> attachments,
                                         UserIdentity user, int myVote) {
        boolean canViewHidden = canViewHiddenContent(user, a.getAuthorUserId());
        boolean isHiddenFromUser = a.isHidden() && !canViewHidden;
        boolean withheld = a.isDeleted() || isHiddenFromUser;
        String contentMarkdown = withheld ? null : a.getContentMarkdown();
        List<PostAttachmentResponse> visibleAttachments = (a.isDeleted() || isHiddenFromUser)
                ? List.of()
                : attachments;
        return new PostAnswerResponse(
                a.getId(),
                a.getPostId(),
                a.getAuthorUserId(),
                contentMarkdown,
                a.getScore(),
                a.getUpvotesCount(),
                a.getDownvotesCount(),
                myVote,
                a.isAccepted(),
                a.isTeacherValidated(),
                a.isHidden(),
                a.isDeleted(),
                a.getCreatedAt(),
                a.getUpdatedAt(),
                comments,
                visibleAttachments,
                editWindow.editableUntil(a.getCreatedAt()),
                withheld ? null : a.getContentFormat()
        );
    }

    /**
     * Looks up the original question a duplicate points to. A deleted or
     * hidden original is not exposed, so its title does not leak.
     *
     * @param canonicalPostId original question identifier, or null
     * @return id and title of the original, or null when there is nothing to show
     */
    private CanonicalPostResponse findCanonicalPost(final UUID canonicalPostId) {
        if (canonicalPostId == null) {
            return null;
        }
        return postJpaRepository.findById(canonicalPostId)
                .filter(canonical -> !canonical.isDeleted() && !"HIDDEN".equals(canonical.getStatus()))
                .map(canonical -> new CanonicalPostResponse(canonical.getId(), canonical.getTitle()))
                .orElse(null);
    }
}
