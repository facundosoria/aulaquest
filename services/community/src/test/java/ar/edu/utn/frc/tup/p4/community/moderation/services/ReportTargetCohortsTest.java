package ar.edu.utn.frc.tup.p4.community.moderation.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostVisibilityService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorCode;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReportTargetCohortsTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID OTHER_COHORT_ID = UUID.randomUUID();
    private static final UUID NOTE_ID = UUID.randomUUID();

    private PostAgentNoteJpaRepository noteRepo;
    private PostJpaRepository postRepo;
    private PostEntity post;
    private ReportTargetCohorts service;

    @BeforeEach
    void setUp() {
        noteRepo = mock(PostAgentNoteJpaRepository.class);
        postRepo = mock(PostJpaRepository.class);
        post = new PostEntity();
        when(postRepo.findById(any())).thenReturn(Optional.of(post));
        service = new ReportTargetCohorts(postRepo, mock(PostAnswerJpaRepository.class),
                mock(PostCommentJpaRepository.class), noteRepo, mock(PostVisibilityService.class));
    }

    @Test
    @DisplayName("AGENT_NOTE valida en la cohorte pasa la validacion")
    void validAgentNoteInCohortPasses() {
        final PostAgentNoteEntity note = new PostAgentNoteEntity();
        note.setId(NOTE_ID);
        note.setCohortId(COHORT_ID);
        note.setDeleted(false);

        when(noteRepo.findById(NOTE_ID)).thenReturn(Optional.of(note));

        assertThatCode(() -> service.requireInCohort(COHORT_ID, ReportTargetType.AGENT_NOTE, NOTE_ID))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("AGENT_NOTE de un post eliminado lanza 404")
    void agentNoteOfADeletedPostThrowsNotFound() {
        final PostAgentNoteEntity note = new PostAgentNoteEntity();
        note.setId(NOTE_ID);
        note.setCohortId(COHORT_ID);
        post.setDeleted(true);

        when(noteRepo.findById(NOTE_ID)).thenReturn(Optional.of(note));

        assertThatThrownBy(() -> service.requireInCohort(COHORT_ID, ReportTargetType.AGENT_NOTE, NOTE_ID))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));
    }

    @Test
    @DisplayName("AGENT_NOTE eliminada lanza 404")
    void deletedAgentNoteThrowsNotFound() {
        final PostAgentNoteEntity note = new PostAgentNoteEntity();
        note.setId(NOTE_ID);
        note.setCohortId(COHORT_ID);
        note.setDeleted(true);

        when(noteRepo.findById(NOTE_ID)).thenReturn(Optional.of(note));

        assertThatThrownBy(() -> service.requireInCohort(COHORT_ID, ReportTargetType.AGENT_NOTE, NOTE_ID))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));
    }

    @Test
    @DisplayName("AGENT_NOTE de otra cohorte lanza 404 de contenido no encontrado")
    void agentNoteFromAnotherCohortThrowsNotFound() {
        final PostAgentNoteEntity note = new PostAgentNoteEntity();
        note.setId(NOTE_ID);
        note.setCohortId(OTHER_COHORT_ID);
        note.setDeleted(false);

        when(noteRepo.findById(NOTE_ID)).thenReturn(Optional.of(note));

        assertThatThrownBy(() -> service.requireInCohort(COHORT_ID, ReportTargetType.AGENT_NOTE, NOTE_ID))
                .isInstanceOfSatisfying(CommunityException.class, e -> {
                    assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND);
                    assertThat(e.getCode()).isEqualTo(ErrorCode.NOT_FOUND);
                    assertThat(e.getMessage()).isEqualTo("Contenido no encontrado en la cohorte");
                });
    }

    @Test
    @DisplayName("AGENT_NOTE inexistente lanza 404 de contenido no encontrado")
    void missingAgentNoteThrowsNotFound() {
        when(noteRepo.findById(NOTE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.requireInCohort(COHORT_ID, ReportTargetType.AGENT_NOTE, NOTE_ID))
                .isInstanceOfSatisfying(CommunityException.class, e -> {
                    assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND);
                    assertThat(e.getCode()).isEqualTo(ErrorCode.NOT_FOUND);
                    assertThat(e.getMessage()).isEqualTo("Contenido no encontrado en la cohorte");
                });
    }
}
