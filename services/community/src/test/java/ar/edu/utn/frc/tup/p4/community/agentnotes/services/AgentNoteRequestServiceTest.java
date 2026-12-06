package ar.edu.utn.frc.tup.p4.community.agentnotes.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentMention;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteTrigger;
import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventPublisher;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

class AgentNoteRequestServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID ANSWER_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UserIdentity STUDENT = new UserIdentity(USER_ID, Set.of("STUDENT"));

    private PostAgentNoteJpaRepository notes;
    private CohortPermissionService permissionService;
    private CommunityEventPublisher publisher;
    private AgentNoteRequestService service;

    @BeforeEach
    void setUp() {
        notes = mock(PostAgentNoteJpaRepository.class);
        permissionService = mock(CohortPermissionService.class);
        publisher = mock(CommunityEventPublisher.class);
        service = new AgentNoteRequestService(notes, permissionService, publisher, 3);
        when(permissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(notes.insertPendingIfAbsent(any())).thenReturn(true);
    }

    private static AgentMention answerMention(final String postType, final String status, final String text) {
        return new AgentMention(COHORT_ID, POST_ID, postType, status, "Titulo", AgentNoteTrigger.ANSWER,
                ANSWER_ID, ANSWER_ID, null, text, "Pregunta");
    }

    @Test
    @DisplayName("Una respuesta nueva con @agente crea una nota PENDING y emite el evento")
    void newMentionCreatesPendingNote() {
        AgentMention mention = answerMention("QUESTION", "OPEN", "@agente ¿esto esta bien?");

        boolean created = service.onNewMessage(mention, STUDENT, null);

        assertThat(created).isTrue();
        ArgumentCaptor<PostAgentNoteEntity> saved = ArgumentCaptor.forClass(PostAgentNoteEntity.class);
        verify(notes).insertPendingIfAbsent(saved.capture());
        PostAgentNoteEntity note = saved.getValue();
        assertThat(note.getStatus()).isEqualTo("PENDING");
        assertThat(note.getTriggerType()).isEqualTo("ANSWER");
        assertThat(note.getTriggerId()).isEqualTo(ANSWER_ID);
        assertThat(note.getAnswerId()).isEqualTo(ANSWER_ID);
        assertThat(note.getCohortId()).isEqualTo(COHORT_ID);
        assertThat(note.getRequestedByUserId()).isEqualTo(USER_ID);
        verify(publisher).agentMentioned(note, mention, "student");
    }

    @Test
    @DisplayName("Sin @agente no se crea nada ni se consulta la base")
    void withoutMentionDoesNothing() {
        assertThat(service.onNewMessage(answerMention("QUESTION", "OPEN", "sin mencion"), STUDENT, null)).isFalse();

        verify(notes, never()).insertPendingIfAbsent(any());
        verify(notes, never()).countRequestsInWindow(any(), any(), any());
    }

    @Test
    @DisplayName("Un post CHALLENGE_RESOLUTION nunca llama al agente")
    void challengeResolutionNeverCallsTheAgent() {
        assertThat(service.onNewMessage(
                answerMention("CHALLENGE_RESOLUTION", "OPEN", "@agente ¿esta bien?"), STUDENT, null)).isFalse();

        verify(notes, never()).insertPendingIfAbsent(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"LOCKED", "CLOSED", "HIDDEN"})
    @DisplayName("Un hilo bloqueado, cerrado u oculto no llama al agente")
    void closedThreadsDoNotCallTheAgent(final String status) {
        assertThat(service.onNewMessage(answerMention("QUESTION", status, "@agente hola"), STUDENT, null)).isFalse();

        verify(notes, never()).insertPendingIfAbsent(any());
        verify(publisher, never()).agentMentioned(any(), any(), anyString());
    }

    @Test
    @DisplayName("Si el mensaje ya tiene una nota PENDING no emite otro evento")
    void onePendingNotePerMessage() {
        when(notes.insertPendingIfAbsent(any())).thenReturn(false);

        assertThat(service.onNewMessage(answerMention("QUESTION", "OPEN", "@agente"), STUDENT, null)).isFalse();

        verify(publisher, never()).agentMentioned(any(), any(), anyString());
    }

    @Test
    @DisplayName("Al llegar al limite guarda una nota LIMITED con rate_limited y no publica el evento")
    void rateLimitStoresALimitedNoteAndPublishesNothing() {
        when(notes.countRequestsInWindow(eq(POST_ID), eq(USER_ID), any())).thenReturn(3L);
        when(notes.insertRateLimitedIfAbsent(any())).thenReturn(true);

        assertThat(service.onNewMessage(answerMention("QUESTION", "OPEN", "@agente"), STUDENT, null)).isFalse();

        ArgumentCaptor<PostAgentNoteEntity> saved = ArgumentCaptor.forClass(PostAgentNoteEntity.class);
        verify(notes).insertRateLimitedIfAbsent(saved.capture());
        PostAgentNoteEntity note = saved.getValue();
        assertThat(note.getStatus()).isEqualTo("LIMITED");
        assertThat(note.isRateLimited()).isTrue();
        assertThat(note.getTriggerType()).isEqualTo("ANSWER");
        assertThat(note.getTriggerId()).isEqualTo(ANSWER_ID);
        assertThat(note.getAnswerId()).isEqualTo(ANSWER_ID);
        assertThat(note.getCohortId()).isEqualTo(COHORT_ID);
        assertThat(note.getPostId()).isEqualTo(POST_ID);
        assertThat(note.getRequestedByUserId()).isEqualTo(USER_ID);
        verify(notes, never()).insertPendingIfAbsent(any());
        verify(publisher, never()).agentMentioned(any(), any(), anyString());
    }

    @Test
    @DisplayName("Por debajo del limite crea la nota PENDING y no marca rate_limited")
    void belowTheLimitTheNoteIsPendingAndNotRateLimited() {
        when(notes.countRequestsInWindow(eq(POST_ID), eq(USER_ID), any())).thenReturn(2L);

        assertThat(service.onNewMessage(answerMention("QUESTION", "OPEN", "@agente"), STUDENT, null)).isTrue();

        ArgumentCaptor<PostAgentNoteEntity> saved = ArgumentCaptor.forClass(PostAgentNoteEntity.class);
        verify(notes).insertPendingIfAbsent(saved.capture());
        assertThat(saved.getValue().isRateLimited()).isFalse();
        verify(notes, never()).insertRateLimitedIfAbsent(any());
    }

    @Test
    @DisplayName("Si el mensaje ya tiene su nota LIMITED por limite, repetir el pedido no falla ni publica")
    void rateLimitedNoteAlreadyStoredIsNotStoredTwice() {
        when(notes.countRequestsInWindow(eq(POST_ID), eq(USER_ID), any())).thenReturn(3L);
        when(notes.insertRateLimitedIfAbsent(any())).thenReturn(false);

        assertThat(service.onNewMessage(answerMention("QUESTION", "OPEN", "@agente"), STUDENT, null)).isFalse();

        verify(publisher, never()).agentMentioned(any(), any(), anyString());
    }

    @Test
    @DisplayName("Una edicion que agrega @agente pasado el limite guarda la nota LIMITED y no publica")
    void editAddingMentionPastTheLimitStoresALimitedNote() {
        when(notes.countRequestsInWindow(eq(POST_ID), eq(USER_ID), any())).thenReturn(3L);
        when(notes.insertRateLimitedIfAbsent(any())).thenReturn(true);

        assertThat(service.onEditedMessage(answerMention("QUESTION", "OPEN", "ahora si @agente"),
                "antes sin mencion", STUDENT, CommunityRole.STUDENT)).isFalse();

        ArgumentCaptor<PostAgentNoteEntity> saved = ArgumentCaptor.forClass(PostAgentNoteEntity.class);
        verify(notes).insertRateLimitedIfAbsent(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo("LIMITED");
        assertThat(saved.getValue().isRateLimited()).isTrue();
        verify(notes, never()).insertPendingIfAbsent(any());
        verify(publisher, never()).agentMentioned(any(), any(), anyString());
    }

    @Test
    @DisplayName("Un post CHALLENGE_RESOLUTION no guarda ni la nota LIMITED aunque este al limite")
    void challengeResolutionStoresNoLimitedNote() {
        when(notes.countRequestsInWindow(eq(POST_ID), eq(USER_ID), any())).thenReturn(3L);

        assertThat(service.onNewMessage(
                answerMention("CHALLENGE_RESOLUTION", "OPEN", "@agente"), STUDENT, null)).isFalse();

        verify(notes, never()).insertRateLimitedIfAbsent(any());
        verify(notes, never()).countRequestsInWindow(any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"LOCKED", "CLOSED", "HIDDEN"})
    @DisplayName("Un hilo cerrado no guarda la nota LIMITED aunque este al limite")
    void closedThreadStoresNoLimitedNote(final String status) {
        when(notes.countRequestsInWindow(eq(POST_ID), eq(USER_ID), any())).thenReturn(3L);

        assertThat(service.onNewMessage(answerMention("QUESTION", status, "@agente"), STUDENT, null)).isFalse();

        verify(notes, never()).insertRateLimitedIfAbsent(any());
    }

    @Test
    @DisplayName("El conteo del limite usa la consulta que deja afuera las notas rate_limited")
    void windowCountIsAskedWithTheExcludingQuery() {
        service.onNewMessage(answerMention("QUESTION", "OPEN", "@agente"), STUDENT, null);

        verify(notes).countRequestsInWindow(eq(POST_ID), eq(USER_ID), any());
    }

    @Test
    @DisplayName("Sin identidad de usuario no se crea la nota")
    void requiresAUser() {
        assertThat(service.onNewMessage(answerMention("QUESTION", "OPEN", "@agente"), null, null)).isFalse();
        assertThat(service.onNewMessage(answerMention("QUESTION", "OPEN", "@agente"),
                new UserIdentity(null, Set.of()), null)).isFalse();

        verify(notes, never()).insertPendingIfAbsent(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR", "PROFESSOR", "PROFESSOR_READ_ONLY"})
    @DisplayName("Los roles docentes y de gestion viajan como teacher")
    void teachingRolesAreSentAsTeacher(final String role) {
        AgentMention mention = answerMention("QUESTION", null, "@agente");

        service.onNewMessage(mention, STUDENT, CommunityRole.valueOf(role));

        verify(publisher).agentMentioned(any(), eq(mention), eq("teacher"));
        verify(permissionService, never()).resolveRole(any(), any());
    }

    @Test
    @DisplayName("Un alumno moderador viaja como student")
    void studentModeratorIsSentAsStudent() {
        AgentMention mention = answerMention("QUESTION", null, "@agente");

        service.onNewMessage(mention, STUDENT, CommunityRole.STUDENT_MODERATOR);

        verify(publisher).agentMentioned(any(), eq(mention), eq("student"));
    }

    @Test
    @DisplayName("Una edicion que agrega @agente crea la nota")
    void editAddingMentionCreatesNote() {
        assertThat(service.onEditedMessage(answerMention("QUESTION", "OPEN", "ahora si @agente"),
                "antes sin mencion", STUDENT, CommunityRole.STUDENT)).isTrue();

        verify(notes).insertPendingIfAbsent(any());
    }

    @Test
    @DisplayName("Una edicion que conserva una mencion previa no crea otra nota")
    void editKeepingMentionDoesNothing() {
        assertThat(service.onEditedMessage(answerMention("QUESTION", "OPEN", "@agente corregido"),
                "@agente original", STUDENT, CommunityRole.STUDENT)).isFalse();

        verify(notes, never()).insertPendingIfAbsent(any());
    }
}
