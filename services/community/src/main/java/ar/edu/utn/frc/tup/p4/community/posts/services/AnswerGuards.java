package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateAnswerRequest;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.UUID;

/**
 * Validation guards and invariants for answer lifecycle operations.
 */
final class AnswerGuards {

    /** Error message when a requested answer is not found or deleted. */
    static final String NOT_FOUND_ANSWER = "Respuesta no encontrada";

    /** Error message when a requested post is not found or deleted. */
    static final String NOT_FOUND_POST = "Publicacion no encontrada";

    /** Error message when the post cannot be answered because it is deleted or hidden. */
    static final String NOT_AVAILABLE_POST = "Publicacion no encontrada o no disponible";

    /** Post status value representing a locked thread. */
    static final String STATUS_LOCKED = "LOCKED";

    /** Post type indicating a question. */
    static final String POST_TYPE_QUESTION = "QUESTION";

    private AnswerGuards() {
    }

    /**
     * Resolves and validates cohort access, ensuring caller is an active member.
     *
     * @param cohortPermissionService cohort permissions service
     * @param cohortId cohort identifier
     * @param user user identity
     * @return resolved community role
     */
    static CommunityRole requireAccess(final CohortPermissionService cohortPermissionService,
                                       final UUID cohortId,
                                       final UserIdentity user) {
        final CommunityRole role = cohortPermissionService.resolveRole(cohortId, user);
        if (!role.hasAccess()) {
            throw CommunityException.accessDenied("No tienes acceso a esta comunidad");
        }
        return role;
    }

    /**
     * Validates that the post is active and not deleted.
     *
     * @param postJpaRepository post JPA repository
     * @param postId post identifier
     * @return active post entity
     */
    static PostEntity getLivePost(final PostJpaRepository postJpaRepository, final UUID postId) {
        final PostEntity post = postJpaRepository.findById(postId)
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_POST));
        if (post.isDeleted()) {
            throw CommunityException.notFound(NOT_FOUND_POST);
        }
        return post;
    }

    /**
     * Validates that the answer is active and not deleted.
     *
     * @param answerRepository answer JPA repository
     * @param answerId answer identifier
     * @return active answer entity
     */
    static PostAnswerEntity getActiveAnswer(final PostAnswerJpaRepository answerRepository, final UUID answerId) {
        final PostAnswerEntity answer = answerRepository.findById(answerId)
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_ANSWER));
        if (answer.isDeleted()) {
            throw CommunityException.notFound(NOT_FOUND_ANSWER);
        }
        return answer;
    }

    /**
     * Asserts that the caller is either the author or has third-party delete rights.
     *
     * @param role cohort community role
     * @param user user identity
     * @param answer answer entity
     */
    static void requireMayDelete(final CommunityRole role, final UserIdentity user, final PostAnswerEntity answer) {
        final boolean isAuthor = user.userId() != null && user.userId().equals(answer.getAuthorUserId());
        if (!isAuthor && !role.canDeleteThirdPartyContent()) {
            throw CommunityException.accessDenied("No tienes permisos para eliminar esta respuesta");
        }
    }

    /**
     * Asserts that update content is not blank.
     *
     * @param request update answer payload
     */
    static void requireContent(final UpdateAnswerRequest request) {
        if (request.contentMarkdown().isBlank()) {
            throw CommunityException.validationFailed("content_markdown must not be blank");
        }
    }

    /**
     * Validates permissions and lock constraints for updating an answer.
     *
     * @param post parent post entity
     * @param role cohort community role
     * @param isAuthor whether caller is the author
     * @param request update payload
     */
    static void validateUpdateAnswerPermissions(final PostEntity post,
                                                final CommunityRole role,
                                                final boolean isAuthor,
                                                final UpdateAnswerRequest request) {
        if (STATUS_LOCKED.equalsIgnoreCase(post.getStatus()) && !role.isStaffOrAdmin()) {
            throw CommunityException.conflict("La publicacion esta bloqueada y no admite modificaciones");
        }

        if (!isAuthor && !role.canEditThirdPartyContent()) {
            throw CommunityException.accessDenied(
                    "No tienes permisos para modificar el contenido de esta respuesta");
        }

        if (!isAuthor && (request.reason() == null || request.reason().isBlank())) {
            throw CommunityException.validationFailed("reason es obligatorio para editar contenido ajeno");
        }
    }

    /**
     * Validates question post type and author identity for accepting an answer.
     *
     * @param post parent post entity
     * @param user caller user identity
     */
    static void requireQuestionAuthor(final PostEntity post, final UserIdentity user) {
        if (!POST_TYPE_QUESTION.equalsIgnoreCase(post.getPostType())) {
            throw CommunityException.conflict("Solo las preguntas admiten una respuesta aceptada");
        }

        if (user.userId() == null || !user.userId().equals(post.getAuthorUserId())) {
            throw CommunityException.accessDenied("Solo el autor de la pregunta puede aceptar una respuesta");
        }
    }

    /**
     * Asserts that the question author is not attempting to accept their own answer.
     *
     * @param answer answer entity
     * @param user caller user identity
     */
    static void requireNotOwnAnswer(final PostAnswerEntity answer, final UserIdentity user) {
        if (user.userId() != null && user.userId().equals(answer.getAuthorUserId())) {
            throw CommunityException.selfAcceptance("No es posible aceptar una respuesta propia");
        }
    }

    /**
     * Checks forum archive status and throws conflict if forum is archived.
     *
     * @param postJpaRepository post JPA repository
     * @param postId post identifier
     */
    static void requireForumNotArchived(final PostJpaRepository postJpaRepository, final UUID postId) {
        if (postJpaRepository.lockForumArchived(postId).orElse(false)) {
            throw CommunityException.forumArchived();
        }
    }
}
