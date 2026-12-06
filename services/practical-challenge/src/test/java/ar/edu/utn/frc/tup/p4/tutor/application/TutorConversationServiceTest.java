package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversation;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversationCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageClient;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorInteractionNotAllowedException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TutorConversationServiceTest {

    private static final String ATTEMPT_ID = "8be1f600-32c8-4526-8a9f-8f16982bc33c";
    private static final String CHALLENGE_ID = "c937b369-6e98-4433-94be-c3bc40908841";
    private static final String COHORT_ID = "0d4680bb-8249-4c33-b468-307b55bd0031";
    private static final String STUDENT = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    private static final String CONVERSATION_ID = "349f7278-563e-45e6-8013-60158b129a65";

    @Mock
    private AttemptJpaRepository attempts;
    @Mock
    private TutorMessageClient client;
    @Mock
    private TutorTranscriptService transcripts;
    @Mock
    private EngineStubDataResolver engineData;
    @Mock
    private TutorInteractionRepository interactions;

    private TutorConversationService service;
    private final SessionPrincipal principal = new SessionPrincipal(UUID.randomUUID(), ATTEMPT_ID, STUDENT,
            "key", "public-key", Set.of());

    @BeforeEach
    void buildsTheService() {
        service = new TutorConversationService(attempts, client, transcripts, engineData, interactions);
    }

    @Test
    void opensTheConversationPersistsItAndReturnsTheWelcome() {
        givenAttempt(attempt(null, true, null));
        givenTitle();
        TutorConversation created = new TutorConversation(CONVERSATION_ID, "Welcome!");
        when(client.createConversation(any(), any())).thenReturn(created);
        when(transcripts.establishConversation(ATTEMPT_ID, CONVERSATION_ID)).thenReturn(CONVERSATION_ID);

        assertThat(service.open(principal, "en-US,en;q=0.9")).isEqualTo(created);

        ArgumentCaptor<TutorConversationCommand> command = ArgumentCaptor.forClass(TutorConversationCommand.class);
        ArgumentCaptor<UUID> key = ArgumentCaptor.forClass(UUID.class);
        verify(client).createConversation(command.capture(), key.capture());
        assertThat(command.getValue()).isEqualTo(new TutorConversationCommand(ATTEMPT_ID, CHALLENGE_ID, COHORT_ID, STUDENT,
                "Inheritance", "en"));
        assertThat(key.getValue()).isEqualTo(UUID.nameUUIDFromBytes(
                ("tutor-conversation:" + ATTEMPT_ID).getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void reusesTheStoredConversationWithoutCallingTheTutor() {
        givenAttempt(attempt(CONVERSATION_ID, true, null));

        assertThat(service.open(principal, null)).isEqualTo(new TutorConversation(CONVERSATION_ID, null));

        verifyNoInteractions(client, transcripts);
    }

    @ParameterizedTest
    @CsvSource(value = {"null,es", "'',es", "pt-BR,pt", "PT,pt", "en,en", "fr-FR,es", "'es;q=0.5',es", "'*',es"},
            nullValues = "null")
    void greetsInTheSupportedLanguageAndDefaultsToSpanish(String header, String expected) {
        givenAttempt(attempt(null, true, null));
        givenTitle();
        when(client.createConversation(any(), any())).thenReturn(new TutorConversation(CONVERSATION_ID, "Hi"));
        when(transcripts.establishConversation(anyString(), anyString())).thenReturn(CONVERSATION_ID);

        service.open(principal, header);

        ArgumentCaptor<TutorConversationCommand> command = ArgumentCaptor.forClass(TutorConversationCommand.class);
        verify(client).createConversation(command.capture(), any());
        assertThat(command.getValue().acceptLanguage()).isEqualTo(expected);
    }

    @Test
    void doesNotFailTheChatWhenTheProviderFails() {
        givenAttempt(attempt(null, true, null));
        givenTitle();
        when(client.createConversation(any(), any()))
                .thenThrow(new TutorServiceUnavailableException("down", new RuntimeException("timeout")));

        assertThat(service.open(principal, "es")).isEqualTo(TutorConversation.NONE);

        verify(transcripts, never()).establishConversation(anyString(), anyString());
    }

    @Test
    void doesNotFailTheChatWhenTheTitleCannotBeResolved() {
        givenAttempt(attempt(null, true, null));
        when(engineData.resolveOrThrow(CHALLENGE_ID)).thenThrow(new IllegalStateException("no engine data"));

        assertThat(service.open(principal, "es")).isEqualTo(TutorConversation.NONE);

        verifyNoInteractions(client);
    }

    @Test
    void doesNotFailTheChatWhenTheConversationCannotBeStored() {
        givenAttempt(attempt(null, true, null));
        givenTitle();
        when(client.createConversation(any(), any())).thenReturn(new TutorConversation(CONVERSATION_ID, "Hi"));
        when(transcripts.establishConversation(ATTEMPT_ID, CONVERSATION_ID))
                .thenThrow(new IllegalStateException("submitted meanwhile"));

        assertThat(service.open(principal, "es")).isEqualTo(TutorConversation.NONE);
    }

    @Test
    void ignoresAProviderAnswerWithoutAConversationId() {
        givenAttempt(attempt(null, true, null));
        givenTitle();
        when(client.createConversation(any(), any())).thenReturn(new TutorConversation(" ", "Hi"));

        assertThat(service.open(principal, "es")).isEqualTo(TutorConversation.NONE);

        verifyNoInteractions(transcripts);
    }

    @Test
    void keepsTheFirstEstablishedConversationWhenAnotherOpeningWonTheRace() {
        givenAttempt(attempt(null, true, null));
        givenTitle();
        when(client.createConversation(any(), any())).thenReturn(new TutorConversation(CONVERSATION_ID, "Hi"));
        when(transcripts.establishConversation(ATTEMPT_ID, CONVERSATION_ID)).thenReturn("other-conversation");

        assertThat(service.open(principal, "es")).isEqualTo(new TutorConversation("other-conversation", null));
    }

    @Test
    void leavesTheCreationToAFirstMessageThatAlreadyReservedTheAttempt() {
        givenAttempt(attempt(null, true, null));
        when(interactions.existsByContextAttemptIdAndOutcome(ATTEMPT_ID, TutorInteractionOutcome.PENDING))
                .thenReturn(true);

        assertThat(service.open(principal, "es")).isEqualTo(TutorConversation.NONE);

        verifyNoInteractions(client, transcripts);
    }

    @Test
    void doesNotCallTheTutorWhenTheCourseDisabledIt() {
        givenAttempt(attempt(null, false, null));

        assertThat(service.open(principal, "es")).isEqualTo(TutorConversation.NONE);

        verifyNoInteractions(client, transcripts);
    }

    @Test
    void rejectsAnotherStudentAndSubmittedAttemptsAndUnknownAttempts() {
        givenAttempt(attempt(null, true, null));
        SessionPrincipal stranger = new SessionPrincipal(UUID.randomUUID(), ATTEMPT_ID, "someone-else",
                "key", "public-key", Set.of());
        assertThatThrownBy(() -> service.open(stranger, "es")).isInstanceOf(AttemptOwnerMismatchException.class);

        givenAttempt(attempt(null, true, Instant.now()));
        assertThatThrownBy(() -> service.open(principal, "es"))
                .isInstanceOf(TutorInteractionNotAllowedException.class);

        when(attempts.findByIdWithChallengeForUpdate(ATTEMPT_ID)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.open(principal, "es")).isInstanceOf(AttemptNotFoundException.class);
        verifyNoInteractions(client);
    }

    private void givenAttempt(AttemptEntity attempt) {
        when(attempts.findByIdWithChallengeForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
    }

    private void givenTitle() {
        when(engineData.resolveOrThrow(CHALLENGE_ID))
                .thenReturn(StubEngineChallengeEntity.builder().id(CHALLENGE_ID).title("Inheritance").build());
    }

    private AttemptEntity attempt(String conversationId, boolean llmAllowed, Instant submittedAt) {
        return AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(PracticalChallengeEntity.builder().id(CHALLENGE_ID).build())
                .studentId(STUDENT)
                .courseCohortId(COHORT_ID)
                .llmConversationId(conversationId)
                .llmAllowed(llmAllowed)
                .submissionDatetime(submittedAt)
                .build();
    }
}
