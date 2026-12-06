package ar.edu.utn.frc.tup.p4.community.integration.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentReportEntity;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

class CommunityEventPublisherTest {

    private static final String TOPIC = "community.events";
    private static final String POST_TITLE = "NullPointerException al guardar la entidad";

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID ANSWER_ID = UUID.randomUUID();
    private static final UUID COMMENT_ID = UUID.randomUUID();
    private static final UUID POST_AUTHOR_ID = UUID.randomUUID();
    private static final UUID ANSWER_AUTHOR_ID = UUID.randomUUID();
    private static final UUID OTHER_USER_ID = UUID.randomUUID();

    private OutboxWriter outboxWriter;
    private CommunityEventPublisher publisher;
    private PostEntity post;
    private PostAnswerEntity answer;

    @BeforeEach
    void setUp() {
        outboxWriter = mock(OutboxWriter.class);
        publisher = new CommunityEventPublisher(outboxWriter, mock(CommunityNotificationContext.class));

        post = PostTestFactory.create(POST_ID, COHORT_ID, POST_AUTHOR_ID, "QUESTION", null, false);
        post.setTitle(POST_TITLE);

        answer = new PostAnswerEntity();
        answer.setId(ANSWER_ID);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWER_AUTHOR_ID);
    }

    @Test
    @DisplayName("answerReceived registra COMMUNITY_ANSWER_RECEIVED dirigido al autor de la pregunta")
    void answerReceivedRecordsEventForTheQuestionAuthor() {
        publisher.answerReceived(post, answer);

        Map<String, Object> payload = capturedPayload(POST_AUTHOR_ID.toString(), "COMMUNITY_ANSWER_RECEIVED");

        assertThat(payload).containsExactlyInAnyOrderEntriesOf(Map.of(
                "recipient_user_id", POST_AUTHOR_ID,
                "cohort_id", COHORT_ID,
                "post_id", POST_ID,
                "post_title", POST_TITLE,
                "answer_id", ANSWER_ID,
                "target_type", "ANSWER",
                "target_id", ANSWER_ID,
                "actor_user_id", ANSWER_AUTHOR_ID));
    }

    @Test
    @DisplayName("answerReceived emite el payload con orden de claves deterministico")
    void answerReceivedUsesDeterministicKeyOrder() {
        publisher.answerReceived(post, answer);

        Map<String, Object> payload = capturedPayload(POST_AUTHOR_ID.toString(), "COMMUNITY_ANSWER_RECEIVED");

        assertThat(new ArrayList<>(payload.keySet())).containsExactly(
                "recipient_user_id", "cohort_id", "post_id", "post_title", "answer_id", "target_type", "target_id", "actor_user_id");
    }

    @Test
    @DisplayName("answerReceived no registra nada cuando el que responde es el autor de la pregunta")
    void answerReceivedSkipsSelfNotification() {
        answer.setAuthorUserId(POST_AUTHOR_ID);

        publisher.answerReceived(post, answer);

        verifyNoInteractions(outboxWriter);
    }

    @Test
    @DisplayName("answerReceived no registra nada si la pregunta no tiene autor")
    void answerReceivedSkipsWithoutRecipient() {
        post.setAuthorUserId(null);

        publisher.answerReceived(post, answer);

        verifyNoInteractions(outboxWriter);
    }

    @Test
    @DisplayName("commentReceived registra COMMUNITY_COMMENT_RECEIVED con target_type ANSWER")
    void commentReceivedRecordsEventForTheAnswerAuthor() {
        CommunityEventTarget target = new CommunityEventTarget(COHORT_ID,
                CommunityEventTargetType.ANSWER, ANSWER_ID, POST_AUTHOR_ID, POST_TITLE);

        publisher.commentReceived(comment(ANSWER_AUTHOR_ID), target);

        Map<String, Object> payload = capturedPayload(POST_AUTHOR_ID.toString(), "COMMUNITY_COMMENT_RECEIVED");

        assertThat(payload).containsExactlyInAnyOrderEntriesOf(Map.of(
                "recipient_user_id", POST_AUTHOR_ID,
                "cohort_id", COHORT_ID,
                "post_id", POST_ID,
                "post_title", POST_TITLE,
                "target_type", "ANSWER",
                "target_id", ANSWER_ID,
                "comment_id", COMMENT_ID,
                "actor_user_id", ANSWER_AUTHOR_ID));
    }

    @Test
    @DisplayName("commentReceived registra COMMUNITY_COMMENT_RECEIVED con target_type POST")
    void commentReceivedRecordsEventForThePostAuthor() {
        CommunityEventTarget target = new CommunityEventTarget(COHORT_ID,
                CommunityEventTargetType.POST, POST_ID, POST_AUTHOR_ID, POST_TITLE);

        publisher.commentReceived(comment(ANSWER_AUTHOR_ID), target);

        Map<String, Object> payload = capturedPayload(POST_AUTHOR_ID.toString(), "COMMUNITY_COMMENT_RECEIVED");

        assertThat(payload).containsEntry("target_type", "POST");
        assertThat(payload).containsEntry("target_id", POST_ID);
    }

    @Test
    @DisplayName("commentReceived no registra nada cuando el que comenta es el autor del contenido")
    void commentReceivedSkipsSelfNotification() {
        CommunityEventTarget target = new CommunityEventTarget(COHORT_ID,
                CommunityEventTargetType.POST, POST_ID, POST_AUTHOR_ID, POST_TITLE);

        publisher.commentReceived(comment(POST_AUTHOR_ID), target);

        verifyNoInteractions(outboxWriter);
    }

    @Test
    @DisplayName("answerAccepted registra COMMUNITY_ANSWER_ACCEPTED dirigido al autor de la respuesta")
    void answerAcceptedRecordsEventForTheAnswerAuthor() {
        publisher.answerAccepted(post, answer, POST_AUTHOR_ID);

        Map<String, Object> payload = capturedPayload(ANSWER_AUTHOR_ID.toString(), "COMMUNITY_ANSWER_ACCEPTED");

        assertThat(payload).containsExactlyInAnyOrderEntriesOf(Map.of(
                "recipient_user_id", ANSWER_AUTHOR_ID,
                "cohort_id", COHORT_ID,
                "post_id", POST_ID,
                "post_title", POST_TITLE,
                "answer_id", ANSWER_ID,
                "target_type", "ANSWER",
                "target_id", ANSWER_ID,
                "actor_user_id", POST_AUTHOR_ID));
    }

    @Test
    @DisplayName("answerAccepted no registra nada cuando el autor acepta su propia respuesta")
    void answerAcceptedSkipsSelfNotification() {
        publisher.answerAccepted(post, answer, ANSWER_AUTHOR_ID);

        verifyNoInteractions(outboxWriter);
    }

    @Test
    @DisplayName("contentModerated registra COMMUNITY_CONTENT_MODERATED sin actor_user_id")
    void contentModeratedRecordsEventWithoutActor() {
        CommunityEventTarget target = new CommunityEventTarget(COHORT_ID,
                CommunityEventTargetType.ANSWER, ANSWER_ID, ANSWER_AUTHOR_ID, POST_TITLE);

        publisher.contentModerated(target, "HIDE", "Contenido ofensivo");

        Map<String, Object> payload = capturedPayload(ANSWER_AUTHOR_ID.toString(), "COMMUNITY_CONTENT_MODERATED");

        assertThat(payload).containsExactlyInAnyOrderEntriesOf(Map.of(
                "recipient_user_id", ANSWER_AUTHOR_ID,
                "cohort_id", COHORT_ID,
                "target_type", "ANSWER",
                "target_id", ANSWER_ID,
                "post_title", POST_TITLE,
                "action", "HIDE",
                "action_label", "Ocultamos tu contenido",
                "reason", "Contenido ofensivo"));
        assertThat(payload).doesNotContainKey("actor_user_id");
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "HIDE,Ocultamos tu contenido",
        "RESTORE,Restauramos tu contenido",
        "DUPLICATE,Marcamos tu pregunta como duplicada",
        "FEATURE,Destacamos tu pregunta",
        "CLOSE,Cerramos tu pregunta",
        "REOPEN,Reabrimos tu pregunta",
        "LOCK,Bloqueamos tu publicación",
        "UNLOCK,Desbloqueamos tu publicación"})
    @DisplayName("contentModerated manda action_label en castellano para cada acción de moderación")
    void contentModeratedSendsTheSpanishActionLabel(final String action, final String label) {
        CommunityEventTarget target = new CommunityEventTarget(COHORT_ID,
                CommunityEventTargetType.POST, POST_ID, POST_AUTHOR_ID, POST_TITLE);

        publisher.contentModerated(target, action, "Motivo");

        Map<String, Object> payload = capturedPayload(POST_AUTHOR_ID.toString(), "COMMUNITY_CONTENT_MODERATED");
        assertThat(payload).containsEntry("action", action).containsEntry("action_label", label);
    }

    @Test
    @DisplayName("contentModerated siempre registra porque el payload no trae actor que comparar")
    void contentModeratedAlwaysRecordsBecauseThereIsNoActorToCompare() {
        CommunityEventTarget target = new CommunityEventTarget(COHORT_ID,
                CommunityEventTargetType.COMMENT, COMMENT_ID, OTHER_USER_ID, POST_TITLE);

        publisher.contentModerated(target, "RESTORE", "Se resuelve el reporte");

        capturedPayload(OTHER_USER_ID.toString(), "COMMUNITY_CONTENT_MODERATED");
    }

    @Test
    @DisplayName("contentModerated no registra nada cuando no hay destinatario")
    void contentModeratedSkipsWithoutRecipient() {
        CommunityEventTarget target = new CommunityEventTarget(COHORT_ID,
                CommunityEventTargetType.COMMENT, COMMENT_ID, null, POST_TITLE);

        publisher.contentModerated(target, "RESTORE", "Se resuelve el reporte");

        verifyNoInteractions(outboxWriter);
    }

    @Test
    @DisplayName("reportCreated registra COMMUNITY_REPORT_CREATED dirigido al moderador, sin datos del denunciante")
    void reportCreatedRecordsEventForTheModerator() {
        ContentReportEntity report = report();

        publisher.reportCreated(report, OTHER_USER_ID);

        Map<String, Object> payload = capturedPayload(OTHER_USER_ID.toString(), "COMMUNITY_REPORT_CREATED");
        assertThat(new ArrayList<>(payload.keySet())).containsExactly(
                "recipient_user_id", "cohort_id", "report_id", "target_type", "target_id", "reason", "target_url");
        assertThat(payload).containsExactlyInAnyOrderEntriesOf(Map.of(
                "recipient_user_id", OTHER_USER_ID,
                "cohort_id", COHORT_ID,
                "report_id", report.getId(),
                "target_type", "ANSWER",
                "target_id", ANSWER_ID,
                "reason", "SPAM",
                "target_url", "/courses/" + COHORT_ID + "/community/moderation"));
    }

    @Test
    @DisplayName("reportCreated no avisa al moderador que hizo el reporte")
    void reportCreatedSkipsTheReporter() {
        publisher.reportCreated(report(), ANSWER_AUTHOR_ID);

        verifyNoInteractions(outboxWriter);
    }

    private ContentReportEntity report() {
        ContentReportEntity entity = new ContentReportEntity();
        entity.setId(UUID.randomUUID());
        entity.setCohortId(COHORT_ID);
        entity.setTargetType("ANSWER");
        entity.setTargetId(ANSWER_ID);
        entity.setReporterUserId(ANSWER_AUTHOR_ID);
        entity.setReason("SPAM");
        return entity;
    }

    private PostCommentEntity comment(final UUID authorUserId) {
        PostCommentEntity entity = new PostCommentEntity();
        entity.setId(COMMENT_ID);
        entity.setCohortId(COHORT_ID);
        entity.setPostId(POST_ID);
        entity.setAuthorUserId(authorUserId);
        return entity;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> capturedPayload(final String expectedKey, final String expectedEventType) {
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(outboxWriter).append(eq(TOPIC), eq(expectedKey), eq(expectedEventType), captor.capture(),
                eq(COHORT_ID));
        return captor.getValue();
    }
}
