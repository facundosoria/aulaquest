package ar.edu.utn.frc.tup.p4.community.agentnotes.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.dtos.AgentNoteResponse;
import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostVisibilityService;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AgentNoteQueryServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID ANSWER_ID = UUID.randomUUID();
    private static final UUID COMMENT_ID = UUID.randomUUID();
    private static final UserIdentity VIEWER = new UserIdentity(UUID.randomUUID(), Set.of("STUDENT"));
    private static final String CITATIONS = "[{\"document_id\":\"0f8e7d6c-1111-4a2b-9c3d-000000000001\","
            + "\"document_name\":\"Unidad 3.pdf\",\"page_number\":null,\"chunk_index\":2,\"excerpt\":\"...\"}]";

    private PostAgentNoteJpaRepository notes;
    private PostAnswerJpaRepository answers;
    private PostCommentJpaRepository comments;
    private PostVisibilityService visibility;
    private AgentNoteQueryService service;
    private PostEntity post;

    @BeforeEach
    void setUp() {
        notes = mock(PostAgentNoteJpaRepository.class);
        answers = mock(PostAnswerJpaRepository.class);
        comments = mock(PostCommentJpaRepository.class);
        visibility = mock(PostVisibilityService.class);
        service = new AgentNoteQueryService(notes, answers, comments, visibility, new ObjectMapper());
        post = PostTestFactory.createWithStatus(POST_ID, COHORT_ID, UUID.randomUUID(), "QUESTION", null, "OPEN",
                false);
    }

    private static PostAgentNoteEntity note(final String triggerType, final UUID triggerId) {
        PostAgentNoteEntity note = new PostAgentNoteEntity();
        note.setId(UUID.randomUUID());
        note.setCohortId(COHORT_ID);
        note.setPostId(POST_ID);
        note.setTriggerType(triggerType);
        note.setTriggerId(triggerId);
        note.setStatus("READY");
        note.setReplyMarkdown("Respuesta del agente");
        note.setCitations(CITATIONS);
        note.setCreatedAt(Instant.parse("2026-10-22T18:00:00Z"));
        return note;
    }

    @Test
    @DisplayName("Un hilo sin notas no consulta respuestas ni comentarios")
    void threadWithoutNotes() {
        when(notes.findByPostIdOrderByCreatedAtAsc(POST_ID)).thenReturn(List.of());

        assertThat(service.notesFor(post, VIEWER)).isEmpty();

        verify(answers, never()).findAllById(any());
    }

    @Test
    @DisplayName("Una nota visible muestra el texto, las fuentes y la firma del agente")
    void visibleNoteShowsReplyAndCitations() {
        when(notes.findByPostIdOrderByCreatedAtAsc(POST_ID)).thenReturn(List.of(note("POST", POST_ID)));

        AgentNoteResponse response = service.notesFor(post, VIEWER).get(0);

        assertThat(response.contentMarkdown()).isEqualTo("Respuesta del agente");
        assertThat(response.citations()).hasSize(1);
        assertThat(response.citations().get(0).documentName()).isEqualTo("Unidad 3.pdf");
        assertThat(response.citations().get(0).pageNumber()).isNull();
        assertThat(response.citations().get(0).chunkIndex()).isEqualTo(2);
        assertThat(response.agent().displayName()).isEqualTo("Agente");
        assertThat(response.agent().avatarUrl()).isNull();
        assertThat(response.isHidden()).isFalse();
        assertThat(response.rateLimited()).isFalse();
    }

    @Test
    @DisplayName("Una nota LIMITED por el limite del hilo se expone con rate_limited y sin texto")
    void rateLimitedNoteIsFlagged() {
        PostAgentNoteEntity limited = note("POST", POST_ID);
        limited.setStatus("LIMITED");
        limited.setRateLimited(true);
        limited.setReplyMarkdown(null);
        limited.setCitations(null);
        PostAgentNoteEntity decidedByTheAgent = note("POST", POST_ID);
        decidedByTheAgent.setStatus("LIMITED");
        when(notes.findByPostIdOrderByCreatedAtAsc(POST_ID)).thenReturn(List.of(limited, decidedByTheAgent));

        List<AgentNoteResponse> response = service.notesFor(post, VIEWER);

        assertThat(response.get(0).status()).isEqualTo("LIMITED");
        assertThat(response.get(0).rateLimited()).isTrue();
        assertThat(response.get(0).contentMarkdown()).isNull();
        assertThat(response.get(1).status()).isEqualTo("LIMITED");
        assertThat(response.get(1).rateLimited()).as("LIMITED decided by llm-service").isFalse();
    }

    @Test
    @DisplayName("Una nota oculta no muestra su texto a un alumno pero si a un moderador")
    void hiddenNoteIsMaskedForStudents() {
        PostAgentNoteEntity hidden = note("POST", POST_ID);
        hidden.setHidden(true);
        when(notes.findByPostIdOrderByCreatedAtAsc(POST_ID)).thenReturn(List.of(hidden));

        AgentNoteResponse forStudent = service.notesFor(post, VIEWER).get(0);
        assertThat(forStudent.isHidden()).isTrue();
        assertThat(forStudent.contentMarkdown()).isNull();
        assertThat(forStudent.citations()).isEmpty();

        when(visibility.seesHiddenContent(VIEWER)).thenReturn(true);
        assertThat(service.notesFor(post, VIEWER).get(0).contentMarkdown()).isEqualTo("Respuesta del agente");
    }

    @Test
    @DisplayName("Una nota borrada no muestra texto ni siquiera a un moderador")
    void deletedNoteIsAlwaysMasked() {
        PostAgentNoteEntity deleted = note("POST", POST_ID);
        deleted.setDeleted(true);
        when(notes.findByPostIdOrderByCreatedAtAsc(POST_ID)).thenReturn(List.of(deleted));
        when(visibility.seesHiddenContent(VIEWER)).thenReturn(true);

        assertThat(service.notesFor(post, VIEWER).get(0).contentMarkdown()).isNull();
    }

    @Test
    @DisplayName("La nota toma el estado oculto o borrado de la respuesta o el comentario que la pidio")
    void noteFollowsItsTrigger() {
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(ANSWER_ID);
        answer.setHidden(true);
        PostCommentEntity comment = new PostCommentEntity();
        comment.setId(COMMENT_ID);
        comment.setDeleted(true);
        when(notes.findByPostIdOrderByCreatedAtAsc(POST_ID))
                .thenReturn(List.of(note("ANSWER", ANSWER_ID), note("COMMENT", COMMENT_ID)));
        when(answers.findAllById(Set.of(ANSWER_ID))).thenReturn(List.of(answer));
        when(comments.findAllById(Set.of(COMMENT_ID))).thenReturn(List.of(comment));

        List<AgentNoteResponse> response = service.notesFor(post, VIEWER);

        assertThat(response.get(0).isHidden()).isTrue();
        assertThat(response.get(0).contentMarkdown()).isNull();
        assertThat(response.get(1).isHidden()).isFalse();
        assertThat(response.get(1).contentMarkdown()).isNull();
    }

    @Test
    @DisplayName("Una nota de un post oculto queda oculta")
    void noteOfHiddenPostIsHidden() {
        post.setStatus("HIDDEN");
        when(notes.findByPostIdOrderByCreatedAtAsc(POST_ID)).thenReturn(List.of(note("POST", POST_ID)));

        assertThat(service.notesFor(post, VIEWER).get(0).isHidden()).isTrue();
    }

    @Test
    @DisplayName("Unas fuentes ilegibles o ausentes se muestran como lista vacia")
    void unreadableCitationsAreEmpty() {
        PostAgentNoteEntity broken = note("POST", POST_ID);
        broken.setCitations("no es json");
        PostAgentNoteEntity pending = note("POST", POST_ID);
        pending.setStatus("PENDING");
        pending.setReplyMarkdown(null);
        pending.setCitations(null);
        when(notes.findByPostIdOrderByCreatedAtAsc(POST_ID)).thenReturn(List.of(broken, pending));

        List<AgentNoteResponse> response = service.notesFor(post, VIEWER);

        assertThat(response.get(0).citations()).isEmpty();
        assertThat(response.get(1).citations()).isEmpty();
        assertThat(response.get(1).contentMarkdown()).isNull();
    }
}
