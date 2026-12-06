package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.agentnotes.dtos.AgentNoteResponse;
import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteQueryService;
import ar.edu.utn.frc.tup.p4.community.attachments.entities.AttachmentEntity;
import ar.edu.utn.frc.tup.p4.community.attachments.repositories.AttachmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAttachmentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.TagJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.storage.AttachmentPreviewUrls;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Service for loading supplemental post metadata such as tags, attachments
 * and agent notes.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class PostSupplementalDataService {

    /** Tags JPA repository. */
    private final TagJpaRepository tagRepository;

    /** Attachments JPA repository. */
    private final AttachmentJpaRepository attachmentRepository;

    /** Agent notes of a thread, masked like the answers (D19). */
    private final AgentNoteQueryService agentNoteQueryService;

    /** Signs the preview URLs of images, text files and pdfs. */
    private final AttachmentPreviewUrls previewUrls;

    /**
     * Constructs PostSupplementalDataService with required repositories.
     *
     * @param pTagRepo tags repository
     * @param pAttachmentRepo attachments repository
     * @param pAgentNoteQueryService agent notes of a thread
     * @param pPreviewUrls attachment preview signer
     */
    public PostSupplementalDataService(final TagJpaRepository pTagRepo,
                                       final AttachmentJpaRepository pAttachmentRepo,
                                       final AgentNoteQueryService pAgentNoteQueryService,
                                       final AttachmentPreviewUrls pPreviewUrls) {
        this.tagRepository = pTagRepo;
        this.attachmentRepository = pAttachmentRepo;
        this.agentNoteQueryService = pAgentNoteQueryService;
        this.previewUrls = pPreviewUrls;
    }

    /**
     * Finds the agent notes of a thread, masked for the viewer.
     *
     * @param post thread the viewer may read
     * @param viewer viewer enriched with the effective cohort role
     * @return agent notes of the thread, oldest first
     */
    public List<AgentNoteResponse> findAgentNotes(final PostEntity post, final UserIdentity viewer) {
        return agentNoteQueryService.notesFor(post, viewer);
    }

    /**
     * Finds and maps tags associated with a post.
     *
     * @param postId post identifier
     * @return list of tag responses
     */
    public List<TagResponse> findTags(final UUID postId) {
        return tagRepository.findByPostId(postId).stream()
                .map(t -> new TagResponse(t.getId(), t.getName(), t.getNormalizedName(), t.getUsageCount()))
                .toList();
    }

    /**
     * Finds and maps attachments linked to a post, or empty list if deleted.
     *
     * @param postId post identifier
     * @param isDeleted whether post is soft-deleted
     * @return list of attachment responses
     */
    public List<PostAttachmentResponse> findAttachments(final UUID postId, final boolean isDeleted) {
        if (isDeleted) {
            return List.of();
        }
        List<AttachmentEntity> list = attachmentRepository.findByPostIdAndAnswerIdIsNullAndCommentIdIsNull(postId);
        if (list == null || list.isEmpty()) {
            list = attachmentRepository.findByPostId(postId).stream()
                    .filter(a -> a.getAnswerId() == null && a.getCommentId() == null)
                    .toList();
        }
        return list.stream()
                .map(this::mapAttachment)
                .toList();
    }

    /**
     * Finds and maps attachments for a collection of answers.
     *
     * @param answerIds collection of answer IDs
     * @return map of answer ID to its list of attachments
     */
    public Map<UUID, List<PostAttachmentResponse>> findAttachmentsForAnswers(final Collection<UUID> answerIds) {
        if (answerIds == null || answerIds.isEmpty()) {
            return Map.of();
        }
        return attachmentRepository.findByAnswerIdIn(answerIds).stream()
                .map(this::mapAttachment)
                .collect(Collectors.groupingBy(PostAttachmentResponse::answerId));
    }

    /**
     * Finds and maps attachments for a collection of comments.
     *
     * @param commentIds collection of comment IDs
     * @return map of comment ID to its list of attachments
     */
    public Map<UUID, List<PostAttachmentResponse>> findAttachmentsForComments(final Collection<UUID> commentIds) {
        if (commentIds == null || commentIds.isEmpty()) {
            return Map.of();
        }
        return attachmentRepository.findByCommentIdIn(commentIds).stream()
                .map(this::mapAttachment)
                .collect(Collectors.groupingBy(PostAttachmentResponse::commentId));
    }

    @SuppressWarnings("PMD.UnusedPrivateMethod")
    private PostAttachmentResponse mapAttachment(final AttachmentEntity a) {
        return new PostAttachmentResponse(
                a.getId(),
                a.getPostId(),
                a.getAnswerId(),
                a.getCommentId(),
                a.getFilename(),
                a.getFileSize(),
                a.getContentType(),
                a.getUploadedByUserId(),
                a.getCreatedAt(),
                previewUrls.imageOrText(a.getS3ObjectKey(), a.getFilename())
        );
    }
}
