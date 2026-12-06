package ar.edu.utn.frc.tup.p4.community.attachments.repositories;

import ar.edu.utn.frc.tup.p4.community.attachments.entities.AttachmentEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for attachment entities.
 */
@Repository
public interface AttachmentJpaRepository extends JpaRepository<AttachmentEntity, UUID> {

    /**
     * Finds an attachment by its unique identifier.
     *
     * @param id unique identifier of the attachment
     * @return an Optional containing the entity if present
     */
    @Override
    Optional<AttachmentEntity> findById(UUID id);

    /**
     * Finds all attachments linked to a specific post.
     *
     * @param postId unique identifier of the post
     * @return list of matching attachments
     */
    List<AttachmentEntity> findByPostId(UUID postId);

    /**
     * Finds attachments of a post that do not belong to an answer or comment.
     *
     * @param postId post identifier
     * @return list of post-level attachments
     */
    List<AttachmentEntity> findByPostIdAndAnswerIdIsNullAndCommentIdIsNull(UUID postId);

    /**
     * Finds attachments linked to an answer.
     *
     * @param answerId answer identifier
     * @return list of matching attachments
     */
    List<AttachmentEntity> findByAnswerId(UUID answerId);

    /**
     * Finds attachments linked to any of the specified answers.
     *
     * @param answerIds collection of answer identifiers
     * @return list of matching attachments
     */
    List<AttachmentEntity> findByAnswerIdIn(Collection<UUID> answerIds);

    /**
     * Finds attachments linked to a comment.
     *
     * @param commentId comment identifier
     * @return list of matching attachments
     */
    List<AttachmentEntity> findByCommentId(UUID commentId);

    /**
     * Finds attachments linked to any of the specified comments.
     *
     * @param commentIds collection of comment identifiers
     * @return list of matching attachments
     */
    List<AttachmentEntity> findByCommentIdIn(Collection<UUID> commentIds);

    /**
     * Counts the attachments linked to a post.
     *
     * @param postId unique identifier of the post
     * @return how many attachments the post has
     */
    long countByPostId(UUID postId);

    /**
     * Counts the attachments linked to an answer.
     *
     * @param answerId unique identifier of the answer
     * @return how many attachments the answer has
     */
    long countByAnswerId(UUID answerId);

    /**
     * Counts the attachments linked to a comment.
     *
     * @param commentId unique identifier of the comment
     * @return how many attachments the comment has
     */
    long countByCommentId(UUID commentId);
}
