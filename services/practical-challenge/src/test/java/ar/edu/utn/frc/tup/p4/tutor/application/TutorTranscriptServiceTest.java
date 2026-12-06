package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorTranscriptRole;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptMessageEntity;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TutorTranscriptServiceTest {

    private static final String ATTEMPT_ID = "8be1f600-32c8-4526-8a9f-8f16982bc33c";
    private static final String CONVERSATION_ID = "349f7278-563e-45e6-8013-60158b129a65";

    @Mock
    private AttemptJpaRepository attemptRepository;
    @Mock
    private TutorTranscriptRepository transcriptRepository;

    private TutorTranscriptService service;

    @BeforeEach
    void buildsTheService() {
        service = new TutorTranscriptService(attemptRepository, transcriptRepository);
    }

    @Test
    void persistsAnOrderedPairAndRecordsTheProviderConversation() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).build();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(transcriptRepository.nextPosition(ATTEMPT_ID)).thenReturn(4L);
        TutorMessage answer = new TutorMessage("Consider the base case.",
                TutorState.COMPLETED, CONVERSATION_ID);

        service.appendExchange(ATTEMPT_ID, "How should I start?", answer);

        assertThat(attempt.getLlmConversationId()).isEqualTo(CONVERSATION_ID);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<TutorTranscriptMessageEntity>> saved =
                ArgumentCaptor.forClass((Class<List<TutorTranscriptMessageEntity>>) (Class<?>) List.class);
        verify(transcriptRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).extracting(TutorTranscriptMessageEntity::getRole)
                .containsExactly(TutorTranscriptRole.STUDENT, TutorTranscriptRole.TUTOR);
        assertThat(saved.getValue()).extracting(TutorTranscriptMessageEntity::getPosition)
                .containsExactly(4L, 5L);
        assertThat(saved.getValue()).extracting(TutorTranscriptMessageEntity::getContent)
                .containsExactly("How should I start?", "Consider the base case.");
        verify(attemptRepository).save(attempt);
    }

    @Test
    void recordsConversationWithoutPersistingTranscriptWhenTutorIsUnavailableOrBlocked() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).build();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        service.appendExchange(ATTEMPT_ID, "How should I start?",
                new TutorMessage("Tutor unavailable.", TutorState.UNAVAILABLE, CONVERSATION_ID));
        service.appendExchange(ATTEMPT_ID, "How should I start?",
                new TutorMessage("Blocked.", TutorState.BLOCKED, CONVERSATION_ID));

        assertThat(attempt.getLlmConversationId()).isEqualTo(CONVERSATION_ID);
        verify(transcriptRepository, never()).nextPosition(any());
        verify(transcriptRepository, never()).saveAll(any());
    }

    @Test
    void establishesTheConversationOpenedBeforeTheFirstQuestion() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).build();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        assertThat(service.establishConversation(ATTEMPT_ID, CONVERSATION_ID)).isEqualTo(CONVERSATION_ID);

        assertThat(attempt.getLlmConversationId()).isEqualTo(CONVERSATION_ID);
        verify(attemptRepository).save(attempt);
    }

    @Test
    void keepsTheFirstEstablishedConversationWithoutOverwritingIt() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).llmConversationId(CONVERSATION_ID).build();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        assertThat(service.establishConversation(ATTEMPT_ID, "another-conversation")).isEqualTo(CONVERSATION_ID);

        assertThat(attempt.getLlmConversationId()).isEqualTo(CONVERSATION_ID);
        verify(attemptRepository, never()).save(any());
    }
}
