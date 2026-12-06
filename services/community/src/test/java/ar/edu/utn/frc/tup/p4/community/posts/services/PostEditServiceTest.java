package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteRequestService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.forums.services.TagService;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentMention;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentVersion;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuditEntry;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ContentRevisionService;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ModerationAuditService;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostDetailResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdatePostRequest;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class PostEditServiceTest {

    @Mock
    private PostJpaRepository postJpaRepository;

    @Mock
    private CohortPermissionService cohortPermissionService;

    @Mock
    private TagService tagService;

    @Mock
    private PostService postService;

    @Mock
    private ModerationAuditService moderationAuditService;

    @Mock
    private ContentRevisionService contentRevisionService;

    @Mock
    private AgentNoteRequestService agentNoteRequestService;

    @Mock
    private EditWindow editWindow;

    @Mock
    private PlatformTransactionManager transactionManager;

    private PostEditService service;

    private final UUID postId = UUID.randomUUID();
    private final UUID cohortId = UUID.randomUUID();
    private final UUID authorId = UUID.randomUUID();
    private final UUID otherUserId = UUID.randomUUID();

    private final PostVisibilityService postVisibilityService = mock(PostVisibilityService.class);

    @BeforeEach
    void setUp() {
        service = new PostEditService(
                postJpaRepository, cohortPermissionService, tagService, postService, moderationAuditService,
                contentRevisionService, agentNoteRequestService, editWindow,
                mock(ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityActivityPublisher.class),
                transactionManager, postVisibilityService);
    }

    // The post is read before the transaction and locked inside it.
    private void givenLockablePost(final PostEntity post) {
        when(postJpaRepository.findById(postId)).thenReturn(Optional.of(post));
        lenient().when(postJpaRepository.findByIdForUpdate(postId)).thenReturn(Optional.of(post));
    }

    private PostEntity createDefaultPost() {
        PostEntity post = new PostEntity();
        post.setId(postId);
        post.setCohortId(cohortId);
        post.setAuthorUserId(authorId);
        post.setTitle("Original Title");
        post.setContentMarkdown("Original Content");
        post.setStatus("OPEN");
        post.setDeleted(false);
        post.setCreatedAt(Instant.now().minusSeconds(3600));
        post.setUpdatedAt(Instant.now().minusSeconds(3600));
        return post;
    }

    @Test
    @DisplayName("updatePost throws NotFound when post does not exist")
    void updatePost_notFound_whenMissing() {
        when(postJpaRepository.findById(postId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updatePost(postId, new UpdatePostRequest("T", null, "C"),
                new UserIdentity(authorId, Set.of("STUDENT"))))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Publicacion no encontrada");
    }

    @Test
    @DisplayName("updatePost throws NotFound when post is soft-deleted")
    void updatePost_notFound_whenDeleted() {
        PostEntity post = createDefaultPost();
        post.setDeleted(true);
        givenLockablePost(post);

        assertThatThrownBy(() -> service.updatePost(postId, new UpdatePostRequest("T", null, "C"),
                new UserIdentity(authorId, Set.of("STUDENT"))))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Publicacion no encontrada");
    }

    @Test
    @DisplayName("updatePost keeps the previous title and body as a revision, even for the author")
    void updatePost_authorEdit_recordsRevision() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity author = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, author)).thenReturn(CommunityRole.STUDENT);
        when(postService.getPostThread(postId, 0, 50, author, false)).thenReturn(mock(PostDetailResponse.class));

        service.updatePost(postId, new UpdatePostRequest("New Title", null, "New Content"), author);

        verify(contentRevisionService).record(cohortId, ReportTargetType.POST, postId, authorId,
                new ContentVersion("Original Title", "Original Content"));
        verify(moderationAuditService, never()).recordAudit(any());
    }

    @Test
    @DisplayName("updatePost records no revision when title and body stay the same")
    void updatePost_unchangedEdit_recordsNoRevision() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity author = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, author)).thenReturn(CommunityRole.STUDENT);
        when(postService.getPostThread(postId, 0, 50, author, false)).thenReturn(mock(PostDetailResponse.class));

        service.updatePost(postId, new UpdatePostRequest("Original Title", null, "Original Content"), author);

        verifyNoInteractions(contentRevisionService);
    }

    @Test
    @DisplayName("updatePost throws Conflict when community is READ_ONLY")
    void updatePost_readOnlyCommunity_throwsConflict() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        doThrow(CommunityException.communityReadOnly("La comunidad es de solo lectura"))
                .when(cohortPermissionService).checkCommunityNotReadOnly(cohortId);

        assertThatThrownBy(() -> service.updatePost(postId, new UpdatePostRequest("T", null, "C"),
                new UserIdentity(authorId, Set.of("STUDENT"))))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("La comunidad es de solo lectura");
    }

    @Test
    @DisplayName("updatePost throws AccessDenied when user has no access")
    void updatePost_noAccess_throwsAccessDenied() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity user = new UserIdentity(otherUserId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, user)).thenReturn(CommunityRole.NONE);

        assertThatThrownBy(() -> service.updatePost(postId, new UpdatePostRequest("T", null, "C"), user))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("No tienes acceso");
    }

    @Test
    @DisplayName("updatePost throws Conflict when post is LOCKED and caller is not staff/admin")
    void updatePost_locked_nonStaff_throwsConflict() {
        PostEntity post = createDefaultPost();
        post.setStatus("LOCKED");
        givenLockablePost(post);
        UserIdentity user = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, user)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.updatePost(postId, new UpdatePostRequest("T", null, "C"), user))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("esta bloqueada y no puede ser modificada");
    }

    @Test
    @DisplayName("updatePost allows staff/admin to edit locked post with precise audit capture")
    void updatePost_locked_staff_success() {
        PostEntity post = createDefaultPost();
        post.setStatus("LOCKED");
        givenLockablePost(post);
        UserIdentity profUser = new UserIdentity(otherUserId, Set.of("PROFESSOR"));
        when(cohortPermissionService.resolveRole(cohortId, profUser)).thenReturn(CommunityRole.PROFESSOR);
        PostDetailResponse detail = mock(PostDetailResponse.class);
        when(postService.getPostThread(postId, 0, 50, profUser, false)).thenReturn(detail);

        PostDetailResponse response = service.updatePost(
                postId, new UpdatePostRequest("New Title", null, "New Content", "Staff edit reason"), profUser);

        assertThat(response).isNotNull();
        assertThat(post.getTitle()).isEqualTo("New Title");
        assertThat(post.getContentMarkdown()).isEqualTo("New Content");
        verify(postJpaRepository).save(post);

        ArgumentCaptor<ModerationAuditEntry> captor = ArgumentCaptor.forClass(ModerationAuditEntry.class);
        verify(moderationAuditService, times(2)).recordAudit(captor.capture());
        List<ModerationAuditEntry> entries = captor.getAllValues();

        ModerationAuditEntry titleEntry = entries.get(0);
        assertThat(titleEntry.action()).isEqualTo("EDIT_TITLE");
        assertThat(titleEntry.targetType()).isEqualTo("POST");
        assertThat(titleEntry.targetId()).isEqualTo(postId);
        assertThat(titleEntry.reason()).isEqualTo("Staff edit reason");
        assertThat(titleEntry.before()).isEqualTo("Original Title");
        assertThat(titleEntry.after()).isEqualTo("New Title");

        ModerationAuditEntry bodyEntry = entries.get(1);
        assertThat(bodyEntry.action()).isEqualTo("EDIT_BODY");
        assertThat(bodyEntry.targetType()).isEqualTo("POST");
        assertThat(bodyEntry.targetId()).isEqualTo(postId);
        assertThat(bodyEntry.reason()).isEqualTo("Staff edit reason");
        assertThat(bodyEntry.before()).isEqualTo("Original Content");
        assertThat(bodyEntry.after()).isEqualTo("New Content");
    }

    @Test
    @DisplayName("updatePost allows author to update title, tags and content without audit")
    void updatePost_author_success() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);
        PostDetailResponse detail = mock(PostDetailResponse.class);
        when(postService.getPostThread(postId, 0, 50, authorUser, false)).thenReturn(detail);

        List<String> tags = List.of("java", "spring");
        PostDetailResponse response = service.updatePost(
                postId, new UpdatePostRequest("Updated Title", tags, "Updated Content"), authorUser);

        assertThat(response).isNotNull();
        assertThat(post.getTitle()).isEqualTo("Updated Title");
        assertThat(post.getContentMarkdown()).isEqualTo("Updated Content");
        verify(tagService).updatePostTags(postId, tags);
        verify(postJpaRepository).save(post);
        verify(moderationAuditService, never()).recordAudit(any());
    }

    @Test
    @DisplayName("updatePost allows author to remove all tags using empty list")
    void updatePost_authorRemovesAllTags_success() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);
        PostDetailResponse detail = mock(PostDetailResponse.class);
        when(postService.getPostThread(postId, 0, 50, authorUser, false)).thenReturn(detail);

        PostDetailResponse response = service.updatePost(
                postId, new UpdatePostRequest(null, List.of(), null), authorUser);

        assertThat(response).isNotNull();
        verify(tagService).updatePostTags(postId, List.of());
        verify(postJpaRepository).save(post);
    }

    @Test
    @DisplayName("updatePost allows student moderator to update title and tags of third-party post with audit")
    void updatePost_studentModerator_titleAndTags_success() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity modUser = new UserIdentity(otherUserId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, modUser)).thenReturn(CommunityRole.STUDENT_MODERATOR);
        PostDetailResponse detail = mock(PostDetailResponse.class);
        when(postService.getPostThread(postId, 0, 50, modUser, false)).thenReturn(detail);

        List<String> tags = List.of("moderated");
        PostDetailResponse response = service.updatePost(
                postId, new UpdatePostRequest("Moderated Title", tags, null, "Normalizing tags"), modUser);

        assertThat(response).isNotNull();
        assertThat(post.getTitle()).isEqualTo("Moderated Title");
        verify(tagService).updatePostTags(postId, tags);
        verify(postJpaRepository).save(post);

        ArgumentCaptor<ModerationAuditEntry> captor = ArgumentCaptor.forClass(ModerationAuditEntry.class);
        verify(moderationAuditService, times(2)).recordAudit(captor.capture());
        List<ModerationAuditEntry> entries = captor.getAllValues();
        assertThat(entries).extracting(ModerationAuditEntry::action)
                .containsExactly("EDIT_TITLE", "EDIT_TAGS");
        assertThat(entries).allSatisfy(entry -> {
            assertThat(entry.reason()).isEqualTo("Normalizing tags");
            assertThat(entry.user()).isEqualTo(modUser);
            assertThat(entry.role()).isEqualTo(CommunityRole.STUDENT_MODERATOR);
        });
    }

    @Test
    @DisplayName("updatePost throws validation error when third-party edit lacks reason")
    void updatePost_thirdPartyWithoutReason_throwsValidation() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity modUser = new UserIdentity(otherUserId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, modUser)).thenReturn(CommunityRole.STUDENT_MODERATOR);

        assertThatThrownBy(() -> service.updatePost(
                postId, new UpdatePostRequest("Moderated Title", null, null), modUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("reason");
    }

    @Test
    @DisplayName("updatePost throws Conflict before reason check when post is locked")
    void updatePost_lockedPostWithoutReason_throwsConflictBeforeValidation() {
        PostEntity post = createDefaultPost();
        post.setStatus("LOCKED");
        givenLockablePost(post);
        UserIdentity studentUser = new UserIdentity(otherUserId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, studentUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.updatePost(
                postId, new UpdatePostRequest("New Title", null, null, null), studentUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("esta bloqueada y no puede ser modificada");
    }

    @Test
    @DisplayName("updatePost throws AccessDenied before reason check when student attempts third-party title edit")
    void updatePost_regularStudentTitleWithoutReason_throwsAccessDeniedBeforeValidation() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity studentUser = new UserIdentity(otherUserId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, studentUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.updatePost(
                postId, new UpdatePostRequest("Changed Title", null, null, null), studentUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("No tienes permisos para modificar el titulo");
    }

    @Test
    @DisplayName("updatePost throws AccessDenied before reason check when student attempts third-party tags edit")
    void updatePost_regularStudentTagsWithoutReason_throwsAccessDeniedBeforeValidation() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity studentUser = new UserIdentity(otherUserId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, studentUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.updatePost(
                postId, new UpdatePostRequest(null, List.of("tag1"), null, null), studentUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("No tienes permisos para modificar las etiquetas");
    }

    @Test
    @DisplayName("updatePost throws AccessDenied when student moderator attempts to edit third-party content")
    void updatePost_studentModerator_content_throwsAccessDenied() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity modUser = new UserIdentity(otherUserId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, modUser)).thenReturn(CommunityRole.STUDENT_MODERATOR);

        assertThatThrownBy(() -> service.updatePost(
                postId, new UpdatePostRequest(null, null, "Hacked Content"), modUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("No tienes permisos para modificar el contenido");
    }

    @Test
    @DisplayName("updatePost throws AccessDenied when regular student attempts to edit third-party title")
    void updatePost_regularStudent_thirdParty_throwsAccessDenied() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity studentUser = new UserIdentity(otherUserId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, studentUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.updatePost(
                postId, new UpdatePostRequest("Changed Title", null, null), studentUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("No tienes permisos para modificar el titulo");
    }

    @Test
    @DisplayName("updatePost throws AccessDenied when regular student attempts to edit third-party tags")
    void updatePost_regularStudent_thirdPartyTags_throwsAccessDenied() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity studentUser = new UserIdentity(otherUserId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, studentUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.updatePost(
                postId, new UpdatePostRequest(null, List.of("tag1"), null), studentUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("No tienes permisos para modificar las etiquetas");
    }

    @Test
    @DisplayName("updatePost throws validation error when title or content is blank")
    void updatePost_blankFields_throwsValidation() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.updatePost(
                postId, new UpdatePostRequest("   ", null, null), authorUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("title must not be blank");

        assertThatThrownBy(() -> service.updatePost(
                postId, new UpdatePostRequest(null, null, "   "), authorUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("content_markdown must not be blank");
    }

    @Test
    @DisplayName("deletePost throws NotFound when post does not exist or already deleted")
    void deletePost_notFound() {
        when(postJpaRepository.findById(postId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.deletePost(postId, new UserIdentity(authorId, Set.of("STUDENT"))))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Publicacion no encontrada");

        PostEntity deletedPost = createDefaultPost();
        deletedPost.setDeleted(true);
        when(postJpaRepository.findById(postId)).thenReturn(Optional.of(deletedPost));

        assertThatThrownBy(() -> service.deletePost(postId, new UserIdentity(authorId, Set.of("STUDENT"))))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Publicacion no encontrada");
    }

    @Test
    @DisplayName("deletePost throws Conflict when community is READ_ONLY")
    void deletePost_readOnlyCommunity_throwsConflict() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        doThrow(CommunityException.communityReadOnly("La comunidad es de solo lectura"))
                .when(cohortPermissionService).checkCommunityNotReadOnly(cohortId);

        assertThatThrownBy(() -> service.deletePost(postId, new UserIdentity(authorId, Set.of("STUDENT"))))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("La comunidad es de solo lectura");
    }

    @Test
    @DisplayName("deletePost allows author to soft delete their own post")
    void deletePost_author_success() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);

        service.deletePost(postId, authorUser);

        assertThat(post.isDeleted()).isTrue();
        verify(postJpaRepository).save(post);
        verify(tagService).releasePostTags(postId);
    }

    @Test
    @DisplayName("deletePost allows professor to soft delete third-party post")
    void deletePost_professor_success() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity profUser = new UserIdentity(otherUserId, Set.of("PROFESSOR"));
        when(cohortPermissionService.resolveRole(cohortId, profUser)).thenReturn(CommunityRole.PROFESSOR);

        service.deletePost(postId, profUser);

        assertThat(post.isDeleted()).isTrue();
        verify(postJpaRepository).save(post);
        verify(tagService).releasePostTags(postId);
    }

    @Test
    @DisplayName("deletePost throws AccessDenied when student moderator attempts to delete third-party post")
    void deletePost_studentModerator_throwsAccessDenied() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity modUser = new UserIdentity(otherUserId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, modUser)).thenReturn(CommunityRole.STUDENT_MODERATOR);

        assertThatThrownBy(() -> service.deletePost(postId, modUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("No tienes permisos para eliminar esta publicacion");

        verify(postJpaRepository, never()).save(any());
        verify(tagService, never()).releasePostTags(any());
    }

    @Test
    @DisplayName("deletePost throws AccessDenied when regular student attempts to delete third-party post")
    void deletePost_regularStudent_throwsAccessDenied() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity studentUser = new UserIdentity(otherUserId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, studentUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.deletePost(postId, studentUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("No tienes permisos para eliminar esta publicacion");

        verify(postJpaRepository, never()).save(any());
        verify(tagService, never()).releasePostTags(any());
    }

    @Test
    @DisplayName("updatePost with custom pagination passes page and size to postService")
    void updatePost_withCustomPagination_passesPageAndSizeToPostService() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);
        PostDetailResponse detail = mock(PostDetailResponse.class);
        when(postService.getPostThread(postId, 3, 15, authorUser, false)).thenReturn(detail);

        PostDetailResponse response = service.updatePost(
                postId, new UpdatePostRequest("Updated Title", null, "Updated Content"), authorUser, 3, 15);

        assertThat(response).isNotNull().isEqualTo(detail);
        verify(postService).getPostThread(postId, 3, 15, authorUser, false);
    }

    private static void assertStatus(final Throwable thrown, final HttpStatus status) {
        assertThat(thrown).isInstanceOf(CommunityException.class);
        assertThat(((CommunityException) thrown).getStatus()).isEqualTo(status);
    }

    @Test
    @DisplayName("updatePost resuelve el rol antes de abrir la transaccion y arma el hilo despues del commit (issue 111)")
    void updatePost_resolvesTheRoleBeforeTheTransactionAndReadsTheThreadAfterIt() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);

        service.updatePost(postId, new UpdatePostRequest("Nuevo titulo del post", null, null), authorUser, 2, 10);

        InOrder order = inOrder(cohortPermissionService, transactionManager, postJpaRepository, postService);
        order.verify(cohortPermissionService).resolveRole(cohortId, authorUser);
        order.verify(transactionManager).getTransaction(any());
        order.verify(postJpaRepository).save(post);
        order.verify(transactionManager).commit(any());
        order.verify(postService).getPostThread(postId, 2, 10, authorUser, false);
        verify(cohortPermissionService, times(1)).resolveRole(any(), any());
    }

    @Test
    @DisplayName("updatePost pasa el rol resuelto al pedido de nota del agente en vez de resolverlo dentro")
    void updatePost_passesTheResolvedRoleToTheAgentNote() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT_MODERATOR);

        service.updatePost(postId, new UpdatePostRequest(null, null, "@agente ayuda"), authorUser);

        verify(agentNoteRequestService).onEditedMessage(any(), eq("Original Content"), eq("MARKDOWN"),
                eq(authorUser), eq(CommunityRole.STUDENT_MODERATOR));
    }

    @Test
    @DisplayName("updatePost no abre la transaccion cuando el pedido se rechaza antes de escribir")
    void updatePost_opensNoTransactionWhenTheRequestIsRejected() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.updatePost(postId, new UpdatePostRequest("   ", null, null), authorUser))
                .isInstanceOf(CommunityException.class);

        verify(transactionManager, never()).getTransaction(any());
        verify(postService, never()).getPostThread(any(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyInt(), any(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    @DisplayName("updatePost revalida dentro de la transaccion: el hilo se bloqueo despues de autorizar")
    void updatePost_rejectsAPostLockedAfterTheChecks() {
        PostEntity open = createDefaultPost();
        PostEntity locked = createDefaultPost();
        locked.setStatus("LOCKED");
        when(postJpaRepository.findById(postId)).thenReturn(Optional.of(open));
        when(postJpaRepository.findByIdForUpdate(postId)).thenReturn(Optional.of(locked));
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.updatePost(postId, new UpdatePostRequest("Nuevo titulo del post", null, null),
                authorUser))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.CONFLICT));

        verify(postJpaRepository, never()).save(any());
        verify(postService, never()).getPostThread(any(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyInt(), any(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    @DisplayName("updatePost revalida dentro de la transaccion: el post se borro despues de autorizar")
    void updatePost_rejectsAPostDeletedAfterTheChecks() {
        PostEntity deleted = createDefaultPost();
        deleted.setDeleted(true);
        when(postJpaRepository.findById(postId)).thenReturn(Optional.of(createDefaultPost()));
        when(postJpaRepository.findByIdForUpdate(postId)).thenReturn(Optional.of(deleted));
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.updatePost(postId, new UpdatePostRequest("Nuevo titulo del post", null, null),
                authorUser))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.NOT_FOUND));

        verify(postJpaRepository, never()).save(any());
    }

    @Test
    @DisplayName("updatePost revalida bajo lock: moderacion oculto el post despues de los chequeos")
    void updatePost_rejectsAPostHiddenAfterTheChecks() {
        PostEntity hidden = hiddenAfterTheChecks();
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.updatePost(postId, new UpdatePostRequest("Nuevo titulo del post", null, null),
                authorUser))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.NOT_FOUND));

        assertThat(hidden.getTitle()).isNotEqualTo("Nuevo titulo del post");
        verify(postJpaRepository, never()).save(any());
    }

    @Test
    @DisplayName("deletePost revalida bajo lock: moderacion oculto el post despues de los chequeos")
    void deletePost_rejectsAPostHiddenAfterTheChecks() {
        PostEntity hidden = hiddenAfterTheChecks();
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.deletePost(postId, authorUser))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.NOT_FOUND));

        assertThat(hidden.isDeleted()).isFalse();
        verify(postJpaRepository, never()).save(any());
        verify(tagService, never()).releasePostTags(any());
    }

    // The checks read a visible post; the lock reads the one moderation hid in between.
    private PostEntity hiddenAfterTheChecks() {
        PostEntity hidden = createDefaultPost();
        hidden.setStatus(PostVisibilityService.STATUS_HIDDEN);
        when(postJpaRepository.findById(postId)).thenReturn(Optional.of(createDefaultPost()));
        when(postJpaRepository.findByIdForUpdate(postId)).thenReturn(Optional.of(hidden));
        lenient().when(postVisibilityService.hidesFrom(eq(hidden), any())).thenReturn(true);
        return hidden;
    }

    @Test
    @DisplayName("updatePost revalida dentro de la transaccion: el post cambio de cohorte")
    void updatePost_rejectsAPostMovedToAnotherCohort() {
        PostEntity moved = createDefaultPost();
        moved.setCohortId(UUID.randomUUID());
        when(postJpaRepository.findById(postId)).thenReturn(Optional.of(createDefaultPost()));
        when(postJpaRepository.findByIdForUpdate(postId)).thenReturn(Optional.of(moved));
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.updatePost(postId, new UpdatePostRequest("Nuevo titulo del post", null, null),
                authorUser))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.CONFLICT));

        verify(postJpaRepository, never()).save(any());
    }

    @Test
    @DisplayName("updatePost revalida dentro de la transaccion: la comunidad paso a solo lectura")
    void updatePost_rejectsACommunityTurnedReadOnlyAfterTheChecks() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);
        doNothing().doThrow(CommunityException.communityReadOnly("La comunidad es de solo lectura"))
                .when(cohortPermissionService).checkCommunityNotReadOnly(cohortId);

        assertThatThrownBy(() -> service.updatePost(postId, new UpdatePostRequest("Nuevo titulo del post", null, null),
                authorUser))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.CONFLICT));

        verify(postJpaRepository, never()).save(any());
    }

    @Test
    @DisplayName("deletePost resuelve el rol antes de abrir la transaccion y de bloquear el post (issue 111)")
    void deletePost_resolvesTheRoleBeforeTheTransactionAndTheLock() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);

        service.deletePost(postId, authorUser);

        InOrder order = inOrder(cohortPermissionService, transactionManager, postJpaRepository);
        order.verify(cohortPermissionService).resolveRole(cohortId, authorUser);
        order.verify(transactionManager).getTransaction(any());
        order.verify(postJpaRepository).findByIdForUpdate(postId);
        verify(cohortPermissionService, times(1)).resolveRole(any(), any());
    }

    @Test
    @DisplayName("deletePost no abre la transaccion ni bloquea cuando el rol no alcanza")
    void deletePost_opensNoTransactionWhenTheRoleIsNotEnough() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity studentUser = new UserIdentity(otherUserId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, studentUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.deletePost(postId, studentUser))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.FORBIDDEN));

        verify(transactionManager, never()).getTransaction(any());
        verify(postJpaRepository, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("deletePost revalida con la fila bloqueada: otra solicitud ya la borro")
    void deletePost_rejectsAPostDeletedByAConcurrentRequest() {
        PostEntity post = createDefaultPost();
        PostEntity deleted = createDefaultPost();
        deleted.setDeleted(true);
        givenLockablePost(post);
        when(postJpaRepository.findByIdForUpdate(postId)).thenReturn(Optional.of(deleted));
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.deletePost(postId, authorUser))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.NOT_FOUND));

        verify(postJpaRepository, never()).save(any());
        verify(tagService, never()).releasePostTags(any());
    }

    @Test
    @DisplayName("deletePost revalida con la fila bloqueada: la comunidad paso a solo lectura")
    void deletePost_rejectsACommunityTurnedReadOnlyAfterTheChecks() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);
        doNothing().doThrow(CommunityException.communityReadOnly("La comunidad es de solo lectura"))
                .when(cohortPermissionService).checkCommunityNotReadOnly(cohortId);

        assertThatThrownBy(() -> service.deletePost(postId, authorUser))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.CONFLICT));

        verify(tagService, never()).releasePostTags(any());
    }

    @Test
    @DisplayName("updatePost verifica que el hilo se pueda leer antes de los permisos y de escribir")
    void updatePost_checksTheThreadAccessBeforeThePermissionsAndTheWrite() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);

        service.updatePost(postId, new UpdatePostRequest("Nuevo titulo del post", null, null), authorUser);

        InOrder order = inOrder(cohortPermissionService, postService, transactionManager, postJpaRepository);
        order.verify(postService).requireThreadAccess(postId, authorUser);
        order.verify(cohortPermissionService).resolveRole(cohortId, authorUser);
        order.verify(transactionManager).getTransaction(any());
        order.verify(postJpaRepository).save(post);
    }

    @Test
    @DisplayName("updatePost no guarda nada si el hilo actualizado no seria legible para quien edita")
    void updatePost_storesNothingWhenTheThreadCannotBeRead() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity moderator = new UserIdentity(otherUserId, Set.of("STUDENT"));
        doThrow(CommunityException.notFound("Publicacion no encontrada o no visible"))
                .when(postService).requireThreadAccess(postId, moderator);

        assertThatThrownBy(() -> service.updatePost(postId,
                new UpdatePostRequest("Nuevo titulo del post", null, null, "Motivo"), moderator))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.NOT_FOUND));

        verify(transactionManager, never()).getTransaction(any());
        verify(postJpaRepository, never()).save(any());
        verify(cohortPermissionService, never()).resolveRole(any(), any());
    }

    @Test
    @DisplayName("updatePost: el autor fuera de plazo recibe el 409 de plazo vencido sin abrir la transaccion (issue 101)")
    void updatePost_authorOutsideTheEditWindow_isRejectedBeforeTheTransaction() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);
        doThrow(CommunityException.editWindowExpired("vencido", 15)).when(editWindow).requireOpen(any());

        assertThatThrownBy(() -> service.updatePost(postId,
                new UpdatePostRequest("Nuevo titulo del post", null, null), authorUser))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.CONFLICT));

        verify(transactionManager, never()).getTransaction(any());
        verify(contentRevisionService, never()).record(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("updatePost revalida el plazo dentro de la transaccion y no deja revision si vence")
    void updatePost_recheckTheEditWindowInsideTheTransaction() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);
        doNothing().doThrow(CommunityException.editWindowExpired("vencido", 15))
                .when(editWindow).requireOpen(any());

        assertThatThrownBy(() -> service.updatePost(postId,
                new UpdatePostRequest("Nuevo titulo del post", null, null), authorUser))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.CONFLICT));

        verify(postJpaRepository, never()).save(any());
        verify(contentRevisionService, never()).record(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("updatePost rechaza con 409 un foro archivado dentro de la transaccion")
    void updatePost_archivedForum_throwsConflict() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity authorUser = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, authorUser)).thenReturn(CommunityRole.STUDENT);
        when(postJpaRepository.lockForumArchived(postId)).thenReturn(Optional.of(true));

        assertThatThrownBy(() -> service.updatePost(postId, new UpdatePostRequest("Nuevo titulo del post", null, null),
                authorUser))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.CONFLICT));

        verify(postJpaRepository, never()).save(any());
    }

    @Test
    @DisplayName("deletePost rechaza con 409 un foro archivado y no borra el post")
    void deletePost_archivedForum_throwsConflict() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        when(cohortPermissionService.resolveRole(eq(cohortId), any())).thenReturn(CommunityRole.STUDENT);
        when(postJpaRepository.lockForumArchived(postId)).thenReturn(Optional.of(true));

        assertThatThrownBy(() -> service.deletePost(postId, new UserIdentity(authorId, Set.of("STUDENT"))))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.CONFLICT));

        assertThat(post.isDeleted()).isFalse();
    }

    @Test
    @DisplayName("updatePost changes the format with the body and keeps the previous format in the revision")
    void updatePost_formatChange_recordsThePreviousFormat() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity author = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, author)).thenReturn(CommunityRole.STUDENT);
        when(postService.getPostThread(postId, 0, 50, author, false)).thenReturn(mock(PostDetailResponse.class));

        service.updatePost(postId, new UpdatePostRequest(null, null, "<p>Nuevo</p>", null, "HTML"), author);

        assertThat(post.getContentFormat()).isEqualTo("HTML");
        assertThat(post.getContentMarkdown()).isEqualTo("<p>Nuevo</p>");
        verify(contentRevisionService).record(cohortId, ReportTargetType.POST, postId, authorId,
                new ContentVersion("Original Title", "Original Content", "MARKDOWN"));
    }

    @Test
    @DisplayName("updatePost without content_format keeps the stored format")
    void updatePost_withoutFormat_keepsTheStoredFormat() {
        PostEntity post = createDefaultPost();
        post.setContentFormat("HTML");
        givenLockablePost(post);
        UserIdentity author = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, author)).thenReturn(CommunityRole.STUDENT);
        when(postService.getPostThread(postId, 0, 50, author, false)).thenReturn(mock(PostDetailResponse.class));

        service.updatePost(postId, new UpdatePostRequest(null, null, "<p>Otro</p>"), author);

        assertThat(post.getContentFormat()).isEqualTo("HTML");
        verify(contentRevisionService).record(cohortId, ReportTargetType.POST, postId, authorId,
                new ContentVersion("Original Title", "Original Content", "HTML"));
    }

    @Test
    @DisplayName("updatePost records a revision when only the format changes")
    void updatePost_sameBodyOtherFormat_recordsARevision() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity author = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, author)).thenReturn(CommunityRole.STUDENT);
        when(postService.getPostThread(postId, 0, 50, author, false)).thenReturn(mock(PostDetailResponse.class));

        service.updatePost(postId, new UpdatePostRequest(null, null, "Original Content", null, "HTML"), author);

        assertThat(post.getContentFormat()).isEqualTo("HTML");
        verify(contentRevisionService).record(cohortId, ReportTargetType.POST, postId, authorId,
                new ContentVersion("Original Title", "Original Content", "MARKDOWN"));
    }

    @Test
    @DisplayName("updatePost rejects a content_format sent without content_markdown")
    void updatePost_formatWithoutBody_throwsValidation() {
        PostEntity post = createDefaultPost();
        givenLockablePost(post);
        UserIdentity author = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, author)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.updatePost(
                postId, new UpdatePostRequest("Un titulo nuevo", null, null, null, "HTML"), author))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("content_format requires content_markdown");
        verifyNoInteractions(contentRevisionService);
    }

    @Test
    @DisplayName("updatePost reads the old text in its old format when it looks for a new @agente mention")
    void updatePost_passesThePreviousFormatToTheAgentNote() {
        PostEntity post = createDefaultPost();
        post.setContentMarkdown("<pre>@agente</pre>");
        post.setContentFormat("HTML");
        givenLockablePost(post);
        UserIdentity author = new UserIdentity(authorId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(cohortId, author)).thenReturn(CommunityRole.STUDENT);

        service.updatePost(postId, new UpdatePostRequest(null, null, "@agente ayuda", null, "MARKDOWN"), author);

        ArgumentCaptor<AgentMention> mention = ArgumentCaptor.forClass(AgentMention.class);
        verify(agentNoteRequestService).onEditedMessage(mention.capture(), eq("<pre>@agente</pre>"), eq("HTML"),
                eq(author), eq(CommunityRole.STUDENT));
        assertThat(mention.getValue().textFormat()).isEqualTo("MARKDOWN");
    }
}
