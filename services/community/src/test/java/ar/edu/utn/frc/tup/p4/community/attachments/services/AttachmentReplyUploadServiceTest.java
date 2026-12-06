package ar.edu.utn.frc.tup.p4.community.attachments.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import ar.edu.utn.frc.tup.p4.community.storage.PresignedUrlDto;
import ar.edu.utn.frc.tup.p4.community.storage.StoragePort;
import ar.edu.utn.frc.tup.p4.community.storage.StoredObject;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Pruebas unitarias de los adjuntos en respuestas y comentarios de {@link AttachmentUploadService}.
 * Cada caso corre para los dos tipos de contenido, porque comparten las mismas reglas salvo el limite.
 */
@ExtendWith(MockitoExtension.class)
class AttachmentReplyUploadServiceTest {

    private static final long MAX_BYTES = 5L * 1024 * 1024;

    /** Tipo de contenido al que se adjunta, con su carpeta en el almacenamiento y su limite. */
    private enum Reply {
        ANSWER("answers", 10),
        COMMENT("comments", 5);

        private final String folder;
        private final long limit;

        Reply(final String pFolder, final long pLimit) {
            this.folder = pFolder;
            this.limit = pLimit;
        }
    }

    @Mock
    private PostJpaRepository postRepository;

    @Mock
    private PostAnswerJpaRepository answerRepository;

    @Mock
    private PostCommentJpaRepository commentRepository;

    @Mock
    private CohortPermissionService permissionService;

    @Mock
    private AttachmentJpaRepository attachmentRepository;

    @Mock
    private StoragePort storagePort;

    @Mock
    private PlatformTransactionManager transactionManager;

    private AttachmentUploadService uploadService;

    private final UUID authorId = UUID.randomUUID();
    private final UUID cohortId = UUID.randomUUID();
    private final UUID postId = UUID.randomUUID();
    private final UUID replyId = UUID.randomUUID();
    private final UUID uploadId = UUID.randomUUID();
    private final UserIdentity author = new UserIdentity(authorId, Set.of("STUDENT"));
    private final UserIdentity stranger = new UserIdentity(UUID.randomUUID(), Set.of("STUDENT"));
    private final UploadUrlRequest uploadRequest = new UploadUrlRequest("Main.java", "text/x-java", 1024L);
    private final RegisterAttachmentRequest registerRequest = new RegisterAttachmentRequest(uploadId, "Main.java");
    private PostEntity post;

    @BeforeEach
    void setUp() {
        uploadService = new AttachmentUploadService(postRepository, answerRepository, commentRepository,
                permissionService, attachmentRepository, storagePort, transactionManager);

        post = new PostEntity();
        post.setId(postId);
        post.setCohortId(cohortId);
        post.setAuthorUserId(UUID.randomUUID());
        post.setStatus("OPEN");
        post.setDeleted(false);
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("El autor recibe la URL firmada con la clave pendiente bajo su contenido")
    void uploadUrlSucceedsForAuthor(final Reply reply) {
        stubReply(reply, false, false);
        stubPost();
        stubMember(author);
        final Instant expiresAt = Instant.now().plusSeconds(60);
        when(storagePort.presignPut(any(), eq("text/x-java"), eq(1024L), eq(Duration.ofMinutes(1))))
                .thenReturn(new PresignedUrlDto("http://garage/put", expiresAt));

        final UploadUrlResponse response = uploadUrl(reply, uploadRequest, author);

        assertThat(response.uploadUrl()).isEqualTo("http://garage/put");
        assertThat(response.contentType()).isEqualTo("text/x-java");
        assertThat(response.expiresAt()).isEqualTo(expiresAt);
        final ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(storagePort).presignPut(key.capture(), any(), anyLong(), any());
        assertThat(key.getValue()).isEqualTo(pendingKey(reply, response.uploadId()));
        verify(permissionService).checkCommunityNotReadOnly(cohortId);
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("El registro promueve el objeto y guarda el adjunto vinculado a su contenido")
    void registerSucceedsForAuthor(final Reply reply) {
        stubReply(reply, false, false);
        stubPost();
        stubMember(author);
        when(storagePort.head(pendingKey(reply, uploadId)))
                .thenReturn(Optional.of(new StoredObject(2048L, "text/x-java")));
        when(attachmentRepository.save(any(AttachmentEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        final AttachmentResponse response = register(reply, registerRequest, author);

        assertThat(response.postId()).isEqualTo(postId);
        assertThat(response.answerId()).isEqualTo(reply == Reply.ANSWER ? replyId : null);
        assertThat(response.commentId()).isEqualTo(reply == Reply.COMMENT ? replyId : null);
        assertThat(response.filename()).isEqualTo("Main.java");
        assertThat(response.fileSize()).isEqualTo(2048L);
        assertThat(response.contentType()).isEqualTo("text/x-java");
        verify(storagePort).promote(pendingKey(reply, uploadId), finalKey(reply));
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("El registro de un pdf devuelve la URL de preview firmada inline")
    void registerReturnsInlinePreviewForPdf(final Reply reply) {
        stubRegisterOf(reply, "report.pdf", "application/pdf");
        when(storagePort.presignGetInline(finalKey(reply), Duration.ofHours(1), "report.pdf", "application/pdf"))
                .thenReturn(new PresignedUrlDto("http://garage/inline", Instant.now().plusSeconds(3600)));

        final AttachmentResponse response = register(reply, new RegisterAttachmentRequest(uploadId, "report.pdf"),
                author);

        assertThat(response.previewUrl()).isEqualTo("http://garage/inline");
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("El registro de una imagen devuelve la URL de preview firmada")
    void registerReturnsPreviewForImage(final Reply reply) {
        stubRegisterOf(reply, "diagram.png", "image/png");
        when(storagePort.presignGet(finalKey(reply), Duration.ofHours(1), "diagram.png"))
                .thenReturn(new PresignedUrlDto("http://garage/get", Instant.now().plusSeconds(3600)));

        final AttachmentResponse response = register(reply, new RegisterAttachmentRequest(uploadId, "diagram.png"),
                author);

        assertThat(response.previewUrl()).isEqualTo("http://garage/get");
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("El registro de un archivo sin preview no devuelve URL de preview")
    void registerReturnsNoPreviewForZip(final Reply reply) {
        stubRegisterOf(reply, "project.zip", "application/zip");

        final AttachmentResponse response = register(reply, new RegisterAttachmentRequest(uploadId, "project.zip"),
                author);

        assertThat(response.previewUrl()).isNull();
        verify(storagePort, never()).presignGet(any(), any(), any());
        verify(storagePort, never()).presignGetInline(any(), any(), any(), any());
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Sin tipo declarado en el almacenamiento, el adjunto usa application/octet-stream")
    void registerDefaultsContentType(final Reply reply) {
        stubReply(reply, false, false);
        stubPost();
        stubMember(author);
        when(storagePort.head(pendingKey(reply, uploadId))).thenReturn(Optional.of(new StoredObject(10L, null)));
        when(attachmentRepository.save(any(AttachmentEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(register(reply, registerRequest, author).contentType()).isEqualTo("application/octet-stream");
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Quien no pertenece a la cohorte recibe 404, sin revelar que el contenido existe")
    void nonMemberGetsNotFound(final Reply reply) {
        stubReply(reply, false, false, UUID.randomUUID());
        stubPost();
        when(permissionService.resolveRole(cohortId, stranger)).thenReturn(CommunityRole.NONE);

        assertRejected(reply, stranger, HttpStatus.NOT_FOUND);
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Un contenido oculto tampoco se revela a quien no pertenece a la cohorte")
    void nonMemberGetsNotFoundOnHiddenReply(final Reply reply) {
        stubReply(reply, false, true, UUID.randomUUID());
        stubPost();
        when(permissionService.resolveRole(cohortId, stranger)).thenReturn(CommunityRole.NONE);

        assertRejected(reply, stranger, HttpStatus.NOT_FOUND);
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Un miembro que no es el autor recibe 403")
    void memberWhoIsNotTheAuthorIsForbidden(final Reply reply) {
        stubReply(reply, false, false);
        stubPost();
        stubMember(stranger);

        assertRejected(reply, stranger, HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Un miembro que no es el autor recibe 403 aunque la publicacion este bloqueada")
    void authorshipIsCheckedBeforeThePostState(final Reply reply) {
        post.setStatus("LOCKED");
        stubReply(reply, false, false);
        stubPost();
        stubMember(stranger);

        assertRejected(reply, stranger, HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Sin identidad de usuario no se puede adjuntar")
    void userWithoutIdIsForbidden(final Reply reply) {
        final UserIdentity anonymous = new UserIdentity(null, Set.of("ADMIN"));
        stubReply(reply, false, false);
        stubPost();

        assertRejected(reply, anonymous, HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("ADMIN no necesita membresia, pero sigue teniendo que ser el autor")
    void adminBypassesMembershipButNotAuthorship(final Reply reply) {
        final UserIdentity admin = new UserIdentity(UUID.randomUUID(), Set.of("ADMIN"));
        stubReply(reply, false, false);
        stubPost();

        assertRejected(reply, admin, HttpStatus.FORBIDDEN);
        verify(permissionService, never()).resolveRole(any(), any());
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Un contenido inexistente devuelve 404")
    void missingReplyIsNotFound(final Reply reply) {
        if (reply == Reply.ANSWER) {
            when(answerRepository.findById(replyId)).thenReturn(Optional.empty());
        } else {
            when(commentRepository.findById(replyId)).thenReturn(Optional.empty());
        }

        assertRejected(reply, author, HttpStatus.NOT_FOUND);
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Un contenido eliminado devuelve 404")
    void deletedReplyIsNotFound(final Reply reply) {
        stubReply(reply, true, false);

        assertRejected(reply, author, HttpStatus.NOT_FOUND);
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Un contenido oculto por moderacion no admite adjuntos de su autor")
    void hiddenReplyIsConflict(final Reply reply) {
        stubReply(reply, false, true);
        stubPost();
        stubMember(author);

        assertRejected(reply, author, HttpStatus.CONFLICT);
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Si la publicacion fue eliminada, devuelve 404")
    void deletedPostIsNotFound(final Reply reply) {
        post.setDeleted(true);
        stubReply(reply, false, false);
        stubPost();

        assertRejected(reply, author, HttpStatus.NOT_FOUND);
    }

    @ParameterizedTest
    @CsvSource({"ANSWER,LOCKED", "ANSWER,HIDDEN", "COMMENT,LOCKED", "COMMENT,HIDDEN"})
    @DisplayName("Una publicacion bloqueada u oculta no admite adjuntos nuevos")
    void closedPostIsConflict(final Reply reply, final String status) {
        post.setStatus(status);
        stubReply(reply, false, false);
        stubPost();
        stubMember(author);

        assertRejected(reply, author, HttpStatus.CONFLICT);
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Un foro archivado no admite adjuntos nuevos")
    void archivedForumIsConflict(final Reply reply) {
        stubReply(reply, false, false);
        stubPost();
        stubMember(author);
        when(postRepository.findForumArchived(postId)).thenReturn(Optional.of(true));

        assertRejected(reply, author, HttpStatus.CONFLICT);
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Una extension no admitida devuelve 415 en los dos pasos")
    void disallowedExtensionIsRejected(final Reply reply) {
        stubReply(reply, false, false);
        stubPost();
        stubMember(author);
        final UploadUrlRequest upload = new UploadUrlRequest("script.sh", "application/x-sh", 100L);
        final RegisterAttachmentRequest confirm = new RegisterAttachmentRequest(uploadId, "script.sh");

        assertStatus(() -> uploadUrl(reply, upload, author), HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertStatus(() -> register(reply, confirm, author), HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        verify(storagePort, never()).presignPut(any(), any(), anyLong(), any());
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Se admite un archivo de exactamente 5 MB y se rechaza uno que los supera")
    void uploadUrlEnforcesTheSizeLimit(final Reply reply) {
        stubReply(reply, false, false);
        stubPost();
        stubMember(author);
        when(storagePort.presignPut(any(), any(), eq(MAX_BYTES), any()))
                .thenReturn(new PresignedUrlDto("http://garage/put", Instant.now().plusSeconds(60)));
        final UploadUrlRequest atLimit = new UploadUrlRequest("Main.java", "text/x-java", MAX_BYTES);
        final UploadUrlRequest overLimit = new UploadUrlRequest("Main.java", "text/x-java", MAX_BYTES + 1);

        assertThat(uploadUrl(reply, atLimit, author).uploadUrl()).isEqualTo("http://garage/put");
        assertStatus(() -> uploadUrl(reply, overLimit, author), HttpStatus.CONTENT_TOO_LARGE);
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Se admite un adjunto mas hasta el limite del contenido")
    void uploadUrlAllowsTheLastAttachment(final Reply reply) {
        stubReply(reply, false, false);
        stubPost();
        stubMember(author);
        stubAttachmentCount(reply, reply.limit - 1);
        when(storagePort.presignPut(any(), any(), anyLong(), any()))
                .thenReturn(new PresignedUrlDto("http://garage/put", Instant.now().plusSeconds(60)));

        assertThat(uploadUrl(reply, uploadRequest, author).uploadUrl()).isEqualTo("http://garage/put");
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Con el limite de adjuntos alcanzado, devuelve 409 en los dos pasos")
    void attachmentLimitIsConflict(final Reply reply) {
        stubReply(reply, false, false);
        stubPost();
        stubMember(author);
        stubAttachmentCount(reply, reply.limit);

        assertRejected(reply, author, HttpStatus.CONFLICT);
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Si el objeto no se subio o vencio, el registro devuelve 409")
    void registerRejectsMissingObject(final Reply reply) {
        stubReply(reply, false, false);
        stubPost();
        stubMember(author);
        when(storagePort.head(pendingKey(reply, uploadId))).thenReturn(Optional.empty());

        assertStatus(() -> register(reply, registerRequest, author), HttpStatus.CONFLICT);
        verify(attachmentRepository, never()).save(any());
    }

    @ParameterizedTest
    @CsvSource({"ANSWER,0", "ANSWER,5242881", "COMMENT,0", "COMMENT,5242881"})
    @DisplayName("Un objeto vacio o mayor a 5 MB se borra del pendiente y no se registra")
    void registerDeletesObjectWithInvalidSize(final Reply reply, final long size) {
        stubReply(reply, false, false);
        stubPost();
        stubMember(author);
        when(storagePort.head(pendingKey(reply, uploadId)))
                .thenReturn(Optional.of(new StoredObject(size, "text/x-java")));

        assertStatus(() -> register(reply, registerRequest, author), HttpStatus.CONTENT_TOO_LARGE);
        verify(storagePort).delete(pendingKey(reply, uploadId));
        verify(storagePort, never()).promote(any(), any());
        verify(attachmentRepository, never()).save(any());
    }

    @ParameterizedTest
    @EnumSource(Reply.class)
    @DisplayName("Si el foro se archiva durante el registro, se borra el objeto promovido")
    void registerDeletesPromotedObjectWhenForumIsArchivedMeanwhile(final Reply reply) {
        stubReply(reply, false, false);
        stubPost();
        stubMember(author);
        when(storagePort.head(pendingKey(reply, uploadId)))
                .thenReturn(Optional.of(new StoredObject(2048L, "text/x-java")));
        when(postRepository.lockForumArchived(postId)).thenReturn(Optional.of(true));

        assertStatus(() -> register(reply, registerRequest, author), HttpStatus.CONFLICT);
        verify(storagePort).delete(finalKey(reply));
        verify(attachmentRepository, never()).save(any());
    }

    private void stubReply(final Reply reply, final boolean deleted, final boolean hidden) {
        stubReply(reply, deleted, hidden, authorId);
    }

    private void stubReply(final Reply reply, final boolean deleted, final boolean hidden, final UUID replyAuthor) {
        if (reply == Reply.ANSWER) {
            final PostAnswerEntity answer = new PostAnswerEntity();
            answer.setId(replyId);
            answer.setPostId(postId);
            answer.setAuthorUserId(replyAuthor);
            answer.setDeleted(deleted);
            answer.setHidden(hidden);
            when(answerRepository.findById(replyId)).thenReturn(Optional.of(answer));
        } else {
            final PostCommentEntity comment = new PostCommentEntity();
            comment.setId(replyId);
            comment.setPostId(postId);
            comment.setAuthorUserId(replyAuthor);
            comment.setDeleted(deleted);
            comment.setHidden(hidden);
            when(commentRepository.findById(replyId)).thenReturn(Optional.of(comment));
        }
    }

    private void stubRegisterOf(final Reply reply, final String filename, final String contentType) {
        stubReply(reply, false, false);
        stubPost();
        stubMember(author);
        when(storagePort.head(pendingKey(reply, uploadId))).thenReturn(Optional.of(new StoredObject(2048L, contentType)));
        when(attachmentRepository.save(any(AttachmentEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private void stubPost() {
        // Lenient: which rejection fires first decides whether the post is read at all.
        lenient().when(postRepository.findById(postId)).thenReturn(Optional.of(post));
    }

    private void stubMember(final UserIdentity user) {
        lenient().when(permissionService.resolveRole(cohortId, user)).thenReturn(CommunityRole.STUDENT);
    }

    private void stubAttachmentCount(final Reply reply, final long count) {
        if (reply == Reply.ANSWER) {
            when(attachmentRepository.countByAnswerId(replyId)).thenReturn(count);
        } else {
            when(attachmentRepository.countByCommentId(replyId)).thenReturn(count);
        }
    }

    private UploadUrlResponse uploadUrl(final Reply reply, final UploadUrlRequest request, final UserIdentity user) {
        return reply == Reply.ANSWER
                ? uploadService.createAnswerUploadUrl(replyId, request, user)
                : uploadService.createCommentUploadUrl(replyId, request, user);
    }

    private AttachmentResponse register(final Reply reply, final RegisterAttachmentRequest request,
                                        final UserIdentity user) {
        return reply == Reply.ANSWER
                ? uploadService.registerAnswer(replyId, request, user)
                : uploadService.registerComment(replyId, request, user);
    }

    private String pendingKey(final Reply reply, final UUID upload) {
        return "pending/" + cohortId + "/" + postId + "/" + reply.folder + "/" + replyId + "/" + upload;
    }

    private String finalKey(final Reply reply) {
        return "attachments/" + cohortId + "/" + postId + "/" + reply.folder + "/" + replyId + "/" + uploadId;
    }

    /** Verifica el rechazo en los dos pasos y que no se toque el almacenamiento ni se guarde nada. */
    private void assertRejected(final Reply reply, final UserIdentity user, final HttpStatus expected) {
        assertStatus(() -> uploadUrl(reply, uploadRequest, user), expected);
        assertStatus(() -> register(reply, registerRequest, user), expected);
        verify(storagePort, never()).presignPut(any(), any(), anyLong(), any());
        verify(storagePort, never()).promote(any(), any());
        verify(attachmentRepository, never()).save(any());
    }

    private void assertStatus(final org.assertj.core.api.ThrowableAssert.ThrowingCallable call,
                              final HttpStatus expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(CommunityException.class, ex ->
                assertThat(ex.getStatus()).isEqualTo(expected));
    }
}
