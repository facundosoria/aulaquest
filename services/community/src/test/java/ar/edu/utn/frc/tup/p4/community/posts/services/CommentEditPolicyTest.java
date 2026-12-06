package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteRequestService;
import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseService;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ContentRevisionService;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostCommentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateCommentRequest;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

class CommentEditPolicyTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID COMMENT_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final UUID OTHER_USER_ID = UUID.randomUUID();

    private static final GatewayPrincipal AUTHOR = GatewayPrincipal.person(AUTHOR_ID, Set.of("STUDENT"));
    private static final GatewayPrincipal OTHER_USER = GatewayPrincipal.person(OTHER_USER_ID, Set.of("STUDENT"));

    private PostCommentJpaRepository commentRepository;
    private PostJpaRepository postRepository;
    private CohortPermissionService permissionService;
    private CohortAccessGuard accessGuard;
    private ContentRevisionService revisionService;
    private PostAnswerJpaRepository answerRepository;
    private AgentNoteRequestService agentNoteRequestService;
    private EditWindow editWindow;
    private PlatformTransactionManager transactionManager;
    private CommentEditService service;

    private PostCommentEntity comment;
    private PostEntity post;

    @BeforeEach
    void setUp() {
        commentRepository = mock(PostCommentJpaRepository.class);
        postRepository = mock(PostJpaRepository.class);
        permissionService = mock(CohortPermissionService.class);
        accessGuard = mock(CohortAccessGuard.class);
        revisionService = mock(ContentRevisionService.class);
        answerRepository = mock(PostAnswerJpaRepository.class);
        agentNoteRequestService = mock(AgentNoteRequestService.class);
        editWindow = mock(EditWindow.class);
        transactionManager = mock(PlatformTransactionManager.class);

        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus());

        service = new CommentEditService(commentRepository, postRepository, permissionService, accessGuard,
                revisionService, answerRepository,
                new PostVisibilityService(mock(ChallengeReleaseService.class), mock(CohortCommunityJpaRepository.class)),
                agentNoteRequestService, editWindow, transactionManager);

        when(permissionService.resolveRole(any(), any())).thenReturn(CommunityRole.STUDENT);

        comment = new PostCommentEntity();
        comment.setId(COMMENT_ID);
        comment.setCohortId(COHORT_ID);
        comment.setPostId(POST_ID);
        comment.setAuthorUserId(AUTHOR_ID);
        comment.setContentText("Original text");
        comment.setHidden(false);
        comment.setDeleted(false);
        comment.setCreatedAt(Instant.now());

        post = new PostEntity();
        post.setId(POST_ID);
        post.setCohortId(COHORT_ID);
        post.setStatus("OPEN");
        post.setDeleted(false);
        post.setContentMarkdown("Post text");

        when(commentRepository.findById(COMMENT_ID)).thenReturn(Optional.of(comment));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(postRepository.lockForumArchived(POST_ID)).thenReturn(Optional.of(false));
    }

    @Test
    @DisplayName("editComment within window updates content and saves entity")
    void editComment_withinWindow_updatesContentAndSetsEditedAt() {
        final UpdateCommentRequest request = new UpdateCommentRequest("Updated text");

        final PostCommentResponse response = service.edit(COMMENT_ID, request, AUTHOR);

        assertThat(response.contentText()).isEqualTo("Updated text");
        verify(commentRepository).save(comment);
        verify(revisionService).record(eq(COHORT_ID), eq(ReportTargetType.COMMENT), eq(COMMENT_ID), eq(AUTHOR_ID), any());
        assertThat(comment.getContentText()).isEqualTo("Updated text");
    }

    @Test
    @DisplayName("editComment with identical content does not save entity nor record revision")
    void editComment_withIdenticalContent_doesNotSaveOrAudit() {
        final UpdateCommentRequest request = new UpdateCommentRequest("Original text");

        final PostCommentResponse response = service.edit(COMMENT_ID, request, AUTHOR);

        assertThat(response.contentText()).isEqualTo("Original text");
        verify(commentRepository, never()).save(any());
        verify(revisionService, never()).record(any(), any(), any(), any(), any());
        verify(agentNoteRequestService, never()).onEditedMessage(any(), any(), any(), any());
    }

    @Test
    @DisplayName("editComment when community is read-only throws CommunityException with 409 Conflict")
    void editComment_whenCommunityReadOnly_throwsConflict() {
        doThrow(CommunityException.communityReadOnly("La comunidad es de solo lectura"))
                .when(permissionService).checkCommunityNotReadOnly(COHORT_ID);

        final UpdateCommentRequest request = new UpdateCommentRequest("Updated text");

        assertThatThrownBy(() -> service.edit(COMMENT_ID, request, AUTHOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    final CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus().value()).isEqualTo(409);
                    assertThat(ce.getType()).isEqualTo(ErrorTypes.COMMUNITY_READ_ONLY);
                });
    }

    @Test
    @DisplayName("editComment after window expires throws CommunityException with EDIT_WINDOW_EXPIRED")
    void editComment_afterWindowExpires_throwsEditWindowExpired() {
        doThrow(CommunityException.editWindowExpired("El plazo para editar ya vencio", 15))
                .when(editWindow).requireOpen(any());

        final UpdateCommentRequest request = new UpdateCommentRequest("Updated text");

        assertThatThrownBy(() -> service.edit(COMMENT_ID, request, AUTHOR))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("vencio")
                .satisfies(ex -> assertThat(((CommunityException) ex).getType()).isEqualTo(ErrorTypes.EDIT_WINDOW_EXPIRED));
    }

    @Test
    @DisplayName("editComment by another user throws CommunityException accessDenied")
    void editComment_byOtherStudent_throwsForbidden() {
        final UpdateCommentRequest request = new UpdateCommentRequest("Updated text");

        assertThatThrownBy(() -> service.edit(COMMENT_ID, request, OTHER_USER))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus().value()).isEqualTo(403));
    }

    @Test
    @DisplayName("editComment on deleted comment throws not found")
    void editComment_onDeletedComment_throwsNotFound() {
        comment.setDeleted(true);
        final UpdateCommentRequest request = new UpdateCommentRequest("Updated text");

        assertThatThrownBy(() -> service.edit(COMMENT_ID, request, AUTHOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus().value()).isEqualTo(404));
    }

    @Test
    @DisplayName("editComment on hidden comment throws conflict")
    void editComment_whenCommentIsHidden_throwsConflict() {
        comment.setHidden(true);
        final UpdateCommentRequest request = new UpdateCommentRequest("Updated text");

        assertThatThrownBy(() -> service.edit(COMMENT_ID, request, AUTHOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus().value()).isEqualTo(409));
    }

    @Test
    @DisplayName("editComment when post is locked throws conflict")
    void editComment_whenPostIsLocked_throwsConflict() {
        post.setStatus("LOCKED");
        final UpdateCommentRequest request = new UpdateCommentRequest("Updated text");

        assertThatThrownBy(() -> service.edit(COMMENT_ID, request, AUTHOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus().value()).isEqualTo(409));
    }

    @Test
    @DisplayName("editComment when forum is archived throws forumArchived conflict")
    void editComment_whenForumIsArchived_throwsConflict() {
        when(postRepository.lockForumArchived(POST_ID)).thenReturn(Optional.of(true));
        final UpdateCommentRequest request = new UpdateCommentRequest("Updated text");

        assertThatThrownBy(() -> service.edit(COMMENT_ID, request, AUTHOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus().value()).isEqualTo(409));
    }
}
