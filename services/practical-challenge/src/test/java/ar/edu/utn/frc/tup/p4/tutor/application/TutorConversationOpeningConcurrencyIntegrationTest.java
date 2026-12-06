package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversation;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageClient;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionEntity;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionRepository;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Proves that opening the chat and the first question never create two conversations. */
@SpringBootTest(properties =
        "spring.datasource.url=jdbc:h2:mem:tutor-opening-concurrency;DB_CLOSE_ON_EXIT=FALSE")
class TutorConversationOpeningConcurrencyIntegrationTest {

    private static final String STUDENT_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    private static final String OPENED = "349f7278-563e-45e6-8013-60158b129a65";
    private static final String CREATED_BY_MESSAGE = "c7d2e3f4-1234-5678-9abc-def012345678";

    @Autowired
    private TutorConversationService conversations;
    @Autowired
    private TutorMessageService messages;
    @Autowired
    private AttemptJpaRepository attemptRepository;
    @Autowired
    private LanguageJpaRepository languageRepository;
    @Autowired
    private ProfileJpaRepository profileRepository;
    @Autowired
    private ChallengeTypeJpaRepository challengeTypeRepository;
    @Autowired
    private PracticalChallengeJpaRepository challengeRepository;
    @Autowired
    private TutorTranscriptRepository transcriptRepository;
    @Autowired
    private TutorInteractionRepository interactionRepository;

    @MockitoBean
    private TutorMessageClient tutorClient;
    @MockitoBean
    private PracticalChallengeCatalog challengeCatalog;
    @MockitoBean
    private EngineStubDataResolver engineData;

    private AttemptEntity attempt;
    private SessionPrincipal principal;

    @BeforeEach
    void createsAnAttemptWithoutConversation() {
        attempt = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt(STUDENT_ID);
        principal = new SessionPrincipal(UUID.randomUUID(), attempt.getId(), STUDENT_ID, "key", "public-key",
                Set.of());
        when(challengeCatalog.typeOf(any())).thenReturn(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);
        when(engineData.resolveOrThrow(any())).thenReturn(StubEngineChallengeEntity.builder()
                .id(attempt.getPracticalChallenge().getId()).title("Inheritance").build());
    }

    @Test
    void aFirstMessageArrivingWhileTheChatIsOpeningWaitsAndContinuesTheOpenedConversation() throws Exception {
        CountDownLatch openingStarted = new CountDownLatch(1);
        CountDownLatch releaseOpening = new CountDownLatch(1);
        CountDownLatch messageSent = new CountDownLatch(1);
        AtomicReference<String> conversationSeenByTheMessage = new AtomicReference<>();
        when(tutorClient.createConversation(any(), any())).thenAnswer(invocation -> {
            openingStarted.countDown();
            assertThat(releaseOpening.await(5, TimeUnit.SECONDS)).isTrue();
            return new TutorConversation(OPENED, "Welcome!");
        });
        when(tutorClient.sendMessage(any(), any(UUID.class))).thenAnswer(invocation -> {
            TutorMessageCommand command = invocation.getArgument(0);
            conversationSeenByTheMessage.set(command.conversationId());
            messageSent.countDown();
            return new TutorMessage("Tutor response", TutorState.COMPLETED,
                    command.conversationId() == null ? CREATED_BY_MESSAGE : command.conversationId());
        });

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<TutorConversation> opening = executor.submit(() -> conversations.open(principal, "es"));
            assertThat(openingStarted.await(5, TimeUnit.SECONDS)).isTrue();
            Future<TutorMessage> message = executor.submit(
                    () -> messages.sendMessage(attempt.getId(), STUDENT_ID, "First question"));

            // The question must not snapshot an empty conversation id while the opening is in flight.
            assertThat(messageSent.await(300, TimeUnit.MILLISECONDS)).isFalse();
            releaseOpening.countDown();

            assertThat(opening.get(5, TimeUnit.SECONDS)).isEqualTo(new TutorConversation(OPENED, "Welcome!"));
            assertThat(message.get(5, TimeUnit.SECONDS).conversationId()).isEqualTo(OPENED);
            assertThat(conversationSeenByTheMessage.get()).isEqualTo(OPENED);
            assertThat(attemptRepository.findById(attempt.getId()).orElseThrow().getLlmConversationId())
                    .isEqualTo(OPENED);
            assertThat(transcriptRepository.findAllByAttemptIdOrderByPositionAsc(attempt.getId())).hasSize(2);
            // A retry of the stored command reuses the opened conversation, never an empty id.
            assertThat(storedInteractions()).singleElement()
                    .satisfies(interaction -> assertThat(interaction.getContext().getConversationId())
                            .isEqualTo(OPENED));
            verify(tutorClient, times(1)).createConversation(any(), any());
        } finally {
            releaseOpening.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void openingWhileAFirstMessageIsPendingLeavesTheConversationToThatMessage() throws Exception {
        CountDownLatch messageStarted = new CountDownLatch(1);
        CountDownLatch releaseMessage = new CountDownLatch(1);
        when(tutorClient.sendMessage(any(), any(UUID.class))).thenAnswer(invocation -> {
            TutorMessageCommand command = invocation.getArgument(0);
            messageStarted.countDown();
            assertThat(releaseMessage.await(5, TimeUnit.SECONDS)).isTrue();
            return new TutorMessage("Tutor response", TutorState.COMPLETED,
                    command.conversationId() == null ? CREATED_BY_MESSAGE : command.conversationId());
        });
        when(tutorClient.createConversation(any(), any())).thenReturn(new TutorConversation(OPENED, "Welcome!"));

        ExecutorService executor = Executors.newFixedThreadPool(1);
        try {
            Future<TutorMessage> message = executor.submit(
                    () -> messages.sendMessage(attempt.getId(), STUDENT_ID, "First question"));
            assertThat(messageStarted.await(5, TimeUnit.SECONDS)).isTrue();

            // The message reserved an empty conversation id: opening now would orphan its conversation.
            assertThat(conversations.open(principal, "es")).isEqualTo(TutorConversation.NONE);
            releaseMessage.countDown();

            assertThat(message.get(5, TimeUnit.SECONDS).conversationId()).isEqualTo(CREATED_BY_MESSAGE);
            verify(tutorClient, never()).createConversation(any(), any());
            assertThat(attemptRepository.findById(attempt.getId()).orElseThrow().getLlmConversationId())
                    .isEqualTo(CREATED_BY_MESSAGE);
            assertThat(transcriptRepository.findAllByAttemptIdOrderByPositionAsc(attempt.getId())).hasSize(2);
            assertThat(conversations.open(principal, "es"))
                    .isEqualTo(new TutorConversation(CREATED_BY_MESSAGE, null));
            verify(tutorClient, never()).createConversation(any(), any());
        } finally {
            releaseMessage.countDown();
            executor.shutdownNow();
        }
    }

    private List<TutorInteractionEntity> storedInteractions() {
        return interactionRepository.findAllByContextAttemptIdOrderByCreatedAtAsc(attempt.getId());
    }
}
