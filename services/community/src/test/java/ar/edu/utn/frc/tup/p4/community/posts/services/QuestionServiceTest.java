package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentMention;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteTrigger;
import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteRequestService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.forums.services.TagService;
import ar.edu.utn.frc.tup.p4.community.posts.domain.ForumPostingContext;
import ar.edu.utn.frc.tup.p4.community.posts.domain.PostInsertCommand;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateQuestionRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.QuestionResponse;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.QuestionRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

/**
 * Unit tests for {@link QuestionService}.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class QuestionServiceTest {

    private static final UUID FORUM_ID = UUID.randomUUID();
    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID ORGANIZATION_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();

    @Mock
    private QuestionRepository repository;

    @Mock
    private TagService tagService;

    @Mock
    private CohortPermissionService permissionService;

    @Mock
    private ChallengeResolutionValidator resolutionValidator;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private AgentNoteRequestService agentNotes;

    private QuestionService service;
    private GatewayPrincipal caller;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient()
                .when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        service = new QuestionService(repository, tagService, permissionService,
                resolutionValidator, transactionManager, agentNotes);
        caller = GatewayPrincipal.person(USER_ID, ORGANIZATION_ID, Set.of("STUDENT"));
    }

    @Test
    @DisplayName("Publishes standard QUESTION without calling resolution validator")
    void publishesQuestionWithoutResolutionValidator() {
        final CreateQuestionRequest request = new CreateQuestionRequest(
                "How to configure Spring Boot?", "Detailed explanation",
                List.of("spring", "java"), "QUESTION", null);

        final ForumPostingContext context = new ForumPostingContext(COHORT_ID, false, false);
        when(repository.findForum(FORUM_ID)).thenReturn(Optional.of(context));
        when(permissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(repository.lockForum(FORUM_ID)).thenReturn(Optional.of(context));

        final QuestionResponse expected = new QuestionResponse(UUID.randomUUID(), FORUM_ID, COHORT_ID,
                USER_ID, "QUESTION", null, request.title(), request.contentMarkdown(), "OPEN",
                List.of(), 0, 0, Instant.now());
        when(repository.created(any())).thenReturn(expected);

        final QuestionResponse actual = service.create(FORUM_ID, request, caller);

        assertThat(actual).isNotNull();
        verifyNoInteractions(resolutionValidator);

        final ArgumentCaptor<PostInsertCommand> captor = ArgumentCaptor.forClass(PostInsertCommand.class);
        verify(repository).insert(captor.capture());
        final PostInsertCommand command = captor.getValue();
        assertThat(command.postType()).isEqualTo("QUESTION");
        assertThat(command.challengeId()).isNull();
        assertThat(command.authorRoleName()).isEqualTo("STUDENT");
        assertThat(command.contentFormat()).isEqualTo("MARKDOWN");
        verify(tagService).assignToPost(eq(command.postId()), eq(request.tags()));

        final ArgumentCaptor<AgentMention> mention = ArgumentCaptor.forClass(AgentMention.class);
        verify(agentNotes).onNewMessage(mention.capture(), any(), eq(CommunityRole.STUDENT));
        assertThat(mention.getValue().textFormat()).isEqualTo("MARKDOWN");
        assertThat(mention.getValue().trigger()).isEqualTo(AgentNoteTrigger.POST);
        assertThat(mention.getValue().triggerId()).isEqualTo(command.postId());
        assertThat(mention.getValue().postType()).isEqualTo("QUESTION");
        assertThat(mention.getValue().threadTitle()).isEqualTo(request.title());
        assertThat(mention.getValue().text()).isEqualTo(request.contentMarkdown());
    }

    @Test
    @DisplayName("Publishes QUESTION with empty tags list")
    void publishesQuestionWithEmptyTagsList() {
        final CreateQuestionRequest request = new CreateQuestionRequest(
                "Question with no tags provided", "Detailed body text",
                List.of(), "QUESTION", null);

        final ForumPostingContext context = new ForumPostingContext(COHORT_ID, false, false);
        when(repository.findForum(FORUM_ID)).thenReturn(Optional.of(context));
        when(permissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(repository.lockForum(FORUM_ID)).thenReturn(Optional.of(context));

        final QuestionResponse expected = new QuestionResponse(UUID.randomUUID(), FORUM_ID, COHORT_ID,
                USER_ID, "QUESTION", null, request.title(), request.contentMarkdown(), "OPEN",
                List.of(), 0, 0, Instant.now());
        when(repository.created(any())).thenReturn(expected);

        final QuestionResponse actual = service.create(FORUM_ID, request, caller);

        assertThat(actual).isNotNull();
        final ArgumentCaptor<PostInsertCommand> captor = ArgumentCaptor.forClass(PostInsertCommand.class);
        verify(repository).insert(captor.capture());
        verify(tagService).assignToPost(eq(captor.getValue().postId()), eq(List.of()));
    }

    @Test
    @DisplayName("Publishes CHALLENGE_RESOLUTION when validation passes")
    void publishesChallengeResolutionWhenValidationPasses() {
        final CreateQuestionRequest request = new CreateQuestionRequest(
                "My solution to Challenge 1", "Detailed solution markdown",
                List.of("challenge", "java"), "CHALLENGE_RESOLUTION", CHALLENGE_ID);

        final ForumPostingContext context = new ForumPostingContext(COHORT_ID, false, false);
        when(repository.findForum(FORUM_ID)).thenReturn(Optional.of(context));
        when(permissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(repository.lockForum(FORUM_ID)).thenReturn(Optional.of(context));

        final QuestionResponse expected = new QuestionResponse(UUID.randomUUID(), FORUM_ID, COHORT_ID,
                USER_ID, "CHALLENGE_RESOLUTION", CHALLENGE_ID, request.title(),
                request.contentMarkdown(), "OPEN", List.of(), 0, 0, Instant.now());
        when(repository.created(any())).thenReturn(expected);

        final QuestionResponse actual = service.create(FORUM_ID, request, caller);

        assertThat(actual).isNotNull();
        verify(resolutionValidator).validateResolutionPublication(
                CHALLENGE_ID, COHORT_ID, USER_ID, ORGANIZATION_ID, CommunityRole.STUDENT);

        final ArgumentCaptor<PostInsertCommand> captor = ArgumentCaptor.forClass(PostInsertCommand.class);
        verify(repository).insert(captor.capture());
        final PostInsertCommand command = captor.getValue();
        assertThat(command.postType()).isEqualTo("CHALLENGE_RESOLUTION");
        assertThat(command.challengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(command.authorRoleName()).isEqualTo("STUDENT");
    }

    @Test
    @DisplayName("Aborts and does not insert post when resolution validation fails")
    void abortsWhenResolutionValidationFails() {
        final CreateQuestionRequest request = new CreateQuestionRequest(
                "My solution to Challenge 1", "Detailed solution markdown",
                List.of("challenge"), "CHALLENGE_RESOLUTION", CHALLENGE_ID);

        final ForumPostingContext context = new ForumPostingContext(COHORT_ID, false, false);
        when(repository.findForum(FORUM_ID)).thenReturn(Optional.of(context));
        when(permissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);

        doThrow(CommunityException.resolutionNotAllowedYet("Cannot publish yet"))
                .when(resolutionValidator)
                .validateResolutionPublication(
                        CHALLENGE_ID, COHORT_ID, USER_ID, ORGANIZATION_ID, CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.create(FORUM_ID, request, caller))
                .isInstanceOf(CommunityException.class)
                .hasMessage("Cannot publish yet");

        verify(repository, never()).lockForum(any());
        verify(repository, never()).insert(any(PostInsertCommand.class));
        verifyNoInteractions(tagService);
    }

    @Test
    @DisplayName("Rejects publication when community is read-only")
    void rejectsPublicationWhenCommunityIsReadOnly() {
        final CreateQuestionRequest request = new CreateQuestionRequest(
                "My title for post", "Content markdown", List.of("tag"), "QUESTION", null);

        final ForumPostingContext unlocked = new ForumPostingContext(COHORT_ID, false, false);
        final ForumPostingContext readOnlyContext = new ForumPostingContext(COHORT_ID, false, true);

        when(repository.findForum(FORUM_ID)).thenReturn(Optional.of(unlocked));
        when(permissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(repository.lockForum(FORUM_ID)).thenReturn(Optional.of(readOnlyContext));

        assertThatThrownBy(() -> service.create(FORUM_ID, request, caller))
                .isInstanceOf(CommunityException.class)
                .hasMessage("Cannot publish in a read-only community");

        verify(repository, never()).insert(any(PostInsertCommand.class));
    }

    @Test
    @DisplayName("Publishes an HTML QUESTION and passes the format to the insert and to the mention")
    void publishesHtmlQuestion() {
        final CreateQuestionRequest request = new CreateQuestionRequest(
                "How to configure Spring Boot?", "<p>Detailed explanation</p>",
                List.of(), "QUESTION", null, "HTML");
        final ForumPostingContext context = new ForumPostingContext(COHORT_ID, false, false);
        when(repository.findForum(FORUM_ID)).thenReturn(Optional.of(context));
        when(permissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(repository.lockForum(FORUM_ID)).thenReturn(Optional.of(context));
        when(repository.created(any())).thenReturn(new QuestionResponse(UUID.randomUUID(), FORUM_ID, COHORT_ID,
                USER_ID, "QUESTION", null, request.title(), request.contentMarkdown(), "OPEN",
                List.of(), 0, 0, Instant.now(), "HTML"));

        final QuestionResponse actual = service.create(FORUM_ID, request, caller);

        assertThat(actual.contentFormat()).isEqualTo("HTML");
        final ArgumentCaptor<PostInsertCommand> captor = ArgumentCaptor.forClass(PostInsertCommand.class);
        verify(repository).insert(captor.capture());
        assertThat(captor.getValue().contentFormat()).isEqualTo("HTML");
        final ArgumentCaptor<AgentMention> mention = ArgumentCaptor.forClass(AgentMention.class);
        verify(agentNotes).onNewMessage(mention.capture(), any(), eq(CommunityRole.STUDENT));
        assertThat(mention.getValue().textFormat()).isEqualTo("HTML");
    }
}
