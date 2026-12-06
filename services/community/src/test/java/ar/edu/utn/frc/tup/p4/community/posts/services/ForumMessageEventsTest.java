package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentMention;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteTrigger;
import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteRequestService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventPublisher;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventTarget;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventTargetType;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ForumMessageEventsTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID ANSWER_ID = UUID.randomUUID();
    private static final UserIdentity USER = new UserIdentity(UUID.randomUUID(), Set.of("STUDENT"));

    private CommunityEventPublisher notifications;
    private AgentNoteRequestService agentNotes;
    private ForumMessageEvents events;
    private PostEntity post;
    private PostAnswerEntity answer;

    @BeforeEach
    void setUp() {
        notifications = mock(CommunityEventPublisher.class);
        agentNotes = mock(AgentNoteRequestService.class);
        events = new ForumMessageEvents(notifications, agentNotes, mock(ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityActivityPublisher.class));
        post = PostTestFactory.createWithStatus(POST_ID, COHORT_ID, UUID.randomUUID(), "QUESTION", null, "OPEN",
                false);
        post.setTitle("Records");
        post.setContentMarkdown("Que es un record?");
        answer = new PostAnswerEntity();
        answer.setId(ANSWER_ID);
        answer.setPostId(POST_ID);
        answer.setContentMarkdown("@agente ayuda");
    }

    @Test
    @DisplayName("Una respuesta nueva avisa al autor y pide la nota con el post como padre")
    void answerCreatedNotifiesAndRequestsANote() {
        events.answerCreated(post, answer, USER, CommunityRole.STUDENT);

        verify(notifications).answerReceived(post, answer);
        ArgumentCaptor<AgentMention> mention = ArgumentCaptor.forClass(AgentMention.class);
        verify(agentNotes).onNewMessage(mention.capture(), eq(USER), eq(CommunityRole.STUDENT));
        assertThat(mention.getValue().trigger()).isEqualTo(AgentNoteTrigger.ANSWER);
        assertThat(mention.getValue().triggerId()).isEqualTo(ANSWER_ID);
        assertThat(mention.getValue().answerId()).isEqualTo(ANSWER_ID);
        assertThat(mention.getValue().text()).isEqualTo("@agente ayuda");
        assertThat(mention.getValue().parentText()).isEqualTo("Que es un record?");
        assertThat(mention.getValue().threadTitle()).isEqualTo("Records");
        assertThat(mention.getValue().postStatus()).isEqualTo("OPEN");
    }

    @Test
    @DisplayName("Editar una respuesta compara con el texto anterior y usa el rol del editor")
    void answerEditedComparesWithPreviousText() {
        events.answerEdited(post, answer, "texto viejo", "MARKDOWN", USER, CommunityRole.STUDENT);

        verify(agentNotes).onEditedMessage(any(AgentMention.class), eq("texto viejo"), eq("MARKDOWN"), eq(USER),
                eq(CommunityRole.STUDENT));
    }

    @Test
    @DisplayName("Aceptar una respuesta solo avisa a su autor")
    void answerAcceptedOnlyNotifies() {
        UUID actor = UUID.randomUUID();

        events.answerAccepted(post, answer, actor);

        verify(notifications).answerAccepted(post, answer, actor);
    }

    @Test
    @DisplayName("Un comentario avisa y pide la nota con el texto que comenta")
    void commentCreatedNotifiesAndRequestsANote() {
        PostCommentEntity comment = new PostCommentEntity();
        comment.setId(UUID.randomUUID());
        comment.setPostId(POST_ID);
        comment.setAnswerId(ANSWER_ID);
        comment.setContentText("@agente explicalo");
        CommunityEventTarget target = new CommunityEventTarget(COHORT_ID, CommunityEventTargetType.ANSWER,
                ANSWER_ID, UUID.randomUUID(), "T");

        events.commentCreated(post, comment, target, "@agente ayuda", USER, CommunityRole.STUDENT);

        verify(notifications).commentReceived(comment, target);
        ArgumentCaptor<AgentMention> mention = ArgumentCaptor.forClass(AgentMention.class);
        verify(agentNotes).onNewMessage(mention.capture(), eq(USER), eq(CommunityRole.STUDENT));
        assertThat(mention.getValue().trigger()).isEqualTo(AgentNoteTrigger.COMMENT);
        assertThat(mention.getValue().commentId()).isEqualTo(comment.getId());
        assertThat(mention.getValue().answerId()).isEqualTo(ANSWER_ID);
        assertThat(mention.getValue().parentText()).isEqualTo("@agente ayuda");
    }
}
