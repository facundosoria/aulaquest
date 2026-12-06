package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageClient;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** Proves that a first tutor conversation is established exactly once per attempt. */
@SpringBootTest(properties =
        "spring.datasource.url=jdbc:h2:mem:tutor-concurrency;DB_CLOSE_ON_EXIT=FALSE")
class TutorMessageConcurrencyIntegrationTest {

    private static final String STUDENT_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    private static final String CONVERSATION_ID = "349f7278-563e-45e6-8013-60158b129a65";

    @Autowired
    private TutorMessageService service;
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

    @MockitoBean
    private TutorMessageClient tutorClient;

    @MockitoBean
    private PracticalChallengeCatalog challengeCatalog;

    @Test
    void concurrentFirstMessagesReuseTheConversationEstablishedByTheWinner() throws Exception {
        AttemptFixture fixture = new AttemptFixture(languageRepository, profileRepository,
                challengeTypeRepository, challengeRepository, attemptRepository);
        AttemptEntity attempt = fixture.createAttempt(STUDENT_ID);
        when(challengeCatalog.typeOf(any())).thenReturn(
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);
        CountDownLatch firstProviderCall = new CountDownLatch(1);
        CountDownLatch releaseFirstCall = new CountDownLatch(1);
        CountDownLatch secondProviderCall = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        when(tutorClient.sendMessage(any(), any(java.util.UUID.class))).thenAnswer(invocation -> {
            TutorMessageCommand command = invocation.getArgument(0);
            if (calls.incrementAndGet() == 1) {
                firstProviderCall.countDown();
                assertThat(releaseFirstCall.await(5, TimeUnit.SECONDS)).isTrue();
            } else {
                secondProviderCall.countDown();
            }
            String conversationId = command.conversationId() == null
                    ? CONVERSATION_ID : command.conversationId();
            return new TutorMessage("Tutor response", TutorState.COMPLETED, conversationId);
        });

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<TutorMessage> first = executor.submit(
                    () -> service.sendMessage(attempt.getId(), STUDENT_ID, "First question"));
            assertThat(firstProviderCall.await(5, TimeUnit.SECONDS)).isTrue();
            Future<TutorMessage> second = executor.submit(
                    () -> service.sendMessage(attempt.getId(), STUDENT_ID, "Second question"));

            assertThat(secondProviderCall.await(300, TimeUnit.MILLISECONDS)).isFalse();
            releaseFirstCall.countDown();

            assertThat(first.get(5, TimeUnit.SECONDS).conversationId()).isEqualTo(CONVERSATION_ID);
            assertThat(second.get(5, TimeUnit.SECONDS).conversationId()).isEqualTo(CONVERSATION_ID);
            assertThat(attemptRepository.findById(attempt.getId()).orElseThrow().getLlmConversationId())
                    .isEqualTo(CONVERSATION_ID);
            assertThat(transcriptRepository.findAllByAttemptIdOrderByPositionAsc(attempt.getId()))
                    .hasSize(4);
        } finally {
            releaseFirstCall.countDown();
            executor.shutdownNow();
        }
    }
}
