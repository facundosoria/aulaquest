package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentMention;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteTrigger;
import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteRequestService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.forums.domain.TagNormalizer;
import ar.edu.utn.frc.tup.p4.community.forums.services.TagService;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityActivityPublisher;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventTarget;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentVersion;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuditEntry;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ContentRevisionService;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ModerationAuditService;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostDetailResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdatePostRequest;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Domain service managing post edits, moderation audit logs, and soft deletion.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class PostEditService {

    /** Default answers page size when re-fetching updated post thread. */
    public static final int DEFAULT_ANSWERS_PAGE_SIZE = 50;

    /** Error message when a requested post is missing or deleted. */
    private static final String NOT_FOUND_MSG = "Publicacion no encontrada";

    /** Lifecycle notification publisher. */
    private final CommunityActivityPublisher notifications;

    /** Post JPA repository for entity lookups and state persistence. */
    private final PostJpaRepository postJpaRepository;

    /** Cohort permissions service. */
    private final CohortPermissionService cohortPermissionService;

    /** Tag management service. */
    private final TagService tagService;

    /** Post query service for thread detail assembly. */
    private final PostService postService;

    /** Moderation audit logging service. */
    private final ModerationAuditService moderationAuditService;

    /** Version history of edited content. */
    private final ContentRevisionService contentRevisionService;

    /** Requests an agent note when an edit adds {@code @agente} (D19). */
    private final AgentNoteRequestService agentNoteRequestService;

    /** Time an author has to edit their own post. */
    private final EditWindow editWindow;

    /** Starts the write transaction once the cohort role has been resolved. */
    private final TransactionTemplate transaction;

    /** Read rules of the thread, checked again once the post is locked. */
    private final PostVisibilityService visibility;

    /**
     * Constructs PostEditService with required domain collaborators.
     *
     * @param pPostJpaRepo post repository
     * @param pPermissionService cohort permissions service
     * @param pTagService tag service
     * @param pPostService post service
     * @param pModerationAuditService moderation audit service
     * @param pContentRevisionService version history service
     * @param pAgentNoteRequestService agent note requests on mentions
     * @param pEditWindow time an author has to edit their own post
     * @param pNotifications lifecycle notification publisher
     * @param pTransactionManager shared database transaction manager
     * @param pVisibility read rules of the thread
     */
    public PostEditService(final PostJpaRepository pPostJpaRepo,
                           final CohortPermissionService pPermissionService,
                           final TagService pTagService,
                           final PostService pPostService,
                           final ModerationAuditService pModerationAuditService,
                           final ContentRevisionService pContentRevisionService,
                           final AgentNoteRequestService pAgentNoteRequestService,
                           final EditWindow pEditWindow,
                           final CommunityActivityPublisher pNotifications,
                           final PlatformTransactionManager pTransactionManager,
                           final PostVisibilityService pVisibility) {
        this.notifications = pNotifications;
        this.postJpaRepository = pPostJpaRepo;
        this.cohortPermissionService = pPermissionService;
        this.tagService = pTagService;
        this.postService = pPostService;
        this.moderationAuditService = pModerationAuditService;
        this.contentRevisionService = pContentRevisionService;
        this.agentNoteRequestService = pAgentNoteRequestService;
        this.editWindow = pEditWindow;
        this.transaction = new TransactionTemplate(pTransactionManager);
        this.visibility = pVisibility;
    }

    /**
     * Partially updates a post title, tags or content per role permissions with custom answer pagination.
     * The cohort role is a call to tpi-course, so it is resolved before the write transaction opens, and the
     * updated thread is read after it commits: neither holds a connection while a remote service answers.
     * The state the permissions depend on is checked again inside the transaction.
     *
     * @param postId unique identifier of the post
     * @param request partial update request
     * @param user authenticated user identity
     * @param page answers page index
     * @param size answers page size
     * @return updated post thread detail
     */
    public PostDetailResponse updatePost(final UUID postId,
                                         final UpdatePostRequest request,
                                         final UserIdentity user,
                                         final int page,
                                         final int size) {
        final PostEntity snapshot = getActivePost(postId);
        // Whoever cannot open the thread gets a 404 before any permission check, so a hidden post looks missing.
        postService.requireThreadAccess(postId, user);
        cohortPermissionService.checkCommunityNotReadOnly(snapshot.getCohortId());

        final CommunityRole role = requireAccess(snapshot.getCohortId(), user);

        final boolean snapshotAuthor = isAuthor(user, snapshot);
        validateEditPermissions(snapshot, request, role, snapshotAuthor);
        if (snapshotAuthor) {
            editWindow.requireOpen(snapshot.getCreatedAt());
        }
        requireNotBlank(request);

        transaction.executeWithoutResult(ignored -> storeUpdate(postId, snapshot.getCohortId(), request, user, role));

        return postService.getPostThread(postId, page, size, user, false);
    }

    /**
     * Partially updates a post title, tags or content per role permissions with default answer pagination.
     *
     * @param postId unique identifier of the post
     * @param request partial update request
     * @param user authenticated user identity
     * @return updated post thread detail
     */
    public PostDetailResponse updatePost(final UUID postId,
                                         final UpdatePostRequest request,
                                         final UserIdentity user) {
        return updatePost(postId, request, user, 0, DEFAULT_ANSWERS_PAGE_SIZE);
    }

    private void storeUpdate(final UUID postId, final UUID cohortId, final UpdatePostRequest request,
                             final UserIdentity user, final CommunityRole role) {
        final PostEntity post = postJpaRepository.findByIdForUpdate(postId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_MSG));
        CohortPermissionService.requireSameCohort(cohortId, post.getCohortId());
        requireStillVisible(post, user, role);
        cohortPermissionService.checkCommunityNotReadOnly(cohortId);
        requireForumNotArchived(postId);
        final boolean isAuthor = isAuthor(user, post);
        validateEditPermissions(post, request, role, isAuthor);
        if (isAuthor) {
            editWindow.requireOpen(post.getCreatedAt());
        }

        final PostSnapshot snapshot = captureSnapshot(post, request, postId);
        applyPostUpdates(post, request, postId);

        post.setUpdatedAt(Instant.now());
        postJpaRepository.save(post);
        agentNoteRequestService.onEditedMessage(new AgentMention(post.getCohortId(), post.getId(),
                post.getPostType(), post.getStatus(), post.getTitle(), AgentNoteTrigger.POST, post.getId(),
                null, null, post.getContentMarkdown(), null, post.getContentFormat()),
                snapshot.content(), snapshot.contentFormat(), user, role);

        recordRevision(post, request, user, snapshot);
        if (!isAuthor) {
            auditPostEdits(post, request, user, role, snapshot);
            notifications.contentEdited(new CommunityEventTarget(post.getCohortId(), CommunityEventTargetType.POST,
                    post.getId(), post.getAuthorUserId(), null), changedFields(post, request, snapshot), user.userId());
        }
    }

    /**
     * Soft deletes a post, keeping its answers, and releases its tags' usage.
     * The cohort role is a call to tpi-course, so it is resolved before the write transaction opens and the
     * post is locked; the state the permissions depend on is checked again once it is locked.
     *
     * @param postId unique identifier of the post
     * @param user authenticated user identity
     */
    public void deletePost(final UUID postId, final UserIdentity user) {
        final PostEntity snapshot = getActivePost(postId);
        // Same rule as editing: a post the caller cannot open looks missing, its author included.
        postService.requireThreadAccess(postId, user);
        cohortPermissionService.checkCommunityNotReadOnly(snapshot.getCohortId());

        final CommunityRole role = requireAccess(snapshot.getCohortId(), user);
        requireMayDelete(role, user, snapshot);

        transaction.executeWithoutResult(ignored -> storeDeletion(postId, snapshot.getCohortId(), user, role));
    }

    private void storeDeletion(final UUID postId, final UUID cohortId, final UserIdentity user,
                               final CommunityRole role) {
        // Locked so two concurrent deletes cannot release the same tags twice.
        final PostEntity post = postJpaRepository.findByIdForUpdate(postId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_MSG));
        CohortPermissionService.requireSameCohort(cohortId, post.getCohortId());
        requireStillVisible(post, user, role);
        cohortPermissionService.checkCommunityNotReadOnly(cohortId);
        requireForumNotArchived(postId);
        requireMayDelete(role, user, post);

        post.setDeleted(true);
        post.setUpdatedAt(Instant.now());
        postJpaRepository.save(post);
        // A hidden post already stopped counting when moderation hid it.
        if (!PostVisibilityService.STATUS_HIDDEN.equals(post.getStatus())) {
            tagService.releasePostTags(postId);
        }
    }

    // Moderation may hide the post after the checks: who cannot see hidden posts gets the 404 then too.
    private void requireStillVisible(final PostEntity post, final UserIdentity user, final CommunityRole role) {
        final UserIdentity effectiveUser = user.bypassesCohortMembership() ? user : user.withRole(role.name());
        if (visibility.hidesFrom(post, effectiveUser)) {
            throw CommunityException.notFound(NOT_FOUND_MSG);
        }
    }

    private CommunityRole requireAccess(final UUID cohortId, final UserIdentity user) {
        final CommunityRole role = cohortPermissionService.resolveRole(cohortId, user);
        if (!role.hasAccess()) {
            throw CommunityException.accessDenied("No tienes acceso a esta comunidad");
        }
        return role;
    }

    private static boolean isAuthor(final UserIdentity user, final PostEntity post) {
        return user.userId() != null && user.userId().equals(post.getAuthorUserId());
    }

    private static void requireMayDelete(final CommunityRole role, final UserIdentity user, final PostEntity post) {
        if (!isAuthor(user, post) && !role.canDeleteThirdPartyContent()) {
            throw CommunityException.accessDenied("No tienes permisos para eliminar esta publicacion");
        }
    }

    private static void requireNotBlank(final UpdatePostRequest request) {
        if (request.contentFormat() != null && request.contentMarkdown() == null) {
            throw CommunityException.validationFailed("content_format requires content_markdown");
        }
        if (request.contentMarkdown() != null && request.contentMarkdown().isBlank()) {
            throw CommunityException.validationFailed("content_markdown must not be blank");
        }
        if (request.title() != null && request.title().isBlank()) {
            throw CommunityException.validationFailed("title must not be blank");
        }
    }

    private PostEntity getActivePost(final UUID postId) {
        final PostEntity post = postJpaRepository.findById(postId)
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_MSG));
        if (post.isDeleted()) {
            throw CommunityException.notFound(NOT_FOUND_MSG);
        }
        return post;
    }

    private void validateEditPermissions(final PostEntity post,
                                         final UpdatePostRequest request,
                                         final CommunityRole role,
                                         final boolean isAuthor) {
        if ("LOCKED".equalsIgnoreCase(post.getStatus()) && !role.isStaffOrAdmin()) {
            throw CommunityException.conflict("La publicacion esta bloqueada y no puede ser modificada");
        }

        if (request.contentMarkdown() != null && !isAuthor && !role.canEditThirdPartyContent()) {
            throw CommunityException.accessDenied(
                    "No tienes permisos para modificar el contenido de esta publicacion");
        }

        final boolean requiresTitleOrTagsEdit = request.title() != null || request.tags() != null;
        if (requiresTitleOrTagsEdit && !isAuthor && !role.canEditThirdPartyTitlesAndTags()) {
            final String msg = request.title() != null
                    ? "No tienes permisos para modificar el titulo de esta publicacion"
                    : "No tienes permisos para modificar las etiquetas de esta publicacion";
            throw CommunityException.accessDenied(msg);
        }

        if (!isAuthor && (request.reason() == null || request.reason().isBlank())) {
            throw CommunityException.validationFailed("reason es obligatorio para editar contenido ajeno");
        }
    }

    private PostSnapshot captureSnapshot(final PostEntity post,
                                         final UpdatePostRequest request,
                                         final UUID postId) {
        final List<String> currentTags = request.tags() != null
                ? tagService.findPostTags(postId)
                : List.of();
        return new PostSnapshot(post.getTitle(), post.getContentMarkdown(), post.getContentFormat(), currentTags);
    }

    // Keeps the title and body the post had before an edit that changes either one.
    private void recordRevision(final PostEntity post,
                                final UpdatePostRequest request,
                                final UserIdentity user,
                                final PostSnapshot snapshot) {
        final boolean titleChanged = request.title() != null && !request.title().equals(snapshot.title());
        final boolean contentChanged = request.contentMarkdown() != null
                && (!request.contentMarkdown().equals(snapshot.content())
                || request.contentFormat() != null && !request.contentFormat().equals(snapshot.contentFormat()));
        if (titleChanged || contentChanged) {
            contentRevisionService.record(post.getCohortId(), ReportTargetType.POST, post.getId(),
                    user.userId(),
                    new ContentVersion(snapshot.title(), snapshot.content(), snapshot.contentFormat()));
        }
    }

    private void auditPostEdits(final PostEntity post,
                                final UpdatePostRequest request,
                                final UserIdentity user,
                                final CommunityRole role,
                                final PostSnapshot snapshot) {
        if (request.title() != null && !request.title().equals(snapshot.title())) {
            moderationAuditService.recordAudit(new ModerationAuditEntry(
                    post.getCohortId(),
                    user,
                    role,
                    ModerationAuditLogEntity.ACTION_EDIT_TITLE,
                    "POST",
                    post.getId(),
                    request.reason(),
                    snapshot.title(),
                    request.title()
            ));
        }

        if (request.contentMarkdown() != null && !request.contentMarkdown().equals(snapshot.content())) {
            moderationAuditService.recordAudit(new ModerationAuditEntry(
                    post.getCohortId(),
                    user,
                    role,
                    ModerationAuditLogEntity.ACTION_EDIT_BODY,
                    "POST",
                    post.getId(),
                    request.reason(),
                    snapshot.content(),
                    request.contentMarkdown()
            ));
        }

        if (request.tags() != null) {
            final List<String> newNormalizedTags = request.tags().stream()
                    .map(TagNormalizer::normalize)
                    .distinct()
                    .sorted()
                    .toList();
            if (!newNormalizedTags.equals(snapshot.tags())) {
                moderationAuditService.recordAudit(new ModerationAuditEntry(
                        post.getCohortId(),
                        user,
                        role,
                        ModerationAuditLogEntity.ACTION_EDIT_TAGS,
                        "POST",
                        post.getId(),
                        request.reason(),
                        snapshot.tags(),
                        newNormalizedTags
                ));
            }
        }
    }

    private static List<String> changedFields(final PostEntity post, final UpdatePostRequest request,
                                               final PostSnapshot snapshot) {
        final List<String> fields = new ArrayList<>();
        if (!post.getTitle().equals(snapshot.title())) {
            fields.add("title");
        }
        if (!post.getContentMarkdown().equals(snapshot.content())
                || !post.getContentFormat().equals(snapshot.contentFormat())) {
            fields.add("body");
        }
        if (request.tags() != null && !request.tags().stream().map(TagNormalizer::normalize)
                .distinct().sorted().toList().equals(snapshot.tags().stream().sorted().toList())) {
            fields.add("tags");
        }
        return fields;
    }

    private void applyPostUpdates(final PostEntity post,
                                  final UpdatePostRequest request,
                                  final UUID postId) {
        if (request.contentMarkdown() != null) {
            post.setContentMarkdown(request.contentMarkdown());
        }

        if (request.contentFormat() != null) {
            post.setContentFormat(request.contentFormat());
        }

        if (request.title() != null) {
            post.setTitle(request.title());
        }

        if (request.tags() != null) {
            tagService.updatePostTags(postId, request.tags());
        }
    }

    private record PostSnapshot(String title, String content, String contentFormat, List<String> tags) {
    }

    private void requireForumNotArchived(final UUID postId) {
        if (postJpaRepository.lockForumArchived(postId).orElse(false)) {
            throw CommunityException.forumArchived();
        }
    }
}
