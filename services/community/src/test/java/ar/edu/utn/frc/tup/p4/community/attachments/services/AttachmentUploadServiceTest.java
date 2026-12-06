package ar.edu.utn.frc.tup.p4.community.attachments.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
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
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Pruebas unitarias para {@link AttachmentUploadService}.
 * Cubre casos promedio, casos borde y casos de error.
 */
@ExtendWith(MockitoExtension.class)
class AttachmentUploadServiceTest {

    @Mock
    private PostJpaRepository postRepository;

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
    private final UserIdentity authorIdentity = new UserIdentity(authorId, Set.of("STUDENT"));
    private PostEntity post;

    @BeforeEach
    void setUp() {
        uploadService = new AttachmentUploadService(
                postRepository, permissionService, attachmentRepository, storagePort,
                transactionManager);

        post = new PostEntity();
        post.setId(postId);
        post.setCohortId(cohortId);
        post.setAuthorUserId(authorId);
        post.setStatus("OPEN");
        post.setDeleted(false);
    }

    @Test
    @DisplayName("Caso promedio: autor genera URL de subida exitosamente con required_headers")
    void createUploadUrlSuccess() {
        when(postRepository.findById(postId)).thenReturn(Optional.of(post));
        when(permissionService.resolveRole(cohortId, authorIdentity)).thenReturn(CommunityRole.STUDENT);
        when(attachmentRepository.countByPostId(postId)).thenReturn(0L);

        final Instant expiresAt = Instant.now().plusSeconds(60);
        when(storagePort.presignPut(any(), eq("text/x-java"), eq(1024L), eq(Duration.ofMinutes(1))))
                .thenReturn(new PresignedUrlDto("http://garage:3900/upload?sig=1", expiresAt));

        final UploadUrlRequest request = new UploadUrlRequest("Main.java", "text/x-java", 1024L);
        final UploadUrlResponse response = uploadService.createUploadUrl(postId, request, authorIdentity);

        assertThat(response.uploadUrl()).isEqualTo("http://garage:3900/upload?sig=1");
        assertThat(response.contentType()).isEqualTo("text/x-java");
        assertThat(response.requiredHeaders()).containsEntry("Content-Type", "text/x-java");
        assertThat(response.expiresAt()).isEqualTo(expiresAt);
        assertThat(response.uploadId()).isNotNull();

        final ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(storagePort).presignPut(keyCaptor.capture(), eq("text/x-java"), eq(1024L), eq(Duration.ofMinutes(1)));
        assertThat(keyCaptor.getValue()).startsWith("pending/" + cohortId + "/" + postId + "/");
        verify(permissionService).checkCommunityNotReadOnly(cohortId);
    }

    @Test
    @DisplayName("Caso borde: archivo con tamano exactamente de 5 MB y nombre con multiples puntos")
    void createUploadUrlBoundarySizeAndMultipleDots() {
        when(postRepository.findById(postId)).thenReturn(Optional.of(post));
        when(permissionService.resolveRole(cohortId, authorIdentity)).thenReturn(CommunityRole.STUDENT);
        when(attachmentRepository.countByPostId(postId)).thenReturn(9L);

        final long maxBytes = 5L * 1024 * 1024;
        when(storagePort.presignPut(any(), eq("application/pdf"), eq(maxBytes), any()))
                .thenReturn(new PresignedUrlDto("http://garage/put", Instant.now().plusSeconds(60)));

        final UploadUrlRequest request = new UploadUrlRequest("tp1.final.v2.pdf", "application/pdf", maxBytes);
        final UploadUrlResponse response = uploadService.createUploadUrl(postId, request, authorIdentity);

        assertThat(response).isNotNull();
    }

    @Test
    @DisplayName("Caso error: extension no permitida lanza 415 ATTACHMENT_TYPE_NOT_ALLOWED")
    void createUploadUrlRejectsDisallowedExtension() {
        when(postRepository.findById(postId)).thenReturn(Optional.of(post));
        when(permissionService.resolveRole(cohortId, authorIdentity)).thenReturn(CommunityRole.STUDENT);

        final UploadUrlRequest request = new UploadUrlRequest("script.sh", "application/x-sh", 100L);

        assertThatThrownBy(() -> uploadService.createUploadUrl(postId, request, authorIdentity))
                .isInstanceOfSatisfying(CommunityException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
                    assertThat(ex.getType().toString()).contains("attachment-type-not-allowed");
                });
        verify(storagePort, never()).presignPut(any(), any(), anyLong(), any());
    }

    @Test
    @DisplayName("Caso error: tamano superior a 5 MB lanza 413 ATTACHMENT_TOO_LARGE")
    void createUploadUrlRejectsOversizedFile() {
        when(postRepository.findById(postId)).thenReturn(Optional.of(post));
        when(permissionService.resolveRole(cohortId, authorIdentity)).thenReturn(CommunityRole.STUDENT);

        final UploadUrlRequest request = new UploadUrlRequest("big.zip", "application/zip", 5L * 1024 * 1024 + 1);

        assertThatThrownBy(() -> uploadService.createUploadUrl(postId, request, authorIdentity))
                .isInstanceOfSatisfying(CommunityException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
                    assertThat(ex.getType().toString()).contains("attachment-too-large");
                });
    }

    @Test
    @DisplayName("Caso error: usuario distinto al autor recibe 403 Forbidden")
    void createUploadUrlRejectsNonAuthor() {
        when(postRepository.findById(postId)).thenReturn(Optional.of(post));
        final UserIdentity otherUser = new UserIdentity(UUID.randomUUID(), Set.of("STUDENT"));
        when(permissionService.resolveRole(cohortId, otherUser)).thenReturn(CommunityRole.STUDENT);

        final UploadUrlRequest request = new UploadUrlRequest("doc.pdf", "application/pdf", 100L);

        assertThatThrownBy(() -> uploadService.createUploadUrl(postId, request, otherUser))
                .isInstanceOfSatisfying(CommunityException.class, ex ->
                        assertThat(ex.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    @DisplayName("Caso error: publicacion bloqueada u oculta lanza 409 Conflict")
    void createUploadUrlRejectsLockedOrHiddenPost() {
        post.setStatus("LOCKED");
        when(postRepository.findById(postId)).thenReturn(Optional.of(post));
        when(permissionService.resolveRole(cohortId, authorIdentity)).thenReturn(CommunityRole.STUDENT);

        final UploadUrlRequest request = new UploadUrlRequest("doc.pdf", "application/pdf", 100L);

        assertThatThrownBy(() -> uploadService.createUploadUrl(postId, request, authorIdentity))
                .isInstanceOfSatisfying(CommunityException.class, ex ->
                        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @DisplayName("Caso error: publicacion con maximo de 10 adjuntos lanza 409 Conflict")
    void createUploadUrlRejectsWhenPostHasMaxAttachments() {
        when(postRepository.findById(postId)).thenReturn(Optional.of(post));
        when(permissionService.resolveRole(cohortId, authorIdentity)).thenReturn(CommunityRole.STUDENT);
        when(attachmentRepository.countByPostId(postId)).thenReturn(10L);

        final UploadUrlRequest request = new UploadUrlRequest("doc.pdf", "application/pdf", 100L);

        assertThatThrownBy(() -> uploadService.createUploadUrl(postId, request, authorIdentity))
                .isInstanceOfSatisfying(CommunityException.class, ex ->
                        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @DisplayName("Caso promedio: la confirmacion de un pdf devuelve la URL de preview firmada inline")
    void registerReturnsInlinePreviewForPdf() {
        when(postRepository.findById(postId)).thenReturn(Optional.of(post));
        when(permissionService.resolveRole(cohortId, authorIdentity)).thenReturn(CommunityRole.STUDENT);
        when(attachmentRepository.countByPostId(postId)).thenReturn(0L);
        final UUID uploadId = UUID.randomUUID();
        final String finalKey = "attachments/" + cohortId + "/" + postId + "/" + uploadId;
        when(storagePort.head("pending/" + cohortId + "/" + postId + "/" + uploadId))
                .thenReturn(Optional.of(new StoredObject(2048L, "application/pdf")));
        when(attachmentRepository.save(any(AttachmentEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(storagePort.presignGetInline(finalKey, Duration.ofHours(1), "report.pdf", "application/pdf"))
                .thenReturn(new PresignedUrlDto("http://garage/inline", Instant.now().plusSeconds(3600)));

        final AttachmentResponse response = uploadService.register(
                postId, new RegisterAttachmentRequest(uploadId, "report.pdf"), authorIdentity);

        assertThat(response.previewUrl()).isEqualTo("http://garage/inline");
    }

    @Test
    @DisplayName("Caso promedio: confirmacion exitosa promueve el objeto y guarda la entidad")
    void registerSuccess() {
        when(postRepository.findById(postId)).thenReturn(Optional.of(post));
        when(permissionService.resolveRole(cohortId, authorIdentity)).thenReturn(CommunityRole.STUDENT);
        when(attachmentRepository.countByPostId(postId)).thenReturn(0L);

        final UUID uploadId = UUID.randomUUID();
        final String pendingKey = "pending/" + cohortId + "/" + postId + "/" + uploadId;
        final String finalKey = "attachments/" + cohortId + "/" + postId + "/" + uploadId;

        when(storagePort.head(pendingKey)).thenReturn(Optional.of(new StoredObject(2048L, "text/x-java")));
        when(attachmentRepository.save(any(AttachmentEntity.class))).thenAnswer(invocation -> {
            final AttachmentEntity entity = invocation.getArgument(0);
            return entity;
        });

        final RegisterAttachmentRequest request = new RegisterAttachmentRequest(uploadId, "Main.java");
        final AttachmentResponse response = uploadService.register(postId, request, authorIdentity);

        assertThat(response.filename()).isEqualTo("Main.java");
        assertThat(response.fileSize()).isEqualTo(2048L);
        assertThat(response.contentType()).isEqualTo("text/x-java");
        assertThat(response.postId()).isEqualTo(postId);

        verify(storagePort).promote(pendingKey, finalKey);
        verify(attachmentRepository).save(any(AttachmentEntity.class));
    }

    @Test
    @DisplayName("Caso error: confirmacion sin objeto en storage lanza 409 Conflict")
    void registerRejectsWhenObjectNotUploadedToStorage() {
        when(postRepository.findById(postId)).thenReturn(Optional.of(post));
        when(permissionService.resolveRole(cohortId, authorIdentity)).thenReturn(CommunityRole.STUDENT);
        when(attachmentRepository.countByPostId(postId)).thenReturn(0L);

        final UUID uploadId = UUID.randomUUID();
        final String pendingKey = "pending/" + cohortId + "/" + postId + "/" + uploadId;
        when(storagePort.head(pendingKey)).thenReturn(Optional.empty());

        final RegisterAttachmentRequest request = new RegisterAttachmentRequest(uploadId, "Main.java");

        assertThatThrownBy(() -> uploadService.register(postId, request, authorIdentity))
                .isInstanceOfSatisfying(CommunityException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getMessage()).contains("no se subio");
                });
        verify(storagePort, never()).promote(any(), any());
    }

    @Test
    @DisplayName("Caso error: objeto en storage excede 5 MB o esta vacio, borra el pendiente y lanza 413")
    void registerDeletesPendingWhenStorageSizeInvalid() {
        when(postRepository.findById(postId)).thenReturn(Optional.of(post));
        when(permissionService.resolveRole(cohortId, authorIdentity)).thenReturn(CommunityRole.STUDENT);
        when(attachmentRepository.countByPostId(postId)).thenReturn(0L);

        final UUID uploadId = UUID.randomUUID();
        final String pendingKey = "pending/" + cohortId + "/" + postId + "/" + uploadId;
        when(storagePort.head(pendingKey)).thenReturn(Optional.of(new StoredObject(6L * 1024 * 1024, "application/zip")));

        final RegisterAttachmentRequest request = new RegisterAttachmentRequest(uploadId, "archive.zip");

        assertThatThrownBy(() -> uploadService.register(postId, request, authorIdentity))
                .isInstanceOfSatisfying(CommunityException.class, ex ->
                        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE));

        verify(storagePort).delete(pendingKey);
        verify(storagePort, never()).promote(any(), any());
    }

    @Test
    @DisplayName("Caso borde: objeto en storage con tamano 0 bytes borra el pendiente y lanza 413")
    void registerDeletesPendingWhenStorageSizeIsZero() {
        when(postRepository.findById(postId)).thenReturn(Optional.of(post));
        when(permissionService.resolveRole(cohortId, authorIdentity)).thenReturn(CommunityRole.STUDENT);
        when(attachmentRepository.countByPostId(postId)).thenReturn(0L);

        final UUID uploadId = UUID.randomUUID();
        final String pendingKey = "pending/" + cohortId + "/" + postId + "/" + uploadId;
        when(storagePort.head(pendingKey)).thenReturn(Optional.of(new StoredObject(0L, "text/plain")));

        final RegisterAttachmentRequest request = new RegisterAttachmentRequest(uploadId, "empty.txt");

        assertThatThrownBy(() -> uploadService.register(postId, request, authorIdentity))
                .isInstanceOfSatisfying(CommunityException.class, ex ->
                        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE));

        verify(storagePort).delete(pendingKey);
        verify(storagePort, never()).promote(any(), any());
    }

    @Test
    @DisplayName("Caso borde: confirmacion con contentType nulo en S3 usa application/octet-stream y permite ADMIN")
    void registerDefaultsContentTypeWhenNullAndBypassesMembershipForAdmin() {
        final UserIdentity adminAuthor = new UserIdentity(authorId, Set.of("ADMIN"));
        when(postRepository.findById(postId)).thenReturn(Optional.of(post));
        when(attachmentRepository.countByPostId(postId)).thenReturn(9L);

        final UUID uploadId = UUID.randomUUID();
        final String pendingKey = "pending/" + cohortId + "/" + postId + "/" + uploadId;
        final long maxBytes = 5L * 1024 * 1024;
        when(storagePort.head(pendingKey)).thenReturn(Optional.of(new StoredObject(maxBytes, null)));
        when(attachmentRepository.save(any(AttachmentEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        final RegisterAttachmentRequest request = new RegisterAttachmentRequest(uploadId, "ARCHIVO.ZIP");
        final AttachmentResponse response = uploadService.register(postId, request, adminAuthor);

        assertThat(response.contentType()).isEqualTo("application/octet-stream");
        assertThat(response.fileSize()).isEqualTo(maxBytes);
        verify(permissionService).checkCommunityNotReadOnly(cohortId);
    }

    @Test
    @DisplayName("Caso error: publicacion eliminada, inexistente, oculta o usuario sin membresia devuelve 404/409")
    void rejectsDeletedHiddenOrInaccessiblePost() {
        when(postRepository.findById(postId)).thenReturn(Optional.empty());
        final UploadUrlRequest request = new UploadUrlRequest("Main.java", "text/x-java", 100L);
        assertThatThrownBy(() -> uploadService.createUploadUrl(postId, request, authorIdentity))
                .isInstanceOfSatisfying(CommunityException.class, ex ->
                        assertThat(ex.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));

        post.setDeleted(true);
        when(postRepository.findById(postId)).thenReturn(Optional.of(post));
        assertThatThrownBy(() -> uploadService.createUploadUrl(postId, request, authorIdentity))
                .isInstanceOfSatisfying(CommunityException.class, ex ->
                        assertThat(ex.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));

        post.setDeleted(false);
        when(permissionService.resolveRole(cohortId, authorIdentity)).thenReturn(CommunityRole.NONE);
        assertThatThrownBy(() -> uploadService.createUploadUrl(postId, request, authorIdentity))
                .isInstanceOfSatisfying(CommunityException.class, ex ->
                        assertThat(ex.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));

        when(permissionService.resolveRole(cohortId, authorIdentity)).thenReturn(CommunityRole.STUDENT);
        post.setStatus("HIDDEN");
        assertThatThrownBy(() -> uploadService.createUploadUrl(postId, request, authorIdentity))
                .isInstanceOfSatisfying(CommunityException.class, ex ->
                        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT));

        final UploadUrlRequest noDotRequest = new UploadUrlRequest("Makefile", "text/plain", 100L);
        post.setStatus("OPEN");
        assertThatThrownBy(() -> uploadService.createUploadUrl(postId, noDotRequest, authorIdentity))
                .isInstanceOfSatisfying(CommunityException.class, ex ->
                        assertThat(ex.getStatus()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE));
    }

    @Test
    @DisplayName("Un foro archivado rechaza la URL de subida y el registro con 409")
    void archivedForumRejectsUploadAndRegister() {
        when(postRepository.findById(postId)).thenReturn(Optional.of(post));
        when(permissionService.resolveRole(cohortId, authorIdentity)).thenReturn(CommunityRole.STUDENT);
        when(postRepository.findForumArchived(postId)).thenReturn(Optional.of(true));

        final UploadUrlRequest upload = new UploadUrlRequest("Main.java", "text/x-java", 100L);
        assertThatThrownBy(() -> uploadService.createUploadUrl(postId, upload, authorIdentity))
                .isInstanceOfSatisfying(CommunityException.class, ex ->
                        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        final RegisterAttachmentRequest register = new RegisterAttachmentRequest(UUID.randomUUID(), "Main.java");
        assertThatThrownBy(() -> uploadService.register(postId, register, authorIdentity))
                .isInstanceOfSatisfying(CommunityException.class, ex ->
                        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT));

        verify(storagePort, never()).presignPut(any(), any(), anyLong(), any());
        verify(attachmentRepository, never()).save(any());
    }

    @Test
    @DisplayName("Si el foro se archiva durante el registro, no se guarda el adjunto y se borra el objeto promovido")
    void registerRollsBackWhenForumIsArchivedMeanwhile() {
        when(postRepository.findById(postId)).thenReturn(Optional.of(post));
        when(permissionService.resolveRole(cohortId, authorIdentity)).thenReturn(CommunityRole.STUDENT);
        when(attachmentRepository.countByPostId(postId)).thenReturn(0L);
        final UUID uploadId = UUID.randomUUID();
        when(storagePort.head("pending/" + cohortId + "/" + postId + "/" + uploadId))
                .thenReturn(Optional.of(new StoredObject(2048L, "text/x-java")));
        when(postRepository.lockForumArchived(postId)).thenReturn(Optional.of(true));

        final RegisterAttachmentRequest request = new RegisterAttachmentRequest(uploadId, "Main.java");
        assertThatThrownBy(() -> uploadService.register(postId, request, authorIdentity))
                .isInstanceOfSatisfying(CommunityException.class, ex ->
                        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT));

        verify(attachmentRepository, never()).save(any());
        verify(storagePort).delete("attachments/" + cohortId + "/" + postId + "/" + uploadId);
    }

}
