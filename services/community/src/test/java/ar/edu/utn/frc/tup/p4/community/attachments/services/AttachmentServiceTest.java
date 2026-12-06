package ar.edu.utn.frc.tup.p4.community.attachments.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.attachments.dtos.DownloadUrlResponseDto;
import ar.edu.utn.frc.tup.p4.community.attachments.entities.AttachmentEntity;
import ar.edu.utn.frc.tup.p4.community.attachments.repositories.AttachmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostVisibilityService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.storage.PresignedUrlDto;
import ar.edu.utn.frc.tup.p4.community.storage.StoragePort;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;

class AttachmentServiceTest {

    private AttachmentJpaRepository attachmentRepository;
    private PostJpaRepository postRepository;
    private PostAnswerJpaRepository answerRepository;
    private PostCommentJpaRepository commentRepository;
    private CohortCommunityJpaRepository cohortRepository;
    private PostVisibilityService postVisibilityService;
    private CohortPermissionService cohortPermissionService;
    private StoragePort storagePort;
    private PlatformTransactionManager transactionManager;
    private AttachmentService attachmentService;

    private static final UUID ATTACHMENT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final UUID OTHER_USER_ID = UUID.randomUUID();
    private static final String S3_KEY = "attachments/cohort/post/file.pdf";

    private AttachmentEntity attachmentEntity;
    private PostEntity postEntity;

    @BeforeEach
    void setUp() {
        attachmentRepository = mock(AttachmentJpaRepository.class);
        postRepository = mock(PostJpaRepository.class);
        cohortRepository = mock(CohortCommunityJpaRepository.class);
        postVisibilityService = mock(PostVisibilityService.class);
        cohortPermissionService = mock(CohortPermissionService.class);
        storagePort = mock(StoragePort.class);
        transactionManager = mock(PlatformTransactionManager.class);

        answerRepository = mock(PostAnswerJpaRepository.class);
        commentRepository = mock(PostCommentJpaRepository.class);

        attachmentService = new AttachmentService(
                attachmentRepository,
                postRepository,
                answerRepository,
                commentRepository,
                cohortRepository,
                postVisibilityService,
                cohortPermissionService,
                storagePort,
                transactionManager
        );

        attachmentEntity = new AttachmentEntity(
                ATTACHMENT_ID,
                POST_ID,
                "test.pdf",
                1024L,
                "application/pdf",
                S3_KEY,
                AUTHOR_ID
        );

        postEntity = PostTestFactory.create(
                POST_ID,
                COHORT_ID,
                AUTHOR_ID,
                "QUESTION",
                null,
                false
        );
    }

    @Test
    @DisplayName("Miembro de la cohorte obtiene URL firmada de descarga de 1 hora exitosamente")
    void memberGetsDownloadUrlSuccessfully() {
        UserIdentity user = new UserIdentity(OTHER_USER_ID, Set.of("STUDENT"));
        Instant expiresAt = Instant.now().plus(Duration.ofHours(1));
        String presignedUrl = "http://localhost:3900/community-attachments/" + S3_KEY + "?sig=123";

        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(attachmentEntity));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(postEntity));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPost(eq(postEntity), any(UserIdentity.class))).thenReturn(true);
        when(storagePort.presignGet(eq(S3_KEY), eq(Duration.ofHours(1)), eq("test.pdf")))
                .thenReturn(new PresignedUrlDto(presignedUrl, expiresAt));

        DownloadUrlResponseDto response = attachmentService.getDownloadUrl(ATTACHMENT_ID, user);

        assertThat(response).isNotNull();
        assertThat(response.url()).isEqualTo(presignedUrl);
        assertThat(response.expiresAt()).isEqualTo(expiresAt);
    }

    @Test
    @DisplayName("Admin obtiene URL firmada omitiendo consulta de membresia de cohorte")
    void adminGetsDownloadUrlBypassingCohortMembership() {
        UserIdentity admin = new UserIdentity(OTHER_USER_ID, Set.of("ADMIN"));
        Instant expiresAt = Instant.now().plus(Duration.ofHours(1));
        String presignedUrl = "http://localhost:3900/community-attachments/" + S3_KEY + "?sig=admin";

        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(attachmentEntity));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(postEntity));
        when(postVisibilityService.canViewPost(postEntity, admin)).thenReturn(true);
        when(storagePort.presignGet(eq(S3_KEY), eq(Duration.ofHours(1)), eq("test.pdf")))
                .thenReturn(new PresignedUrlDto(presignedUrl, expiresAt));

        DownloadUrlResponseDto response = attachmentService.getDownloadUrl(ATTACHMENT_ID, admin);

        assertThat(response).isNotNull();
        assertThat(response.url()).isEqualTo(presignedUrl);
        verify(cohortPermissionService, never()).resolveRole(any(), any());
    }

    @Test
    @DisplayName("PROFESSOR global sin membresia en la cohorte no obtiene la URL de descarga (issue #20)")
    void globalProfessorWithoutCohortMembershipCannotGetDownloadUrl() {
        UserIdentity professor = new UserIdentity(OTHER_USER_ID, Set.of("PROFESSOR"));

        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(attachmentEntity));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(postEntity));
        // Visible post and a working storage: only the membership check can stop a global role.
        when(postVisibilityService.canViewPost(eq(postEntity), any(UserIdentity.class))).thenReturn(true);
        when(storagePort.presignGet(eq(S3_KEY), eq(Duration.ofHours(1)), eq("test.pdf")))
                .thenReturn(new PresignedUrlDto("https://download.test/file", Instant.now().plus(Duration.ofHours(1))));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.NONE);

        assertThatThrownBy(() -> attachmentService.getDownloadUrl(ATTACHMENT_ID, professor))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(storagePort, never()).presignGet(any(), any(), any());
    }

    @Test
    @DisplayName("Descarga lanza CommunityException 404 si el adjunto no existe en BD")
    void downloadThrowsWhenAttachmentNotFound() {
        UserIdentity user = new UserIdentity(OTHER_USER_ID, Set.of("STUDENT"));
        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> attachmentService.getDownloadUrl(ATTACHMENT_ID, user))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Adjunto no encontrado");
    }

    @Test
    @DisplayName("Descarga lanza CommunityException 404 si el post no es visible para el usuario")
    void downloadThrowsWhenPostNotVisible() {
        UserIdentity user = new UserIdentity(OTHER_USER_ID, Set.of("STUDENT"));
        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(attachmentEntity));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(postEntity));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.NONE);

        assertThatThrownBy(() -> attachmentService.getDownloadUrl(ATTACHMENT_ID, user))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("no encontrado o no visible");

        verify(storagePort, never()).presignGet(any(), any(), any());
    }

    @Test
    @DisplayName("Autor borra su propio adjunto exitosamente")
    void authorDeletesOwnAttachmentSuccessfully() {
        UserIdentity author = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(attachmentEntity));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(postEntity));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPost(eq(postEntity), any(UserIdentity.class))).thenReturn(true);
        when(cohortRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(
                new CohortCommunityEntity(UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort", "ACTIVE")));

        attachmentService.deleteAttachment(ATTACHMENT_ID, author);

        verify(storagePort).delete(S3_KEY);
        verify(attachmentRepository).delete(attachmentEntity);
    }

    @Test
    @DisplayName("Admin no puede borrar adjunto de otro autor")
    void adminCannotDeleteOtherUserAttachment() {
        UserIdentity admin = new UserIdentity(OTHER_USER_ID, Set.of("ADMIN"));
        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(attachmentEntity));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(postEntity));
        when(postVisibilityService.canViewPost(postEntity, admin)).thenReturn(true);
        when(cohortRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(
                new CohortCommunityEntity(UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort", "ACTIVE")));

        assertThatThrownBy(() -> attachmentService.deleteAttachment(ATTACHMENT_ID, admin))
                .isInstanceOf(CommunityException.class);

        verify(storagePort, never()).delete(any());
        verify(attachmentRepository, never()).delete(any());
    }

    @Test
    @DisplayName("Borrado ajeno por alumno regular lanza CommunityException (403)")
    void nonAuthorThrowsCommunityException() {
        UserIdentity student = new UserIdentity(OTHER_USER_ID, Set.of("STUDENT"));
        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(attachmentEntity));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(postEntity));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPost(eq(postEntity), any(UserIdentity.class))).thenReturn(true);
        when(cohortRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(
                new CohortCommunityEntity(UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort", "ACTIVE")));

        assertThatThrownBy(() -> attachmentService.deleteAttachment(ATTACHMENT_ID, student))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("No tienes permisos");

        verify(storagePort, never()).delete(any());
        verify(attachmentRepository, never()).delete(any());
    }

    @Test
    @DisplayName("Borrado en comunidad READ_ONLY lanza CommunityException (409)")
    void deleteInReadOnlyCommunityThrowsException() {
        UserIdentity author = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(attachmentEntity));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(postEntity));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPost(eq(postEntity), any(UserIdentity.class))).thenReturn(true);
        when(cohortRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(
                new CohortCommunityEntity(UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort", "READ_ONLY")));

        assertThatThrownBy(() -> attachmentService.deleteAttachment(ATTACHMENT_ID, author))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("solo lectura");

        verify(storagePort, never()).delete(any());
        verify(attachmentRepository, never()).delete(any());
    }

    @Test
    @DisplayName("Rol PROFESSOR de cohorte habilita visibilidad docente")
    void cohortProfessorGetsDownloadUrlWithEffectiveRole() {
        UserIdentity user = new UserIdentity(OTHER_USER_ID, Set.of("USER"));
        Instant expiresAt = Instant.now().plus(Duration.ofHours(1));

        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(attachmentEntity));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(postEntity));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.PROFESSOR);
        when(postVisibilityService.canViewPost(eq(postEntity),
                eq(new UserIdentity(OTHER_USER_ID, Set.of("USER", "PROFESSOR")))))
                .thenReturn(true);
        when(storagePort.presignGet(S3_KEY, Duration.ofHours(1), "test.pdf"))
                .thenReturn(new PresignedUrlDto("https://download.test/file", expiresAt));

        DownloadUrlResponseDto response = attachmentService.getDownloadUrl(ATTACHMENT_ID, user);

        assertThat(response.url()).isEqualTo("https://download.test/file");
    }

    @Test
    @DisplayName("DELETE oculta el adjunto a usuarios que no pertenecen a la cohorte")
    void deleteByNonMemberReturnsNotFound() {
        UserIdentity outsider = new UserIdentity(OTHER_USER_ID, Set.of("STUDENT"));
        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(attachmentEntity));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(postEntity));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.NONE);

        assertThatThrownBy(() -> attachmentService.deleteAttachment(ATTACHMENT_ID, outsider))
                .isInstanceOf(CommunityException.class);

        verify(cohortRepository, never()).findByCohortId(any());
        verify(attachmentRepository, never()).delete(any());
    }

    @Test
    @DisplayName("Borrado ajeno en comunidad READ_ONLY responde 403 antes de verificar solo lectura")
    void nonAuthorInReadOnlyCommunityThrowsAccessDeniedBeforeReadOnlyCheck() {
        UserIdentity student = new UserIdentity(OTHER_USER_ID, Set.of("STUDENT"));
        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(attachmentEntity));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(postEntity));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPost(eq(postEntity), any(UserIdentity.class))).thenReturn(true);

        assertThatThrownBy(() -> attachmentService.deleteAttachment(ATTACHMENT_ID, student))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("No tienes permisos");

        verify(cohortRepository, never()).findByCohortId(any());
        verify(storagePort, never()).delete(any());
        verify(attachmentRepository, never()).delete(any());
    }

    @Test
    @DisplayName("GESTOR de plataforma sin membresia en cohorte omite consulta de membresia")
    void globalGestorBypassesCohortMembership() {
        UserIdentity gestor = new UserIdentity(OTHER_USER_ID, Set.of("GESTOR"));
        Instant expiresAt = Instant.now().plus(Duration.ofHours(1));

        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(attachmentEntity));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(postEntity));
        when(postVisibilityService.canViewPost(postEntity, gestor)).thenReturn(true);
        when(storagePort.presignGet(S3_KEY, Duration.ofHours(1), "test.pdf"))
                .thenReturn(new PresignedUrlDto("https://download.test/file", expiresAt));

        DownloadUrlResponseDto response = attachmentService.getDownloadUrl(ATTACHMENT_ID, gestor);

        assertThat(response.url()).isEqualTo("https://download.test/file");
        verify(cohortPermissionService, never()).resolveRole(any(), any());
    }

    private void givenAuthorCanDelete() {
        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(attachmentEntity));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(postEntity));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPost(eq(postEntity), any(UserIdentity.class))).thenReturn(true);
        when(cohortRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(
                new CohortCommunityEntity(UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort", "ACTIVE")));
    }

    private static void assertStatus(final Throwable thrown, final HttpStatus status) {
        assertThat(thrown).isInstanceOf(CommunityException.class);
        assertThat(((CommunityException) thrown).getStatus()).isEqualTo(status);
    }

    @Test
    @DisplayName("Borrar resuelve rol y visibilidad antes de la transaccion y borra el objeto despues del commit (issue 111)")
    void deleteResolvesAccessBeforeTheTransactionAndDeletesTheObjectAfterTheCommit() {
        UserIdentity author = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        givenAuthorCanDelete();

        attachmentService.deleteAttachment(ATTACHMENT_ID, author);

        InOrder order = inOrder(cohortPermissionService, postVisibilityService, transactionManager,
                attachmentRepository, storagePort);
        order.verify(cohortPermissionService).resolveRole(eq(COHORT_ID), any(UserIdentity.class));
        order.verify(postVisibilityService).canViewPost(eq(postEntity), any(UserIdentity.class));
        order.verify(transactionManager).getTransaction(any());
        order.verify(attachmentRepository).delete(attachmentEntity);
        order.verify(transactionManager).commit(any());
        order.verify(storagePort).delete(S3_KEY);
        verify(cohortPermissionService, org.mockito.Mockito.times(1)).resolveRole(any(), any());
    }

    @Test
    @DisplayName("Borrar no abre la transaccion ni toca el almacenamiento si el pedido se rechaza")
    void deleteOpensNoTransactionWhenTheRequestIsRejected() {
        UserIdentity student = new UserIdentity(OTHER_USER_ID, Set.of("STUDENT"));
        givenAuthorCanDelete();

        assertThatThrownBy(() -> attachmentService.deleteAttachment(ATTACHMENT_ID, student))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.FORBIDDEN));

        verify(transactionManager, never()).getTransaction(any());
        verify(storagePort, never()).delete(any());
    }

    @Test
    @DisplayName("Si falla el borrado en S3 el registro ya esta borrado y la solicitud responde igual")
    void deleteSwallowsAStorageFailureOnceTheRecordIsGone() {
        UserIdentity author = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        givenAuthorCanDelete();
        doThrow(new IllegalStateException("S3 caido")).when(storagePort).delete(S3_KEY);

        attachmentService.deleteAttachment(ATTACHMENT_ID, author);

        verify(attachmentRepository).delete(attachmentEntity);
    }

    @Test
    @DisplayName("Borrar revalida dentro de la transaccion: otro pedido ya borro el adjunto")
    void deleteRejectsAnAttachmentDeletedAfterTheChecks() {
        UserIdentity author = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        givenAuthorCanDelete();
        when(attachmentRepository.findById(ATTACHMENT_ID))
                .thenReturn(Optional.of(attachmentEntity), Optional.empty());

        assertThatThrownBy(() -> attachmentService.deleteAttachment(ATTACHMENT_ID, author))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.NOT_FOUND));

        verify(attachmentRepository, never()).delete(any());
        verify(storagePort, never()).delete(any());
    }

    @Test
    @DisplayName("Borrar revalida dentro de la transaccion: moderacion oculto la publicacion")
    void deleteRejectsAPostHiddenAfterTheChecks() {
        UserIdentity author = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        givenAuthorCanDelete();
        when(postVisibilityService.hidesFrom(eq(postEntity), any(UserIdentity.class))).thenReturn(true);

        assertThatThrownBy(() -> attachmentService.deleteAttachment(ATTACHMENT_ID, author))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.NOT_FOUND));

        verify(attachmentRepository, never()).delete(any());
        verify(storagePort, never()).delete(any());
    }

    @Test
    @DisplayName("Borrar revalida dentro de la transaccion: la publicacion se borro")
    void deleteRejectsAPostDeletedAfterTheChecks() {
        UserIdentity author = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        givenAuthorCanDelete();
        PostEntity deleted = PostTestFactory.create(POST_ID, COHORT_ID, AUTHOR_ID, "QUESTION", null, true);
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(postEntity), Optional.of(deleted));

        assertThatThrownBy(() -> attachmentService.deleteAttachment(ATTACHMENT_ID, author))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.NOT_FOUND));

        verify(attachmentRepository, never()).delete(any());
    }

    @Test
    @DisplayName("Borrar revalida dentro de la transaccion: la comunidad paso a solo lectura")
    void deleteRejectsACommunityTurnedReadOnlyAfterTheChecks() {
        UserIdentity author = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        givenAuthorCanDelete();
        when(cohortRepository.findByCohortId(COHORT_ID)).thenReturn(
                Optional.of(new CohortCommunityEntity(UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort",
                        "ACTIVE")),
                Optional.of(new CohortCommunityEntity(UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort",
                        "READ_ONLY")));

        assertThatThrownBy(() -> attachmentService.deleteAttachment(ATTACHMENT_ID, author))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.CONFLICT));

        verify(attachmentRepository, never()).delete(any());
        verify(storagePort, never()).delete(any());
    }

    @Test
    @DisplayName("Borrar un adjunto en un foro archivado responde 409 y no toca la base ni el almacenamiento")
    void deleteRejectsAnArchivedForum() {
        UserIdentity author = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        givenAuthorCanDelete();
        when(postRepository.lockForumArchived(POST_ID)).thenReturn(Optional.of(true));

        assertThatThrownBy(() -> attachmentService.deleteAttachment(ATTACHMENT_ID, author))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.CONFLICT));

        verify(attachmentRepository, never()).delete(any());
        verify(storagePort, never()).delete(any());
    }


    @Test
    @DisplayName("Borrar adjunto de respuesta: autor de respuesta puede borrarlo")
    void deleteAttachmentOnAnswerAllowedForAnswerAuthor() {
        UUID answerId = UUID.randomUUID();
        UUID answerAuthorId = UUID.randomUUID();
        UserIdentity answerAuthor = new UserIdentity(answerAuthorId, Set.of("STUDENT"));

        AttachmentEntity answerAttachment = new AttachmentEntity(
                ATTACHMENT_ID, POST_ID, "answer.pdf", 1024L, "application/pdf", S3_KEY, answerAuthorId);
        answerAttachment.setAnswerId(answerId);

        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(answerAuthorId);
        answer.setDeleted(false);
        answer.setHidden(false);

        givenAuthorCanDelete();
        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(answerAttachment));
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));
        when(postRepository.lockForumArchived(POST_ID)).thenReturn(Optional.of(false));

        attachmentService.deleteAttachment(ATTACHMENT_ID, answerAuthor);

        verify(attachmentRepository).delete(answerAttachment);
        verify(storagePort).delete(S3_KEY);
    }

    @Test
    @DisplayName("Borrar adjunto de respuesta: autor de publicacion NO puede borrar adjunto de otra respuesta")
    void deleteAttachmentOnAnswerForbiddenForPostAuthor() {
        UUID answerId = UUID.randomUUID();
        UUID answerAuthorId = UUID.randomUUID();
        UserIdentity postAuthor = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));

        AttachmentEntity answerAttachment = new AttachmentEntity(
                ATTACHMENT_ID, POST_ID, "answer.pdf", 1024L, "application/pdf", S3_KEY, answerAuthorId);
        answerAttachment.setAnswerId(answerId);

        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(answerAuthorId);
        answer.setDeleted(false);
        answer.setHidden(false);

        givenAuthorCanDelete();
        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(answerAttachment));
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        assertThatThrownBy(() -> attachmentService.deleteAttachment(ATTACHMENT_ID, postAuthor))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.FORBIDDEN));

        verify(attachmentRepository, never()).delete(any());
        verify(storagePort, never()).delete(any());
    }

    @Test
    @DisplayName("Borrar adjunto de respuesta: si la respuesta fue borrada responde 404")
    void deleteAttachmentOnAnswerNotFoundWhenAnswerDeleted() {
        UUID answerId = UUID.randomUUID();
        UUID answerAuthorId = UUID.randomUUID();
        UserIdentity answerAuthor = new UserIdentity(answerAuthorId, Set.of("STUDENT"));

        AttachmentEntity answerAttachment = new AttachmentEntity(
                ATTACHMENT_ID, POST_ID, "answer.pdf", 1024L, "application/pdf", S3_KEY, answerAuthorId);
        answerAttachment.setAnswerId(answerId);

        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(answerAuthorId);
        answer.setDeleted(true);
        answer.setHidden(false);

        givenAuthorCanDelete();
        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(answerAttachment));
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        assertThatThrownBy(() -> attachmentService.deleteAttachment(ATTACHMENT_ID, answerAuthor))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.NOT_FOUND));

        verify(attachmentRepository, never()).delete(any());
    }

    @Test
    @DisplayName("Borrar adjunto de respuesta: si la respuesta esta oculta y no tiene permiso responde 404")
    void deleteAttachmentOnAnswerNotFoundWhenAnswerHiddenAndUnauthorized() {
        UUID answerId = UUID.randomUUID();
        UUID answerAuthorId = UUID.randomUUID();
        UserIdentity otherUser = new UserIdentity(OTHER_USER_ID, Set.of("STUDENT"));

        AttachmentEntity answerAttachment = new AttachmentEntity(
                ATTACHMENT_ID, POST_ID, "answer.pdf", 1024L, "application/pdf", S3_KEY, answerAuthorId);
        answerAttachment.setAnswerId(answerId);

        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(answerAuthorId);
        answer.setDeleted(false);
        answer.setHidden(true);

        givenAuthorCanDelete();
        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(answerAttachment));
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));
        when(postVisibilityService.canViewHiddenContent(any(), eq(answerAuthorId))).thenReturn(false);

        assertThatThrownBy(() -> attachmentService.deleteAttachment(ATTACHMENT_ID, otherUser))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.NOT_FOUND));

        verify(attachmentRepository, never()).delete(any());
    }

    @Test
    @DisplayName("Borrar adjunto de comentario: autor de publicacion NO puede borrar adjunto de otro comentario")
    void deleteAttachmentOnCommentForbiddenForPostAuthor() {
        UUID commentId = UUID.randomUUID();
        UUID commentAuthorId = UUID.randomUUID();
        UserIdentity postAuthor = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));

        AttachmentEntity commentAttachment = new AttachmentEntity(
                ATTACHMENT_ID, POST_ID, "comment.pdf", 1024L, "application/pdf", S3_KEY, commentAuthorId);
        commentAttachment.setCommentId(commentId);

        PostCommentEntity comment = new PostCommentEntity();
        comment.setId(commentId);
        comment.setPostId(POST_ID);
        comment.setAuthorUserId(commentAuthorId);
        comment.setDeleted(false);
        comment.setHidden(false);

        givenAuthorCanDelete();
        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(commentAttachment));
        when(commentRepository.findById(commentId)).thenReturn(Optional.of(comment));

        assertThatThrownBy(() -> attachmentService.deleteAttachment(ATTACHMENT_ID, postAuthor))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.FORBIDDEN));

        verify(attachmentRepository, never()).delete(any());
    }

    @Test
    @DisplayName("Descarga de adjunto en respuesta borrada responde 404")
    void getDownloadUrlReturnsNotFoundWhenAnswerDeleted() {
        UUID answerId = UUID.randomUUID();
        UserIdentity user = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));

        AttachmentEntity answerAttachment = new AttachmentEntity(
                ATTACHMENT_ID, POST_ID, "answer.pdf", 1024L, "application/pdf", S3_KEY, AUTHOR_ID);
        answerAttachment.setAnswerId(answerId);

        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(AUTHOR_ID);
        answer.setDeleted(true);
        answer.setHidden(false);

        when(attachmentRepository.findById(ATTACHMENT_ID)).thenReturn(Optional.of(answerAttachment));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(postEntity));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPost(eq(postEntity), any())).thenReturn(true);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        assertThatThrownBy(() -> attachmentService.getDownloadUrl(ATTACHMENT_ID, user))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.NOT_FOUND));
    }
}
