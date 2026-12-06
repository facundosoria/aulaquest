package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentMention;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteTrigger;
import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteRequestService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.forums.services.TagService;
import ar.edu.utn.frc.tup.p4.community.posts.domain.ForumPostingContext;
import ar.edu.utn.frc.tup.p4.community.posts.domain.PostInsertCommand;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateQuestionRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.QuestionResponse;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.QuestionRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Authorizes post publication and atomically stores the post and tags. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class QuestionService {

    /** Post type indicating a challenge resolution. */
    private static final String TYPE_CHALLENGE_RESOLUTION = "CHALLENGE_RESOLUTION";

    /** Default post type for questions. */
    private static final String TYPE_QUESTION = "QUESTION";

    /** Existing forum lookup and post persistence. */
    private final QuestionRepository repository;

    /** Initial tag assignment joins the same write transaction. */
    private final TagService tags;

    /** Effective cohort role; under D8 every role but NONE can publish. */
    private final CohortPermissionService permissions;

    /** Validator for challenge resolution posts. */
    private final ChallengeResolutionValidator resolutionValidator;

    /** Starts the write transaction after remote authorization has finished. */
    private final TransactionTemplate transaction;

    /** Requests an agent note when the post mentions {@code @agente} (D19). */
    private final AgentNoteRequestService agentNotes;

    /**
     * Creates the publication service.
     * @param questions question persistence
     * @param tagService canonical tag assignment
     * @param cohortPermissions effective cohort role resolution
     * @param validator challenge resolution validator
     * @param manager shared database transaction manager
     * @param agentNoteRequests agent note requests on mentions
     */
    public QuestionService(final QuestionRepository questions, final TagService tagService,
            final CohortPermissionService cohortPermissions,
            final ChallengeResolutionValidator validator,
            final PlatformTransactionManager manager,
            final AgentNoteRequestService agentNoteRequests) {
        this.repository = questions;
        this.tags = tagService;
        this.permissions = cohortPermissions;
        this.resolutionValidator = validator;
        this.transaction = new TransactionTemplate(manager);
        this.agentNotes = agentNoteRequests;
    }

    /**
     * Creates a post in an authorized, writable, existing forum.
     * @param forumId target forum
     * @param request validated fields
     * @param caller gateway identity
     * @return committed post and canonical tags
     */
    public QuestionResponse create(final UUID forumId, final CreateQuestionRequest request,
            final GatewayPrincipal caller) {
        if (caller == null || !caller.isPerson() || caller.userId() == null) {
            throw CommunityException.accessDenied("A user identity is required");
        }
        final ForumPostingContext authorized = repository.findForum(forumId)
                .orElseThrow(() -> CommunityException.notFound("Forum not found"));
        // May call tpi-course, so it runs before the write transaction opens.
        final CommunityRole role = permissions.resolveRole(authorized.cohortId(),
                UserIdentity.from(caller));
        if (!role.hasAccess()) {
            throw CommunityException.accessDenied("Cohort membership is required to publish");
        }
        if (TYPE_CHALLENGE_RESOLUTION.equalsIgnoreCase(request.postType())) {
            resolutionValidator.validateResolutionPublication(
                    request.challengeId(), authorized.cohortId(), caller.userId(), caller.organizationId(), role);
        }
        return transaction.execute(ignored -> {
            final ForumPostingContext current = repository.lockForum(forumId)
                    .orElseThrow(() -> CommunityException.notFound("Forum not found"));
            if (current.readOnly()) {
                throw CommunityException.communityReadOnly("Cannot publish in a read-only community");
            }
            if (current.archived()) {
                throw CommunityException.forumArchived();
            }
            final UUID postId = UUID.randomUUID();
            final String postType = TYPE_CHALLENGE_RESOLUTION.equalsIgnoreCase(request.postType())
                    ? TYPE_CHALLENGE_RESOLUTION : TYPE_QUESTION;
            final UUID challengeId = TYPE_CHALLENGE_RESOLUTION.equals(postType)
                    ? request.challengeId() : null;
            repository.insert(new PostInsertCommand(postId, forumId, current.cohortId(),
                    caller.userId(), postType, challengeId, request.title(), request.contentMarkdown(),
                    role == null ? null : role.name(), request.contentFormat()));
            tags.assignToPost(postId, request.tags());
            agentNotes.onNewMessage(new AgentMention(current.cohortId(), postId, postType, null,
                    request.title(), AgentNoteTrigger.POST, postId, null, null,
                    request.contentMarkdown(), null, request.contentFormat()), UserIdentity.from(caller), role);
            return repository.created(postId);
        });
    }
}
