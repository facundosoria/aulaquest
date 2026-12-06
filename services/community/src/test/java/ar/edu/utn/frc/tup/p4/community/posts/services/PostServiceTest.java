package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.dtos.AgentNoteListResponse;
import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteQueryService;
import ar.edu.utn.frc.tup.p4.community.attachments.entities.AttachmentEntity;
import ar.edu.utn.frc.tup.p4.community.attachments.repositories.AttachmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.CanonicalPostResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostDetailResponse;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostCommentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.TagEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.TagJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.storage.AttachmentPreviewUrls;
import ar.edu.utn.frc.tup.p4.community.storage.PresignedUrlDto;
import ar.edu.utn.frc.tup.p4.community.storage.StoragePort;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;

class PostServiceTest {

    private PostJpaRepository postJpaRepository;
    private PostAnswerJpaRepository answerRepository;
    private PostCommentJpaRepository commentRepository;
    private TagJpaRepository tagRepository;
    private AttachmentJpaRepository attachmentRepository;
    private PostSupplementalDataService supplementalDataService;
    private PostVisibilityService postVisibilityService;
    private CohortPermissionService cohortPermissionService;
    private PostThreadVoteService threadVoteService;
    private AgentNoteQueryService agentNoteQueryService;
    private PlatformTransactionManager transactionManager;
    private PostService postService;

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID FORUM_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final UUID CANONICAL_ID = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        postJpaRepository = mock(PostJpaRepository.class);
        answerRepository = mock(PostAnswerJpaRepository.class);
        commentRepository = mock(PostCommentJpaRepository.class);
        attachmentRepository = mock(AttachmentJpaRepository.class);
        tagRepository = mock(TagJpaRepository.class);
        agentNoteQueryService = mock(AgentNoteQueryService.class);
        final StoragePort storagePort = mock(StoragePort.class);
        when(storagePort.presignGet(any(), any(), any())).thenReturn(new PresignedUrlDto("signed", Instant.now()));
        when(storagePort.presignGetInline(any(), any(), any(), any())).thenReturn(new PresignedUrlDto("signed", Instant.now()));
        supplementalDataService = new PostSupplementalDataService(tagRepository, attachmentRepository,
                agentNoteQueryService, new AttachmentPreviewUrls(storagePort));
        postVisibilityService = mock(PostVisibilityService.class);
        cohortPermissionService = mock(CohortPermissionService.class);
        threadVoteService = mock(PostThreadVoteService.class);
        transactionManager = mock(PlatformTransactionManager.class);

        postService = new PostService(
                postJpaRepository,
                answerRepository,
                commentRepository,
                supplementalDataService,
                threadVoteService,
                postVisibilityService,
                cohortPermissionService,
                mock(EditWindow.class),
                new ThreadViewCounter(Duration.ofMinutes(30)),
               
                transactionManager
        );
    }

    private PostEntity createDefaultPost(boolean isDeleted) {
        PostEntity post = PostTestFactory.createWithForum(
                POST_ID, COHORT_ID, FORUM_ID, AUTHOR_ID, "QUESTION", null,
                "Java Question", "Explain records", isDeleted
        );
        post.setScore(10);
        post.setUpvotesCount(12);
        post.setDownvotesCount(2);
        post.setAnswersCount(2);
        post.setViewsCount(100);
        post.setStatus("OPEN");
        return post;
    }

    private PostAnswerEntity createAnswer(UUID id, UUID postId, boolean isAccepted,
                                          boolean isTeacherValidated, int score,
                                          Instant createdAt, boolean isDeleted) {
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(id);
        answer.setPostId(postId);
        answer.setAuthorUserId(UUID.randomUUID());
        answer.setContentMarkdown("Answer content for " + id);
        answer.setAccepted(isAccepted);
        answer.setTeacherValidated(isTeacherValidated);
        answer.setScore(score);
        answer.setCreatedAt(createdAt);
        answer.setDeleted(isDeleted);
        answer.setHidden(false);
        return answer;
    }

    @Test
    @DisplayName("Lanza 404 cuando el post no existe")
    void shouldThrowNotFoundWhenPostDoesNotExist() {
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.empty());

        UserIdentity user = new UserIdentity(USER_ID, Set.of("STUDENT"));
        assertThatThrownBy(() -> postService.getPostThread(POST_ID, 0, 50, user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ce.getMessage()).contains("no encontrada");
                });
    }

    @Test
    @DisplayName("Lanza 404 cuando la visibilidad rechaza el acceso al hilo")
    void shouldThrowNotFoundWhenVisibilityRejectsAccess() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(false);

        UserIdentity user = new UserIdentity(USER_ID, Set.of("STUDENT"));
        assertThatThrownBy(() -> postService.getPostThread(POST_ID, 0, 50, user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                });
    }

    @Test
    @DisplayName("Lanza 404 cuando el usuario no pertenece a la cohorte y no es staff/admin")
    void shouldThrowNotFoundWhenUserHasNoCohortMembershipAndNotStaff() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.NONE);

        UserIdentity user = new UserIdentity(USER_ID, Set.of("STUDENT"));
        assertThatThrownBy(() -> postService.getPostThread(POST_ID, 0, 50, user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                });
    }

    @Test
    @DisplayName("Omite chequeo remoto de membresia para usuarios globales con bypass (ADMIN)")
    void shouldBypassCohortMembershipForAdmin() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postJpaRepository.incrementAndGetViewsCount(POST_ID)).thenReturn(101);
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 50), 0));

        UserIdentity admin = new UserIdentity(USER_ID, Set.of("ADMIN"));
        PostDetailResponse response = postService.getPostThread(POST_ID, 0, 50, admin);

        assertThat(response).isNotNull();
        assertThat(response.id()).isEqualTo(POST_ID);
    }

    private PostDetailResponse threadOfDuplicate(final PostEntity canonical) {
        PostEntity post = createDefaultPost(false);
        post.setStatus("DUPLICATE");
        post.setCanonicalPostId(CANONICAL_ID);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(postJpaRepository.findById(CANONICAL_ID)).thenReturn(Optional.ofNullable(canonical));
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postJpaRepository.incrementAndGetViewsCount(POST_ID)).thenReturn(101);
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 50), 0));
        return postService.getPostThread(POST_ID, 0, 50, new UserIdentity(USER_ID, Set.of("ADMIN")));
    }

    private PostEntity canonicalPost(final String status, final boolean deleted) {
        PostEntity canonical = PostTestFactory.createWithForum(
                CANONICAL_ID, COHORT_ID, FORUM_ID, AUTHOR_ID, "QUESTION", null, "Pregunta original", "x", deleted);
        canonical.setStatus(status);
        return canonical;
    }

    @Test
    @DisplayName("El hilo de una pregunta DUPLICATE expone canonical_post con id y titulo de la original")
    void duplicateThreadExposesCanonicalPost() {
        PostDetailResponse response = threadOfDuplicate(canonicalPost("OPEN", false));

        assertThat(response.canonicalPostId()).isEqualTo(CANONICAL_ID);
        assertThat(response.canonicalPost()).isEqualTo(new CanonicalPostResponse(CANONICAL_ID, "Pregunta original"));
    }

    @Test
    @DisplayName("canonical_post es null si la pregunta no es duplicada")
    void regularThreadHasNoCanonicalPost() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postJpaRepository.incrementAndGetViewsCount(POST_ID)).thenReturn(101);
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 50), 0));

        PostDetailResponse response = postService.getPostThread(
                POST_ID, 0, 50, new UserIdentity(USER_ID, Set.of("ADMIN")));

        assertThat(response.canonicalPost()).isNull();
    }

    @Test
    @DisplayName("canonical_post es null si la original fue borrada o quedo oculta")
    void deletedOrHiddenCanonicalIsNotExposed() {
        assertThat(threadOfDuplicate(canonicalPost("OPEN", true)).canonicalPost()).isNull();
        assertThat(threadOfDuplicate(canonicalPost("HIDDEN", false)).canonicalPost()).isNull();
        assertThat(threadOfDuplicate(null).canonicalPost()).isNull();
    }

    @Test
    @DisplayName("Lanza 404 a un PROFESSOR global que no pertenece a la cohorte (issue #20)")
    void shouldThrowNotFoundWhenGlobalProfessorHasNoCohortMembership() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        // Visible thread: only the membership check can stop a global role.
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 50), 0));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.NONE);

        UserIdentity professor = new UserIdentity(USER_ID, Set.of("PROFESSOR"));
        assertThatThrownBy(() -> postService.getPostThread(POST_ID, 0, 50, professor))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("Devuelve hilo completo con orden de respuestas CA1, vistas atomicas e hijos agrupados")
    void shouldRetrievePostThreadWithFullDetailsAndProperOrder() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postJpaRepository.incrementAndGetViewsCount(POST_ID)).thenReturn(101);

        Instant baseTime = Instant.now();

        // Ans 1: normal, score 5, older
        UUID ans1Id = UUID.randomUUID();
        PostAnswerEntity ans1 = createAnswer(ans1Id, POST_ID, false, false, 5, baseTime.minusSeconds(100), false);

        // Ans 2: teacher validated, score 2
        UUID ans2Id = UUID.randomUUID();
        PostAnswerEntity ans2 = createAnswer(ans2Id, POST_ID, false, true, 2, baseTime.minusSeconds(50), false);

        // Ans 3: score 20, normal
        UUID ans3Id = UUID.randomUUID();
        PostAnswerEntity ans3 = createAnswer(ans3Id, POST_ID, false, false, 20, baseTime.minusSeconds(80), false);

        // Ans 4: accepted, score 0
        UUID ans4Id = UUID.randomUUID();
        PostAnswerEntity ans4 = createAnswer(ans4Id, POST_ID, true, false, 0, baseTime.minusSeconds(10), false);

        List<PostAnswerEntity> orderedAnswers = List.of(ans4, ans2, ans3, ans1);
        Pageable pageable = PageRequest.of(0, 50);
        Page<PostAnswerEntity> answersPage = new PageImpl<>(orderedAnswers, pageable, 4);
        when(answerRepository.findAnswersByPostId(POST_ID, pageable)).thenReturn(answersPage);

        // Direct comment on post
        PostCommentEntity postComment = new PostCommentEntity();
        postComment.setId(UUID.randomUUID());
        postComment.setCohortId(COHORT_ID);
        postComment.setPostId(POST_ID);
        postComment.setContentText("Direct post comment");
        postComment.setAuthorUserId(UUID.randomUUID());
        when(commentRepository.findDirectCommentsByPostId(POST_ID)).thenReturn(List.of(postComment));

        // Child comment on answer ans4
        PostCommentEntity answerComment = new PostCommentEntity();
        answerComment.setId(UUID.randomUUID());
        answerComment.setCohortId(COHORT_ID);
        answerComment.setPostId(POST_ID);
        answerComment.setAnswerId(ans4Id);
        answerComment.setContentText("Comment on ans4");
        answerComment.setAuthorUserId(UUID.randomUUID());
        when(commentRepository.findCommentsByPostIdAndAnswerIds(eq(POST_ID), any()))
                .thenReturn(List.of(answerComment));

        // Tags
        TagEntity tag = new TagEntity();
        tag.setId(UUID.randomUUID());
        tag.setName("Spring");
        tag.setNormalizedName("spring");
        tag.setUsageCount(1);
        when(tagRepository.findByPostId(POST_ID)).thenReturn(List.of(tag));

        // Attachments
        AttachmentEntity attachment = new AttachmentEntity(
                UUID.randomUUID(), POST_ID, "notes.txt", 1024L, "text/plain", "key/s3", AUTHOR_ID
        );
        when(attachmentRepository.findByPostId(POST_ID)).thenReturn(List.of(attachment));

        UserIdentity user = new UserIdentity(USER_ID, Set.of("STUDENT"));
        PostDetailResponse response = postService.getPostThread(POST_ID, 0, 50, user);

        assertThat(response).isNotNull();
        assertThat(response.id()).isEqualTo(POST_ID);
        assertThat(response.title()).isEqualTo("Java Question");
        assertThat(response.viewsCount()).isEqualTo(101);
        verify(postJpaRepository).incrementAndGetViewsCount(POST_ID);

        // Tags and attachments
        assertThat(response.tags()).hasSize(1);
        assertThat(response.tags().get(0).name()).isEqualTo("Spring");
        assertThat(response.tags().get(0).normalizedName()).isEqualTo("spring");
        assertThat(response.tags().get(0).usageCount()).isEqualTo(1);
        assertThat(response.attachments()).hasSize(1);
        assertThat(response.attachments().get(0).filename()).isEqualTo("notes.txt");

        // Direct comments
        assertThat(response.comments()).hasSize(1);
        assertThat(response.comments().get(0).contentText()).isEqualTo("Direct post comment");

        // Answers order
        assertThat(response.answers()).hasSize(4);
        assertThat(response.answers().get(0).answer().id()).isEqualTo(ans4Id);
        assertThat(response.answers().get(1).answer().id()).isEqualTo(ans2Id);
        assertThat(response.answers().get(2).answer().id()).isEqualTo(ans3Id);
        assertThat(response.answers().get(3).answer().id()).isEqualTo(ans1Id);

        // Child comments attached to answer
        assertThat(response.answers().get(0).answer().comments()).hasSize(1);
        assertThat(response.answers().get(0).answer().comments().get(0).contentText()).isEqualTo("Comment on ans4");
        assertThat(response.answers().get(1).answer().comments()).isEmpty();

        // Authors carry their id; PostThreadAuthorService adds the names afterwards (HU-C5.1)
        assertThat(response.author().userId()).isEqualTo(AUTHOR_ID);
        assertThat(response.author().displayName()).isNull();
        assertThat(response.answers().get(0).author().userId()).isEqualTo(ans4.getAuthorUserId());
        assertThat(response.comments().get(0).author().userId()).isNotNull().isEqualTo(postComment.getAuthorUserId());
        assertThat(response.answers().get(0).answer().comments().get(0).author().userId())
                .isEqualTo(answerComment.getAuthorUserId());
    }

    @Test
    @DisplayName("Ofusca content_markdown a null cuando la publicacion tiene soft delete (CA5)")
    void shouldMaskContentMarkdownWhenPostIsSoftDeleted() {
        PostEntity post = createDefaultPost(true); // isDeleted = true
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postJpaRepository.incrementAndGetViewsCount(POST_ID)).thenReturn(101);
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 50), 0));

        AttachmentEntity attachment = new AttachmentEntity(
                UUID.randomUUID(), POST_ID, "notes.txt", 1024L, "text/plain", "key/s3", AUTHOR_ID
        );
        when(attachmentRepository.findByPostId(POST_ID)).thenReturn(List.of(attachment));

        UserIdentity user = new UserIdentity(USER_ID, Set.of("STUDENT"));
        PostDetailResponse response = postService.getPostThread(POST_ID, 0, 50, user);

        assertThat(response.isDeleted()).isTrue();
        assertThat(response.contentMarkdown()).isNull();
        assertThat(response.contentFormat()).isNull();
        assertThat(response.attachments()).isEmpty();
    }

    @Test
    @DisplayName("Ofusca content_markdown a null cuando una respuesta tiene soft delete (CA5)")
    void shouldMaskContentMarkdownWhenAnswerIsSoftDeleted() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postJpaRepository.incrementAndGetViewsCount(POST_ID)).thenReturn(101);

        UUID ansId = UUID.randomUUID();
        PostAnswerEntity deletedAnswer = createAnswer(
                ansId, POST_ID, false, false, 0, Instant.now(), true // isDeleted = true
        );
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any()))
                .thenReturn(new PageImpl<>(List.of(deletedAnswer), PageRequest.of(0, 50), 1));

        UserIdentity user = new UserIdentity(USER_ID, Set.of("STUDENT"));
        PostDetailResponse response = postService.getPostThread(POST_ID, 0, 50, user);

        assertThat(response.answers()).hasSize(1);
        assertThat(response.answers().get(0).answer().isDeleted()).isTrue();
        assertThat(response.answers().get(0).answer().contentMarkdown()).isNull();
        assertThat(response.answers().get(0).answer().contentFormat()).isNull();
    }

    @Test
    @DisplayName("Enmascara contenido de respuestas y comentarios ocultos para no-staff")
    void shouldMaskContentWhenAnswerAndCommentAreHiddenForNonStaff() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postJpaRepository.incrementAndGetViewsCount(POST_ID)).thenReturn(101);

        UUID ansId = UUID.randomUUID();
        PostAnswerEntity hiddenAnswer = createAnswer(
                ansId, POST_ID, false, false, 0, Instant.now(), false
        );
        hiddenAnswer.setHidden(true);
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any()))
                .thenReturn(new PageImpl<>(List.of(hiddenAnswer), PageRequest.of(0, 50), 1));

        PostCommentEntity hiddenComment = new PostCommentEntity();
        hiddenComment.setId(UUID.randomUUID());
        hiddenComment.setCohortId(COHORT_ID);
        hiddenComment.setPostId(POST_ID);
        hiddenComment.setContentText("Secret offensive text");
        hiddenComment.setHidden(true);
        when(commentRepository.findDirectCommentsByPostId(POST_ID)).thenReturn(List.of(hiddenComment));

        UserIdentity student = new UserIdentity(USER_ID, Set.of("STUDENT"));
        PostDetailResponse response = postService.getPostThread(POST_ID, 0, 50, student);

        assertThat(response.answers().get(0).answer().isHidden()).isTrue();
        assertThat(response.answers().get(0).answer().contentMarkdown()).isNull();
        assertThat(response.answers().get(0).answer().contentFormat()).isNull();
        assertThat(response.comments().get(0).isHidden()).isTrue();
        assertThat(response.comments().get(0).contentText()).isNull();
        assertThat(response.comments().get(0).contentFormat()).isNull();
    }

    @Test
    @DisplayName("Muestra contenido de respuestas y comentarios ocultos para staff docente o admin")
    void shouldNotMaskContentWhenAnswerAndCommentAreHiddenForStaff() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postJpaRepository.incrementAndGetViewsCount(POST_ID)).thenReturn(101);

        UUID ansId = UUID.randomUUID();
        PostAnswerEntity hiddenAnswer = createAnswer(
                ansId, POST_ID, false, false, 0, Instant.now(), false
        );
        hiddenAnswer.setHidden(true);
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any()))
                .thenReturn(new PageImpl<>(List.of(hiddenAnswer), PageRequest.of(0, 50), 1));

        PostCommentEntity hiddenComment = new PostCommentEntity();
        hiddenComment.setId(UUID.randomUUID());
        hiddenComment.setCohortId(COHORT_ID);
        hiddenComment.setPostId(POST_ID);
        hiddenComment.setContentText("Staff visible text");
        hiddenComment.setHidden(true);
        when(commentRepository.findDirectCommentsByPostId(POST_ID)).thenReturn(List.of(hiddenComment));

        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.PROFESSOR);
        UserIdentity professor = new UserIdentity(USER_ID, Set.of("PROFESSOR"));
        when(postVisibilityService.seesHiddenContent(professor)).thenReturn(true);
        PostDetailResponse response = postService.getPostThread(POST_ID, 0, 50, professor);

        assertThat(response.answers().get(0).answer().isHidden()).isTrue();
        assertThat(response.answers().get(0).answer().contentMarkdown()).isNotNull();
        assertThat(response.comments().get(0).isHidden()).isTrue();
        assertThat(response.comments().get(0).contentText()).isEqualTo("Staff visible text");
    }

    @Test
    @DisplayName("El autor de una respuesta o comentario oculto ve su propio contenido")
    void shouldNotMaskOwnHiddenContentForItsAuthor() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postJpaRepository.incrementAndGetViewsCount(POST_ID)).thenReturn(101);

        PostAnswerEntity hiddenAnswer = createAnswer(
                UUID.randomUUID(), POST_ID, false, false, 0, Instant.now(), false);
        hiddenAnswer.setAuthorUserId(USER_ID);
        hiddenAnswer.setHidden(true);
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any()))
                .thenReturn(new PageImpl<>(List.of(hiddenAnswer), PageRequest.of(0, 50), 1));

        PostCommentEntity hiddenComment = new PostCommentEntity();
        hiddenComment.setId(UUID.randomUUID());
        hiddenComment.setCohortId(COHORT_ID);
        hiddenComment.setPostId(POST_ID);
        hiddenComment.setAuthorUserId(USER_ID);
        hiddenComment.setContentText("Own hidden comment");
        hiddenComment.setHidden(true);
        when(commentRepository.findDirectCommentsByPostId(POST_ID)).thenReturn(List.of(hiddenComment));

        UserIdentity author = new UserIdentity(USER_ID, Set.of("STUDENT"));
        PostDetailResponse response = postService.getPostThread(POST_ID, 0, 50, author);

        assertThat(response.answers().get(0).answer().isHidden()).isTrue();
        assertThat(response.answers().get(0).answer().contentMarkdown()).isNotNull();
        assertThat(response.comments().get(0).isHidden()).isTrue();
        assertThat(response.comments().get(0).contentText()).isEqualTo("Own hidden comment");
    }

    @Test
    @DisplayName("El alumno moderador ve el contenido de respuestas y comentarios ocultos")
    void shouldNotMaskHiddenContentForStudentModerator() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT_MODERATOR);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postVisibilityService.seesHiddenContent(any(UserIdentity.class))).thenReturn(true);
        when(postJpaRepository.incrementAndGetViewsCount(POST_ID)).thenReturn(101);

        PostAnswerEntity hiddenAnswer = createAnswer(
                UUID.randomUUID(), POST_ID, false, false, 0, Instant.now(), false);
        hiddenAnswer.setHidden(true);
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any()))
                .thenReturn(new PageImpl<>(List.of(hiddenAnswer), PageRequest.of(0, 50), 1));

        PostCommentEntity hiddenComment = new PostCommentEntity();
        hiddenComment.setId(UUID.randomUUID());
        hiddenComment.setCohortId(COHORT_ID);
        hiddenComment.setPostId(POST_ID);
        hiddenComment.setContentText("Moderated text");
        hiddenComment.setHidden(true);
        when(commentRepository.findDirectCommentsByPostId(POST_ID)).thenReturn(List.of(hiddenComment));

        UserIdentity moderator = new UserIdentity(USER_ID, Set.of("STUDENT"));
        PostDetailResponse response = postService.getPostThread(POST_ID, 0, 50, moderator);

        assertThat(response.answers().get(0).answer().isHidden()).isTrue();
        assertThat(response.answers().get(0).answer().contentMarkdown()).isNotNull();
        assertThat(response.comments().get(0).isHidden()).isTrue();
        assertThat(response.comments().get(0).contentText()).isEqualTo("Moderated text");
    }

    @Test
    @DisplayName("Paginacion de respuestas soporta page y size adecuadamente (CA2)")
    void shouldSupportPaginationForAnswers() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postJpaRepository.incrementAndGetViewsCount(POST_ID)).thenReturn(101);

        PostAnswerEntity ans = createAnswer(
                UUID.randomUUID(), POST_ID, false, false, 1, Instant.now(), false
        );
        when(answerRepository.findAnswersByPostId(eq(POST_ID), eq(PageRequest.of(1, 10))))
                .thenReturn(new PageImpl<>(List.of(ans), PageRequest.of(1, 10), 55));

        UserIdentity user = new UserIdentity(USER_ID, Set.of("STUDENT"));
        PostDetailResponse response = postService.getPostThread(POST_ID, 1, 10, user);

        assertThat(response.page()).isEqualTo(1);
        assertThat(response.size()).isEqualTo(10);
        assertThat(response.totalAnswers()).isEqualTo(55L);
        assertThat(response.totalPages()).isEqualTo(6);
    }

    @Test
    @DisplayName("getPostThread counts a reader once and never the author (issue 118)")
    void getPostThreadCountsAReaderOnceAndNeverTheAuthor() {
        PostEntity post = createDefaultPost(false);
        post.setViewsCount(42);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(tagRepository.findByPostId(POST_ID)).thenReturn(List.of());
        when(attachmentRepository.findByPostId(POST_ID)).thenReturn(List.of());
        when(commentRepository.findDirectCommentsByPostId(POST_ID)).thenReturn(List.of());
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any())).thenReturn(new PageImpl<>(List.of()));
        when(postJpaRepository.incrementAndGetViewsCount(POST_ID)).thenReturn(43);

        UserIdentity author = new UserIdentity(post.getAuthorUserId(), Set.of("STUDENT"));
        UserIdentity reader = new UserIdentity(USER_ID, Set.of("STUDENT"));

        assertThat(postService.getPostThread(POST_ID, 0, 50, author).viewsCount()).isEqualTo(42);
        assertThat(postService.getPostThread(POST_ID, 0, 50, reader).viewsCount()).isEqualTo(43);
        assertThat(postService.getPostThread(POST_ID, 0, 50, reader).viewsCount()).isEqualTo(42);
        verify(postJpaRepository, times(1)).incrementAndGetViewsCount(POST_ID);
    }

    @Test
    @DisplayName("getPostThread with trackView=false preserves views count without incrementing")
    void getPostThreadWithoutTrackingViewsPreservesViewsCount() {
        PostEntity post = createDefaultPost(false);
        post.setViewsCount(42);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(tagRepository.findByPostId(POST_ID)).thenReturn(List.of());
        when(attachmentRepository.findByPostId(POST_ID)).thenReturn(List.of());
        when(commentRepository.findDirectCommentsByPostId(POST_ID)).thenReturn(List.of());
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any())).thenReturn(new PageImpl<>(List.of()));

        UserIdentity user = new UserIdentity(USER_ID, Set.of("STUDENT"));
        PostDetailResponse response = postService.getPostThread(POST_ID, 0, 50, user, false);

        assertThat(response).isNotNull();
        assertThat(response.viewsCount()).isEqualTo(42);
        verify(postJpaRepository, never()).incrementAndGetViewsCount(POST_ID);
    }

    @Test
    @DisplayName("getPostThread mapea my_vote del post y de las respuestas por lote")
    void shouldMapMyVoteForPostAndAnswersInThread() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(tagRepository.findByPostId(POST_ID)).thenReturn(List.of());
        when(attachmentRepository.findByPostId(POST_ID)).thenReturn(List.of());
        when(commentRepository.findDirectCommentsByPostId(POST_ID)).thenReturn(List.of());

        UUID ans1Id = UUID.randomUUID();
        PostAnswerEntity ans1 = createAnswer(ans1Id, POST_ID, false, false, 5, Instant.now(), false);
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any()))
                .thenReturn(new PageImpl<>(List.of(ans1), PageRequest.of(0, 50), 1));

        when(threadVoteService.getPostVote(POST_ID, USER_ID)).thenReturn(1);
        when(threadVoteService.getAnswerVotes(USER_ID, List.of(ans1Id))).thenReturn(Map.of(ans1Id, -1));

        UserIdentity user = new UserIdentity(USER_ID, Set.of("STUDENT"));
        PostDetailResponse response = postService.getPostThread(POST_ID, 0, 50, user, false);

        assertThat(response).isNotNull();
        assertThat(response.myVote()).isEqualTo(1);
        assertThat(response.answers()).hasSize(1);
        assertThat(response.answers().get(0).answer().myVote()).isEqualTo(-1);
    }

    private PostEntity stubReadableThread() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(tagRepository.findByPostId(POST_ID)).thenReturn(List.of());
        when(attachmentRepository.findByPostId(POST_ID)).thenReturn(List.of());
        when(commentRepository.findDirectCommentsByPostId(POST_ID)).thenReturn(List.of());
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any())).thenReturn(new PageImpl<>(List.of()));
        return post;
    }

    @Test
    @DisplayName("getPostThread resuelve el rol y la visibilidad antes de abrir la transaccion (issue 111)")
    void getPostThreadChecksAccessBeforeOpeningTheTransaction() {
        stubReadableThread();

        postService.getPostThread(POST_ID, 0, 50, new UserIdentity(USER_ID, Set.of("STUDENT")), false);

        InOrder order = inOrder(cohortPermissionService, postVisibilityService, transactionManager, answerRepository);
        order.verify(cohortPermissionService).resolveRole(eq(COHORT_ID), any(UserIdentity.class));
        order.verify(postVisibilityService).canViewPostThread(any(), any());
        order.verify(transactionManager).getTransaction(any());
        order.verify(answerRepository).findAnswersByPostId(eq(POST_ID), any());
    }

    @Test
    @DisplayName("getPostThread no abre la transaccion cuando el acceso se rechaza")
    void getPostThreadOpensNoTransactionWhenAccessIsRejected() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.NONE);

        UserIdentity user = new UserIdentity(USER_ID, Set.of("STUDENT"));
        assertThatThrownBy(() -> postService.getPostThread(POST_ID, 0, 50, user))
                .isInstanceOf(CommunityException.class);

        verify(transactionManager, never()).getTransaction(any());
    }

    @Test
    @DisplayName("getPostThread responde 404 si la publicacion desaparece entre el acceso y la lectura")
    void getPostThreadReturnsNotFoundWhenThePostVanishesBeforeTheRead() {
        PostEntity post = stubReadableThread();
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post), Optional.empty());

        UserIdentity user = new UserIdentity(USER_ID, Set.of("STUDENT"));
        assertThatThrownBy(() -> postService.getPostThread(POST_ID, 0, 50, user, false))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("getPostThread responde 409 si la publicacion cambio de cohorte despues de autorizar")
    void getPostThreadConflictsWhenThePostChangedCohort() {
        PostEntity post = stubReadableThread();
        PostEntity moved = PostTestFactory.createWithForum(POST_ID, UUID.randomUUID(), FORUM_ID, AUTHOR_ID,
                "QUESTION", null, "Java Question", "Explain records", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post), Optional.of(moved));

        UserIdentity user = new UserIdentity(USER_ID, Set.of("STUDENT"));
        assertThatThrownBy(() -> postService.getPostThread(POST_ID, 0, 50, user, false))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(answerRepository, never()).findAnswersByPostId(any(), any());
    }

    @Test
    @DisplayName("getPostThread responde 404 si moderacion oculto la publicacion despues de autorizar")
    void getPostThreadReturnsNotFoundWhenModerationHidesThePostBeforeTheRead() {
        PostEntity post = stubReadableThread();
        when(postVisibilityService.hidesFrom(eq(post), any())).thenReturn(true);

        UserIdentity user = new UserIdentity(USER_ID, Set.of("STUDENT"));
        assertThatThrownBy(() -> postService.getPostThread(POST_ID, 0, 50, user, false))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(answerRepository, never()).findAnswersByPostId(any(), any());
    }

    @Test
    @DisplayName("getAgentNotes resuelve el rol y la visibilidad antes de abrir la transaccion (issue 111)")
    void getAgentNotesChecksAccessBeforeOpeningTheTransaction() {
        PostEntity post = stubReadableThread();
        when(agentNoteQueryService.notesFor(eq(post), any())).thenReturn(List.of());

        AgentNoteListResponse response = postService.getAgentNotes(POST_ID, new UserIdentity(USER_ID, Set.of("STUDENT")));

        assertThat(response.items()).isEmpty();
        InOrder order = inOrder(cohortPermissionService, postVisibilityService, transactionManager,
                agentNoteQueryService);
        order.verify(cohortPermissionService).resolveRole(eq(COHORT_ID), any(UserIdentity.class));
        order.verify(postVisibilityService).canViewPostThread(any(), any());
        order.verify(transactionManager).getTransaction(any());
        order.verify(agentNoteQueryService).notesFor(eq(post), any());
    }

    @Test
    @DisplayName("requireThreadAccess resuelve rol y visibilidad sin abrir la transaccion")
    void requireThreadAccessChecksAccessWithoutATransaction() {
        stubReadableThread();

        postService.requireThreadAccess(POST_ID, new UserIdentity(USER_ID, Set.of("STUDENT")));

        verify(cohortPermissionService).resolveRole(eq(COHORT_ID), any(UserIdentity.class));
        verify(postVisibilityService).canViewPostThread(any(), any());
        verify(transactionManager, never()).getTransaction(any());
    }

    @Test
    @DisplayName("requireThreadAccess responde 404 cuando el usuario no puede leer el hilo")
    void requireThreadAccessRejectsWhoCannotReadTheThread() {
        PostEntity post = stubReadableThread();
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(false);

        UserIdentity user = new UserIdentity(USER_ID, Set.of("STUDENT"));
        assertThatThrownBy(() -> postService.requireThreadAccess(POST_ID, user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("El hilo expone forum_archived segun el estado del foro")
    void threadExposesForumArchived() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postJpaRepository.incrementAndGetViewsCount(POST_ID)).thenReturn(101);
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 50), 0));
        UserIdentity admin = new UserIdentity(USER_ID, Set.of("ADMIN"));

        assertThat(postService.getPostThread(POST_ID, 0, 50, admin).forumArchived()).isFalse();

        when(postJpaRepository.findForumArchived(POST_ID)).thenReturn(Optional.of(true));
        assertThat(postService.getPostThread(POST_ID, 0, 50, admin).forumArchived()).isTrue();
    }


    @Test
    @DisplayName("getPostThread: respuesta borrada u oculta no expone adjuntos a usuarios no autorizados")
    void getPostThreadFiltersAttachmentsOnDeletedOrHiddenAnswer() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postJpaRepository.incrementAndGetViewsCount(POST_ID)).thenReturn(101);

        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(AUTHOR_ID);
        answer.setContentMarkdown("Respuesta");
        answer.setDeleted(true);
        answer.setHidden(false);

        when(answerRepository.findAnswersByPostId(eq(POST_ID), any()))
                .thenReturn(new PageImpl<>(List.of(answer), PageRequest.of(0, 50), 1));

        AttachmentEntity attachment = new AttachmentEntity(
                UUID.randomUUID(), POST_ID, "answer.pdf", 1024L, "application/pdf", "s3/key", AUTHOR_ID);
        attachment.setAnswerId(answerId);
        when(attachmentRepository.findByAnswerIdIn(any())).thenReturn(List.of(attachment));

        UserIdentity student = new UserIdentity(USER_ID, Set.of("STUDENT"));
        PostDetailResponse response = postService.getPostThread(POST_ID, 0, 50, student);

        assertThat(response.answers().get(0).answer().attachments()).isEmpty();
    }

    @Test
    @DisplayName("getPostThread: comentario borrado u oculto no expone adjuntos a usuarios no autorizados")
    void getPostThreadFiltersAttachmentsOnDeletedOrHiddenComment() {
        PostEntity post = createDefaultPost(false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postJpaRepository.incrementAndGetViewsCount(POST_ID)).thenReturn(101);
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 50), 0));

        UUID commentId = UUID.randomUUID();
        PostCommentEntity comment = new PostCommentEntity();
        comment.setId(commentId);
        comment.setCohortId(COHORT_ID);
        comment.setPostId(POST_ID);
        comment.setAuthorUserId(AUTHOR_ID);
        comment.setContentText("Comentario");
        comment.setDeleted(true);
        comment.setHidden(false);

        when(commentRepository.findDirectCommentsByPostId(POST_ID)).thenReturn(List.of(comment));

        AttachmentEntity attachment = new AttachmentEntity(
                UUID.randomUUID(), POST_ID, "comment.pdf", 1024L, "application/pdf", "s3/key", AUTHOR_ID);
        attachment.setCommentId(commentId);
        when(attachmentRepository.findByCommentIdIn(any())).thenReturn(List.of(attachment));

        UserIdentity student = new UserIdentity(USER_ID, Set.of("STUDENT"));
        PostDetailResponse response = postService.getPostThread(POST_ID, 0, 50, student);

        assertThat(response.comments().get(0).attachments()).isEmpty();
    }

    @Test
    @DisplayName("Expone content_format del post, de las respuestas y de los comentarios")
    void shouldExposeTheContentFormatOfEveryPart() {
        PostEntity post = createDefaultPost(false);
        post.setContentFormat("HTML");
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any(UserIdentity.class)))
                .thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postJpaRepository.incrementAndGetViewsCount(POST_ID)).thenReturn(101);

        PostAnswerEntity answer = createAnswer(UUID.randomUUID(), POST_ID, false, false, 0, Instant.now(), false);
        answer.setContentFormat("HTML");
        when(answerRepository.findAnswersByPostId(eq(POST_ID), any()))
                .thenReturn(new PageImpl<>(List.of(answer), PageRequest.of(0, 50), 1));

        PostCommentEntity legacy = new PostCommentEntity();
        legacy.setId(UUID.randomUUID());
        legacy.setCohortId(COHORT_ID);
        legacy.setPostId(POST_ID);
        legacy.setContentText("comentario viejo *literal*");
        legacy.setContentFormat("TEXT");
        PostCommentEntity fresh = new PostCommentEntity();
        fresh.setId(UUID.randomUUID());
        fresh.setCohortId(COHORT_ID);
        fresh.setPostId(POST_ID);
        fresh.setContentText("comentario **nuevo**");
        when(commentRepository.findDirectCommentsByPostId(POST_ID)).thenReturn(List.of(legacy, fresh));

        PostDetailResponse response = postService.getPostThread(POST_ID, 0, 50,
                new UserIdentity(USER_ID, Set.of("STUDENT")));

        assertThat(response.contentFormat()).isEqualTo("HTML");
        assertThat(response.answers().get(0).answer().contentFormat()).isEqualTo("HTML");
        assertThat(response.comments()).extracting(PostCommentResponse::contentFormat)
                .containsExactly("TEXT", "MARKDOWN");
    }
}
