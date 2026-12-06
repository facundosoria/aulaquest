package ar.edu.utn.frc.tup.p4.community.attachments.services;

import ar.edu.utn.frc.tup.p4.community.attachments.dtos.DownloadUrlResponseDto;
import ar.edu.utn.frc.tup.p4.community.attachments.entities.AttachmentEntity;
import ar.edu.utn.frc.tup.p4.community.attachments.repositories.AttachmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostVisibilityService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.storage.AttachmentPreviewUrls;
import ar.edu.utn.frc.tup.p4.community.storage.PresignedUrlDto;
import ar.edu.utn.frc.tup.p4.community.storage.StoragePort;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Servicio de negocio para operaciones sobre adjuntos de la comunidad.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class AttachmentService {

    /** Logger del servicio. */
    private static final Logger LOG = LoggerFactory.getLogger(AttachmentService.class);

    /** Mensaje cuando el adjunto no existe o el usuario no puede verlo. */
    private static final String NOT_VISIBLE = "Adjunto no encontrado o no visible";

    /** Repositorio de adjuntos. */
    private final AttachmentJpaRepository attachmentRepository;

    /** Repositorio de publicaciones. */
    private final PostJpaRepository postRepository;

    /** Repositorio de respuestas. */
    private final PostAnswerJpaRepository answerRepository;

    /** Repositorio de comentarios. */
    private final PostCommentJpaRepository commentRepository;

    /** Repositorio de comunidades de cohorte. */
    private final CohortCommunityJpaRepository cohortRepository;

    /** Servicio de visibilidad de publicaciones. */
    private final PostVisibilityService postVisibilityService;

    /** Resolutor de permisos efectivos de cohorte (matriz D8). */
    private final CohortPermissionService cohortPermissionService;

    /** Puerto de almacenamiento Garage S3. */
    private final StoragePort storagePort;

    /** Abre la transaccion de escritura una vez resueltos el rol y la visibilidad. */
    private final TransactionTemplate transaction;

    /**
     * Constructor con inyeccion de dependencias completa.
     *
     * @param pAttachmentRepo repositorio de adjuntos
     * @param pPostRepo repositorio de publicaciones
     * @param pAnswerRepo repositorio de respuestas
     * @param pCommentRepo repositorio de comentarios
     * @param pCohortRepo repositorio de comunidades de cohorte
     * @param pPostVisibilityService servicio de visibilidad de publicaciones
     * @param pPermissionService resolutor de permisos de cohorte
     * @param pStoragePort puerto de almacenamiento de archivos
     * @param pTransactionManager administrador de transacciones compartido
     */
    @Autowired
    public AttachmentService(AttachmentJpaRepository pAttachmentRepo,
                             PostJpaRepository pPostRepo,
                             PostAnswerJpaRepository pAnswerRepo,
                             PostCommentJpaRepository pCommentRepo,
                             CohortCommunityJpaRepository pCohortRepo,
                             PostVisibilityService pPostVisibilityService,
                             CohortPermissionService pPermissionService,
                             StoragePort pStoragePort,
                             PlatformTransactionManager pTransactionManager) {
        this.attachmentRepository = pAttachmentRepo;
        this.postRepository = pPostRepo;
        this.answerRepository = pAnswerRepo;
        this.commentRepository = pCommentRepo;
        this.cohortRepository = pCohortRepo;
        this.postVisibilityService = pPostVisibilityService;
        this.cohortPermissionService = pPermissionService;
        this.storagePort = pStoragePort;
        this.transaction = new TransactionTemplate(pTransactionManager);
    }

    /**
     * Constructor de conveniencia para pruebas existentes de publicaciones.
     *
     * @param pAttachmentRepo repositorio de adjuntos
     * @param pPostRepo repositorio de publicaciones
     * @param pCohortRepo repositorio de comunidades de cohorte
     * @param pPostVisibilityService servicio de visibilidad de publicaciones
     * @param pPermissionService resolutor de permisos de cohorte
     * @param pStoragePort puerto de almacenamiento de archivos
     * @param pTransactionManager administrador de transacciones compartido
     */
    public AttachmentService(AttachmentJpaRepository pAttachmentRepo,
                             PostJpaRepository pPostRepo,
                             CohortCommunityJpaRepository pCohortRepo,
                             PostVisibilityService pPostVisibilityService,
                             CohortPermissionService pPermissionService,
                             StoragePort pStoragePort,
                             PlatformTransactionManager pTransactionManager) {
        this(pAttachmentRepo, pPostRepo, null, null, pCohortRepo, pPostVisibilityService,
                pPermissionService, pStoragePort, pTransactionManager);
    }

    /**
     * Genera una URL prefirmada de descarga valida por 1 hora.
     * Operacion de solo lectura sin transaccion de base de datos para no
     * retener conexiones durante la llamada remota y la firma S3.
     *
     * @param attachmentId identificador del adjunto
     * @param user identidad del usuario solicitante
     * @return DTO con la URL de descarga y fecha de expiracion
     */
    public DownloadUrlResponseDto getDownloadUrl(UUID attachmentId, UserIdentity user) {
        AttachmentEntity attachment = attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> CommunityException.notFound("Adjunto no encontrado"));

        PostEntity post = postRepository.findById(attachment.getPostId())
                .orElseThrow(() -> CommunityException.notFound("Publicacion no encontrada"));

        UserIdentity effectiveUser = resolveEffectiveUser(post, user);
        if (!postVisibilityService.canViewPost(post, effectiveUser)) {
            throw CommunityException.notFound("Adjunto no encontrado o no visible");
        }
        requireVisibleTarget(attachment, effectiveUser);

        PresignedUrlDto presigned = storagePort.presignGet(
                attachment.getS3ObjectKey(), AttachmentPreviewUrls.URL_TTL, attachment.getFilename());
        return new DownloadUrlResponseDto(presigned.url(), presigned.expiresAt());
    }

    /**
     * Elimina el registro del adjunto y despues su archivo del almacenamiento.
     * El rol y la visibilidad son llamadas remotas (tpi-course, roadmap) y el borrado en S3 tambien:
     * los dos van fuera de la transaccion, que solo toca la base y vuelve a validar lo que pudo
     * cambiar mientras tanto. Si el borrado en S3 falla, el registro ya no existe y solo se loguea.
     *
     * @param attachmentId identificador del adjunto a borrar
     * @param user identidad del usuario que solicita el borrado
     */
    public void deleteAttachment(UUID attachmentId, UserIdentity user) {
        AttachmentEntity snapshot = findAttachment(attachmentId);
        PostEntity post = findPost(snapshot.getPostId());

        UserIdentity effectiveUser = resolveEffectiveUser(post, user);
        if (!postVisibilityService.canViewPost(post, effectiveUser)) {
            throw CommunityException.notFound(NOT_VISIBLE);
        }
        requireVisibleTarget(snapshot, effectiveUser);
        requireAuthor(user, snapshot, post);
        requireUnmoderatedTarget(snapshot);
        // D5: Comunidad en solo lectura responde 409
        requireWritable(post.getCohortId());

        String objectKey = transaction.execute(
                ignored -> removeRecord(attachmentId, post.getCohortId(), user, effectiveUser));
        deleteObject(objectKey);
    }

    private String removeRecord(UUID attachmentId, UUID cohortId, UserIdentity user, UserIdentity effectiveUser) {
        AttachmentEntity attachment = findAttachment(attachmentId);
        PostEntity post = findPost(attachment.getPostId());
        CohortPermissionService.requireSameCohort(cohortId, post.getCohortId());
        if (post.isDeleted() || postVisibilityService.hidesFrom(post, effectiveUser)) {
            throw CommunityException.notFound(NOT_VISIBLE);
        }
        requireVisibleTarget(attachment, effectiveUser);
        requireAuthor(user, attachment, post);
        requireUnmoderatedTarget(attachment);
        requireWritable(cohortId);
        requireForumNotArchived(post.getId());

        attachmentRepository.delete(attachment);
        return attachment.getS3ObjectKey();
    }

    private void deleteObject(String objectKey) {
        try {
            storagePort.delete(objectKey);
        } catch (Exception ex) {
            LOG.error("Fallo al eliminar objeto S3 {} tras commit de base de datos", objectKey, ex);
        }
    }

    private AttachmentEntity findAttachment(UUID attachmentId) {
        return attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> CommunityException.notFound("Adjunto no encontrado"));
    }

    private PostEntity findPost(UUID postId) {
        return postRepository.findById(postId)
                .orElseThrow(() -> CommunityException.notFound("Publicacion no encontrada"));
    }

    private void requireVisibleTarget(AttachmentEntity attachment, UserIdentity effectiveUser) {
        if (attachment.getAnswerId() != null && answerRepository != null) {
            PostAnswerEntity answer = answerRepository.findById(attachment.getAnswerId())
                    .orElseThrow(() -> CommunityException.notFound(NOT_VISIBLE));
            if (answer.isDeleted() || (answer.isHidden()
                    && !postVisibilityService.canViewHiddenContent(effectiveUser, answer.getAuthorUserId()))) {
                throw CommunityException.notFound(NOT_VISIBLE);
            }
        }
        if (attachment.getCommentId() != null && commentRepository != null) {
            requireVisibleComment(attachment.getCommentId(), effectiveUser);
        }
    }

    private void requireVisibleComment(UUID commentId, UserIdentity effectiveUser) {
        PostCommentEntity comment = commentRepository.findById(commentId)
                .orElseThrow(() -> CommunityException.notFound(NOT_VISIBLE));
        boolean seesOwnComment = postVisibilityService.canViewHiddenContent(effectiveUser, comment.getAuthorUserId());
        if (comment.isDeleted() || (comment.isHidden() && !seesOwnComment)
                || (!seesOwnComment && isUnderAnswerHiddenFrom(comment, effectiveUser))
                || isUnderDeletedAnswer(comment)) {
            throw CommunityException.notFound(NOT_VISIBLE);
        }
    }

    // The file of a hidden answer or comment is evidence of what was moderated: its author cannot remove it (409).
    private void requireUnmoderatedTarget(AttachmentEntity attachment) {
        boolean hiddenAnswer = attachment.getAnswerId() != null && isHiddenAnswer(attachment.getAnswerId());
        boolean hiddenComment = attachment.getCommentId() != null && commentRepository != null
                && commentRepository.findById(attachment.getCommentId())
                        .filter(comment -> comment.isHidden()
                                || comment.getAnswerId() != null && isHiddenAnswer(comment.getAnswerId()))
                        .isPresent();
        if (hiddenAnswer || hiddenComment) {
            throw CommunityException.conflict("El contenido fue ocultado por moderacion y no puede modificarse");
        }
    }

    private boolean isHiddenAnswer(UUID answerId) {
        return answerRepository != null
                && answerRepository.findById(answerId).filter(PostAnswerEntity::isHidden).isPresent();
    }

    private boolean isUnderDeletedAnswer(PostCommentEntity comment) {
        return comment.getAnswerId() != null && answerRepository != null
                && answerRepository.findById(comment.getAnswerId()).filter(PostAnswerEntity::isDeleted).isPresent();
    }

    private boolean isUnderAnswerHiddenFrom(PostCommentEntity comment, UserIdentity effectiveUser) {
        return comment.getAnswerId() != null && answerRepository != null
                && answerRepository.findById(comment.getAnswerId()).filter(PostAnswerEntity::isHidden)
                        .filter(answer -> !postVisibilityService.canViewHiddenContent(effectiveUser,
                                answer.getAuthorUserId())).isPresent();
    }

    private void requireAuthor(UserIdentity user, AttachmentEntity attachment, PostEntity post) {
        if (user.userId() == null) {
            throw CommunityException.accessDenied("No tienes permisos para borrar este adjunto");
        }
        if (attachment.getAnswerId() != null) {
            requireAnswerAuthor(user, attachment);
            return;
        }
        if (attachment.getCommentId() != null) {
            requireCommentAuthor(user, attachment);
            return;
        }
        if (user.userId().equals(post.getAuthorUserId())
                || user.userId().equals(attachment.getUploadedByUserId())) {
            return;
        }
        throw CommunityException.accessDenied("No tienes permisos para borrar este adjunto");
    }

    private void requireAnswerAuthor(UserIdentity user, AttachmentEntity attachment) {
        if (answerRepository != null) {
            PostAnswerEntity answer = answerRepository.findById(attachment.getAnswerId())
                    .orElseThrow(() -> CommunityException.notFound(NOT_VISIBLE));
            if (user.userId().equals(answer.getAuthorUserId())
                    || user.userId().equals(attachment.getUploadedByUserId())) {
                return;
            }
        }
        throw CommunityException.accessDenied("Solo el autor de la respuesta puede borrar este adjunto");
    }

    private void requireCommentAuthor(UserIdentity user, AttachmentEntity attachment) {
        if (commentRepository != null) {
            PostCommentEntity comment = commentRepository.findById(attachment.getCommentId())
                    .orElseThrow(() -> CommunityException.notFound(NOT_VISIBLE));
            if (user.userId().equals(comment.getAuthorUserId())
                    || user.userId().equals(attachment.getUploadedByUserId())) {
                return;
            }
        }
        throw CommunityException.accessDenied("Solo el autor del comentario puede borrar este adjunto");
    }

    private void requireWritable(UUID cohortId) {
        boolean isReadOnly = cohortRepository.findByCohortId(cohortId)
                .map(CohortCommunityEntity::isReadOnly)
                .orElse(false);
        if (isReadOnly) {
            throw CommunityException.communityReadOnly("No se puede borrar en comunidad de solo lectura");
        }
    }

    private UserIdentity resolveEffectiveUser(PostEntity post, UserIdentity user) {
        if (user.bypassesCohortMembership()) {
            cohortPermissionService.requireOwnOrganization(post.getCohortId(), user);
            return user;
        }
        CommunityRole role = cohortPermissionService.resolveRole(post.getCohortId(), user);
        if (!role.hasAccess()) {
            throw CommunityException.notFound("Adjunto no encontrado o no visible");
        }
        return user.withRole(role.name());
    }

    private void requireForumNotArchived(final UUID postId) {
        if (postRepository.lockForumArchived(postId).orElse(false)) {
            throw CommunityException.forumArchived();
        }
    }
}
