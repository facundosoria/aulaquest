package ar.edu.utn.frc.tup.p4.community.attachments.services;

import ar.edu.utn.frc.tup.p4.community.attachments.dtos.AttachmentResponse;
import ar.edu.utn.frc.tup.p4.community.attachments.dtos.RegisterAttachmentRequest;
import ar.edu.utn.frc.tup.p4.community.attachments.dtos.UploadUrlRequest;
import ar.edu.utn.frc.tup.p4.community.attachments.dtos.UploadUrlResponse;
import ar.edu.utn.frc.tup.p4.community.attachments.entities.AttachmentEntity;
import ar.edu.utn.frc.tup.p4.community.attachments.repositories.AttachmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.storage.AttachmentPreviewUrls;
import ar.edu.utn.frc.tup.p4.community.storage.PresignedUrlDto;
import ar.edu.utn.frc.tup.p4.community.storage.StoragePort;
import ar.edu.utn.frc.tup.p4.community.storage.StoredObject;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sube adjuntos en dos pasos (ARQUITECTURA.md, seccion 7): primero entrega una
 * URL firmada para que el navegador suba directo al almacenamiento, y despues
 * confirma, verifica el objeto y lo registra.
 * Solo el autor del contenido adjunta (publicacion, respuesta o comentario).
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.AvoidDuplicateLiterals"})
public class AttachmentUploadService {

    /** Tamano maximo de un adjunto: 5 MB. */
    static final long MAX_SIZE_BYTES = 5L * 1024 * 1024;

    /** Cantidad maxima de adjuntos por publicacion o respuesta. */
    static final long MAX_PER_POST = 10;

    /** Cantidad maxima de adjuntos por comentario. */
    static final long MAX_PER_COMMENT = 5;

    /** Extensiones admitidas, en minuscula y sin el punto. */
    private static final Set<String> EXTENSIONS =
            Set.of("java", "sql", "txt", "pdf", "json", "zip", "png", "jpg");

    /** Validez de la URL de subida. */
    private static final Duration UPLOAD_URL_TTL = Duration.ofMinutes(1);

    /** Tipo MIME de respaldo si el objeto no declara uno. */
    private static final String DEFAULT_CONTENT_TYPE = "application/octet-stream";

    /** Estado de una publicacion bloqueada. */
    private static final String STATUS_LOCKED = "LOCKED";

    /** Estado de una publicacion oculta por moderacion. */
    private static final String STATUS_HIDDEN = "HIDDEN";

    /** Mensaje de publicacion no encontrada. */
    private static final String POST_NOT_FOUND = "Publicacion no encontrada";

    /** Mensaje de respuesta no encontrada. */
    private static final String ANSWER_NOT_FOUND = "Respuesta no encontrada";

    /** Mensaje de comentario no encontrado. */
    private static final String COMMENT_NOT_FOUND = "Comentario no encontrado";

    /** Repositorio de publicaciones. */
    private final PostJpaRepository postRepository;

    /** Repositorio de respuestas. */
    private final PostAnswerJpaRepository answerRepository;

    /** Repositorio de comentarios. */
    private final PostCommentJpaRepository commentRepository;

    /** Permisos de cohorte, duenos de la regla de solo lectura. */
    private final CohortPermissionService permissionService;

    /** Repositorio de adjuntos. */
    private final AttachmentJpaRepository attachmentRepository;

    /** Puerto de almacenamiento. */
    private final StoragePort storagePort;

    /** Firma las URLs de preview del adjunto recien registrado. */
    private final AttachmentPreviewUrls previewUrls;

    /** Transaccion del registro final del adjunto. */
    private final TransactionTemplate transaction;

    /**
     * Construye el servicio con repositorios de respuestas y comentarios.
     * @param pPostRepository repositorio de publicaciones
     * @param pAnswerRepository repositorio de respuestas
     * @param pCommentRepository repositorio de comentarios
     * @param pPermissionService permisos de cohorte
     * @param pAttachmentRepository repositorio de adjuntos
     * @param pStoragePort puerto de almacenamiento
     * @param pTransactionManager administrador de transacciones compartido
     */
    @Autowired
    public AttachmentUploadService(final PostJpaRepository pPostRepository,
                                   final PostAnswerJpaRepository pAnswerRepository,
                                   final PostCommentJpaRepository pCommentRepository,
                                   final CohortPermissionService pPermissionService,
                                   final AttachmentJpaRepository pAttachmentRepository,
                                   final StoragePort pStoragePort,
                                   final PlatformTransactionManager pTransactionManager) {
        this.postRepository = pPostRepository;
        this.answerRepository = pAnswerRepository;
        this.commentRepository = pCommentRepository;
        this.permissionService = pPermissionService;
        this.attachmentRepository = pAttachmentRepository;
        this.storagePort = pStoragePort;
        this.previewUrls = new AttachmentPreviewUrls(pStoragePort);
        this.transaction = new TransactionTemplate(pTransactionManager);
    }

    /**
     * Constructor de conveniencia para pruebas existentes de publicaciones.
     * @param pPostRepository repositorio de publicaciones
     * @param pPermissionService permisos de cohorte
     * @param pAttachmentRepository repositorio de adjuntos
     * @param pStoragePort puerto de almacenamiento
     * @param pTransactionManager administrador de transacciones compartido
     */
    public AttachmentUploadService(final PostJpaRepository pPostRepository,
                                   final CohortPermissionService pPermissionService,
                                   final AttachmentJpaRepository pAttachmentRepository,
                                   final StoragePort pStoragePort,
                                   final PlatformTransactionManager pTransactionManager) {
        this(pPostRepository, null, null, pPermissionService, pAttachmentRepository, pStoragePort, pTransactionManager);
    }

    /**
     * Valida el pedido y entrega la URL firmada de subida para una publicacion.
     *
     * @param postId publicacion a la que se adjunta
     * @param request nombre, tipo y tamano del archivo
     * @param user persona que adjunta
     * @return URL firmada, tipo exacto y vencimiento
     */
    public UploadUrlResponse createUploadUrl(final UUID postId, final UploadUrlRequest request,
                                             final UserIdentity user) {
        final PostEntity post = requireAttachablePost(postId, user);
        requireAllowedExtension(request.filename());
        if (request.size() > MAX_SIZE_BYTES) {
            throw CommunityException.attachmentTooLarge("El adjunto supera los 5 MB");
        }
        requireRoomForAnother(postId);
        final UUID uploadId = UUID.randomUUID();
        final PresignedUrlDto presigned = storagePort.presignPut(
                pendingKey(post, uploadId), request.contentType(), request.size(), UPLOAD_URL_TTL);
        return new UploadUrlResponse(uploadId, presigned.url(), request.contentType(), presigned.expiresAt());
    }

    /**
     * Confirma la subida en una publicacion: verifica el objeto, lo promueve y guarda el registro.
     *
     * @param postId publicacion a la que se adjunta
     * @param request identificador de la subida y nombre del archivo
     * @param user persona que adjunta
     * @return el adjunto registrado
     */
    public AttachmentResponse register(final UUID postId, final RegisterAttachmentRequest request,
                                       final UserIdentity user) {
        final PostEntity post = requireAttachablePost(postId, user);
        requireAllowedExtension(request.filename());
        requireRoomForAnother(postId);
        final String pendingKey = pendingKey(post, request.uploadId());
        final StoredObject stored = storagePort.head(pendingKey).orElseThrow(() ->
                CommunityException.conflict("El archivo no se subio o la subida vencio"));
        if (stored.size() <= 0 || stored.size() > MAX_SIZE_BYTES) {
            storagePort.delete(pendingKey);
            throw CommunityException.attachmentTooLarge("El adjunto esta vacio o supera los 5 MB");
        }
        final String finalKey = "attachments/" + post.getCohortId() + "/" + postId + "/" + request.uploadId();
        storagePort.promote(pendingKey, finalKey);
        final String contentType = stored.contentType() == null ? DEFAULT_CONTENT_TYPE : stored.contentType();
        final AttachmentEntity record = new AttachmentEntity(UUID.randomUUID(), postId,
                request.filename(), stored.size(), contentType, finalKey, user.userId());
        try {
            return transaction.execute(ignored -> {
                // Holds the forum row until commit.
                requireForumNotArchived(postId);
                return toResponse(attachmentRepository.save(record));
            });
        } catch (CommunityException ex) {
            storagePort.delete(finalKey);
            throw ex;
        }
    }

    /**
     * Valida el pedido y entrega la URL firmada de subida para una respuesta.
     *
     * @param answerId respuesta a la que se adjunta
     * @param request nombre, tipo y tamano del archivo
     * @param user persona que adjunta
     * @return URL firmada, tipo exacto y vencimiento
     */
    public UploadUrlResponse createAnswerUploadUrl(final UUID answerId, final UploadUrlRequest request,
                                                  final UserIdentity user) {
        final PostAnswerEntity answer = findAnswer(answerId);
        final PostEntity post = requireVisiblePost(answer.getPostId(), user, ANSWER_NOT_FOUND);
        requireAttachableAnswer(answer, user);
        requireReplyAttachmentsAllowed(post);
        requireAllowedExtension(request.filename());
        if (request.size() > MAX_SIZE_BYTES) {
            throw CommunityException.attachmentTooLarge("El adjunto supera los 5 MB");
        }
        requireRoomForAnotherAnswer(answerId);
        final UUID uploadId = UUID.randomUUID();
        final PresignedUrlDto presigned = storagePort.presignPut(
                pendingAnswerKey(post, answerId, uploadId), request.contentType(), request.size(), UPLOAD_URL_TTL);
        return new UploadUrlResponse(uploadId, presigned.url(), request.contentType(), presigned.expiresAt());
    }

    /**
     * Confirma la subida en una respuesta: verifica el objeto, lo promueve y guarda el registro.
     *
     * @param answerId respuesta a la que se adjunta
     * @param request identificador de la subida y nombre del archivo
     * @param user persona que adjunta
     * @return el adjunto registrado
     */
    public AttachmentResponse registerAnswer(final UUID answerId, final RegisterAttachmentRequest request,
                                             final UserIdentity user) {
        final PostAnswerEntity answer = findAnswer(answerId);
        final PostEntity post = requireVisiblePost(answer.getPostId(), user, ANSWER_NOT_FOUND);
        requireAttachableAnswer(answer, user);
        requireReplyAttachmentsAllowed(post);
        requireAllowedExtension(request.filename());
        requireRoomForAnotherAnswer(answerId);
        final String pendingKey = pendingAnswerKey(post, answerId, request.uploadId());
        final StoredObject stored = storagePort.head(pendingKey).orElseThrow(() ->
                CommunityException.conflict("El archivo no se subio o la subida vencio"));
        if (stored.size() <= 0 || stored.size() > MAX_SIZE_BYTES) {
            storagePort.delete(pendingKey);
            throw CommunityException.attachmentTooLarge("El adjunto esta vacio o supera los 5 MB");
        }
        final String finalKey = "attachments/" + post.getCohortId() + "/" + post.getId()
                + "/answers/" + answerId + "/" + request.uploadId();
        storagePort.promote(pendingKey, finalKey);
        final String contentType = stored.contentType() == null ? DEFAULT_CONTENT_TYPE : stored.contentType();
        final AttachmentEntity record = new AttachmentEntity(UUID.randomUUID(), post.getId(),
                request.filename(), stored.size(), contentType, finalKey, user.userId());
        record.setAnswerId(answerId);
        try {
            return transaction.execute(ignored -> {
                requireForumNotArchived(post.getId());
                return toResponse(attachmentRepository.save(record));
            });
        } catch (CommunityException ex) {
            storagePort.delete(finalKey);
            throw ex;
        }
    }

    /**
     * Valida el pedido y entrega la URL firmada de subida para un comentario.
     *
     * @param commentId comentario al que se adjunta
     * @param request nombre, tipo y tamano del archivo
     * @param user persona que adjunta
     * @return URL firmada, tipo exacto y vencimiento
     */
    public UploadUrlResponse createCommentUploadUrl(final UUID commentId, final UploadUrlRequest request,
                                                   final UserIdentity user) {
        final PostCommentEntity comment = findComment(commentId);
        final PostEntity post = requireVisiblePost(comment.getPostId(), user, COMMENT_NOT_FOUND);
        requireAttachableComment(comment, user);
        requireReplyAttachmentsAllowed(post);
        requireAllowedExtension(request.filename());
        if (request.size() > MAX_SIZE_BYTES) {
            throw CommunityException.attachmentTooLarge("El adjunto supera los 5 MB");
        }
        requireRoomForAnotherComment(commentId);
        final UUID uploadId = UUID.randomUUID();
        final PresignedUrlDto presigned = storagePort.presignPut(
                pendingCommentKey(post, commentId, uploadId), request.contentType(), request.size(), UPLOAD_URL_TTL);
        return new UploadUrlResponse(uploadId, presigned.url(), request.contentType(), presigned.expiresAt());
    }

    /**
     * Confirma la subida en un comentario: verifica el objeto, lo promueve y guarda el registro.
     *
     * @param commentId comentario al que se adjunta
     * @param request identificador de la subida y nombre del archivo
     * @param user persona que adjunta
     * @return el adjunto registrado
     */
    public AttachmentResponse registerComment(final UUID commentId, final RegisterAttachmentRequest request,
                                              final UserIdentity user) {
        final PostCommentEntity comment = findComment(commentId);
        final PostEntity post = requireVisiblePost(comment.getPostId(), user, COMMENT_NOT_FOUND);
        requireAttachableComment(comment, user);
        requireReplyAttachmentsAllowed(post);
        requireAllowedExtension(request.filename());
        requireRoomForAnotherComment(commentId);
        final String pendingKey = pendingCommentKey(post, commentId, request.uploadId());
        final StoredObject stored = storagePort.head(pendingKey).orElseThrow(() ->
                CommunityException.conflict("El archivo no se subio o la subida vencio"));
        if (stored.size() <= 0 || stored.size() > MAX_SIZE_BYTES) {
            storagePort.delete(pendingKey);
            throw CommunityException.attachmentTooLarge("El adjunto esta vacio o supera los 5 MB");
        }
        final String finalKey = "attachments/" + post.getCohortId() + "/" + post.getId()
                + "/comments/" + commentId + "/" + request.uploadId();
        storagePort.promote(pendingKey, finalKey);
        final String contentType = stored.contentType() == null ? DEFAULT_CONTENT_TYPE : stored.contentType();
        final AttachmentEntity record = new AttachmentEntity(UUID.randomUUID(), post.getId(),
                request.filename(), stored.size(), contentType, finalKey, user.userId());
        record.setCommentId(commentId);
        try {
            return transaction.execute(ignored -> {
                requireForumNotArchived(post.getId());
                return toResponse(attachmentRepository.save(record));
            });
        } catch (CommunityException ex) {
            storagePort.delete(finalKey);
            throw ex;
        }
    }

    // The upload answer carries the preview URL, so the front does not ask the download
    // endpoint (signed as attachment) for one that a pdf iframe cannot render.
    private AttachmentResponse toResponse(final AttachmentEntity saved) {
        return AttachmentResponse.from(saved, previewUrls.imageOrText(saved.getS3ObjectKey(), saved.getFilename()));
    }

    // Only the author of a visible post may attach, and not while it is locked,
    // hidden or the community is read-only.
    private PostEntity requireAttachablePost(final UUID postId, final UserIdentity user) {
        final PostEntity post = postRepository.findById(postId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(POST_NOT_FOUND));
        if (user.bypassesCohortMembership()) {
            permissionService.requireOwnOrganization(post.getCohortId(), user);
        } else {
            final CommunityRole role = permissionService.resolveRole(post.getCohortId(), user);
            if (!role.hasAccess()) {
                throw CommunityException.notFound(POST_NOT_FOUND);
            }
        }
        if (user.userId() == null || !user.userId().equals(post.getAuthorUserId())) {
            throw CommunityException.accessDenied("Solo el autor puede adjuntar archivos");
        }
        permissionService.checkCommunityNotReadOnly(post.getCohortId());
        if (postRepository.findForumArchived(postId).orElse(false)) {
            throw CommunityException.forumArchived();
        }
        if (STATUS_LOCKED.equalsIgnoreCase(post.getStatus()) || STATUS_HIDDEN.equalsIgnoreCase(post.getStatus())) {
            throw CommunityException.conflict("La publicacion no admite nuevos adjuntos");
        }
        return post;
    }

    private PostAnswerEntity findAnswer(final UUID answerId) {
        return answerRepository.findById(answerId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(ANSWER_NOT_FOUND));
    }

    // Un comentario de una respuesta borrada queda oculto para todos, asi que tampoco admite adjuntos.
    private PostCommentEntity findComment(final UUID commentId) {
        return commentRepository.findById(commentId)
                .filter(found -> !found.isDeleted())
                .filter(found -> found.getAnswerId() == null || answerRepository.findById(found.getAnswerId())
                        .filter(PostAnswerEntity::isDeleted).isEmpty())
                .orElseThrow(() -> CommunityException.notFound(COMMENT_NOT_FOUND));
    }

    private static void requireAttachableAnswer(final PostAnswerEntity answer, final UserIdentity user) {
        if (answer.isHidden()) {
            throw CommunityException.conflict("La respuesta no admite nuevos adjuntos");
        }
        if (user.userId() == null || !user.userId().equals(answer.getAuthorUserId())) {
            throw CommunityException.accessDenied("Solo el autor puede adjuntar archivos");
        }
    }

    private static void requireAttachableComment(final PostCommentEntity comment, final UserIdentity user) {
        if (comment.isHidden()) {
            throw CommunityException.conflict("El comentario no admite nuevos adjuntos");
        }
        if (user.userId() == null || !user.userId().equals(comment.getAuthorUserId())) {
            throw CommunityException.accessDenied("Solo el autor puede adjuntar archivos");
        }
    }

    // La membresia va antes que las reglas del contenido, y responde lo mismo que un contenido
    // inexistente: alguien de otra cohorte no debe poder saber que existe.
    private PostEntity requireVisiblePost(final UUID postId, final UserIdentity user, final String notFound) {
        final PostEntity post = postRepository.findById(postId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(notFound));
        if (user.bypassesCohortMembership()) {
            permissionService.requireOwnOrganization(post.getCohortId(), user);
        } else {
            final CommunityRole role = permissionService.resolveRole(post.getCohortId(), user);
            if (!role.hasAccess()) {
                throw CommunityException.notFound(notFound);
            }
        }
        return post;
    }

    private void requireReplyAttachmentsAllowed(final PostEntity post) {
        permissionService.checkCommunityNotReadOnly(post.getCohortId());
        if (postRepository.findForumArchived(post.getId()).orElse(false)) {
            throw CommunityException.forumArchived();
        }
        if (STATUS_LOCKED.equalsIgnoreCase(post.getStatus()) || STATUS_HIDDEN.equalsIgnoreCase(post.getStatus())) {
            throw CommunityException.conflict("La publicacion no admite nuevos adjuntos");
        }
    }

    private static void requireAllowedExtension(final String filename) {
        final int dot = filename.lastIndexOf('.');
        final String extension = dot < 0 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!EXTENSIONS.contains(extension)) {
            throw CommunityException.attachmentTypeNotAllowed(
                    "Extensiones admitidas: .java .sql .txt .pdf .json .zip .png .jpg");
        }
    }

    private void requireRoomForAnother(final UUID postId) {
        if (attachmentRepository.countByPostId(postId) >= MAX_PER_POST) {
            throw CommunityException.conflict("La publicacion ya tiene el maximo de 10 adjuntos");
        }
    }

    private void requireRoomForAnotherAnswer(final UUID answerId) {
        if (attachmentRepository.countByAnswerId(answerId) >= MAX_PER_POST) {
            throw CommunityException.conflict("La respuesta ya tiene el maximo de 10 adjuntos");
        }
    }

    private void requireRoomForAnotherComment(final UUID commentId) {
        if (attachmentRepository.countByCommentId(commentId) >= MAX_PER_COMMENT) {
            throw CommunityException.conflict("El comentario ya tiene el maximo de 5 adjuntos");
        }
    }

    private static String pendingKey(final PostEntity post, final UUID uploadId) {
        return "pending/" + post.getCohortId() + "/" + post.getId() + "/" + uploadId;
    }

    private static String pendingAnswerKey(final PostEntity post, final UUID answerId, final UUID uploadId) {
        return "pending/" + post.getCohortId() + "/" + post.getId() + "/answers/" + answerId + "/" + uploadId;
    }

    private static String pendingCommentKey(final PostEntity post, final UUID commentId, final UUID uploadId) {
        return "pending/" + post.getCohortId() + "/" + post.getId() + "/comments/" + commentId + "/" + uploadId;
    }

    private void requireForumNotArchived(final UUID postId) {
        if (postRepository.lockForumArchived(postId).orElse(false)) {
            throw CommunityException.forumArchived();
        }
    }
}
