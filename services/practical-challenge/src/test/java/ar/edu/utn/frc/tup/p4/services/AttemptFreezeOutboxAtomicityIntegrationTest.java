package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.llm.outbox.AttemptClosedOutboxService;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/**
 * Verifies that attempt closure does not depend on the durable LLM event
 * succeeding: the LLM evaluation pipeline is a downstream, best-effort
 * concern, and the submission guarantee {@link AttemptFreezeService} exists
 * for must hold regardless of it.
 */
@SpringBootTest(properties =
        "spring.datasource.url=jdbc:h2:mem:freeze-outbox-atomicity;DB_CLOSE_ON_EXIT=FALSE")
class AttemptFreezeOutboxAtomicityIntegrationTest {

    @Autowired
    private AttemptFreezeService service;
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

    @MockitoBean
    private AttemptClosedOutboxService outboxService;

    @Test
    void stillFreezesTheSubmissionWhenTheDurableEventCannotBeStored() {
        AttemptFixture fixture = new AttemptFixture(languageRepository, profileRepository,
                challengeTypeRepository, challengeRepository, attemptRepository);
        AttemptEntity attempt = fixture.createAttempt("student-1");
        doThrow(new IllegalStateException("outbox unavailable"))
                .when(outboxService).enqueue(any(AttemptEntity.class));

        Instant frozenAt = service.freeze(attempt.getId(), "submitted-sha");

        assertThat(frozenAt).isNotNull();
        AttemptEntity reloaded = attemptRepository.findById(attempt.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(reloaded.getSubmissionDatetime().truncatedTo(ChronoUnit.MILLIS))
                .isEqualTo(frozenAt.truncatedTo(ChronoUnit.MILLIS));
        assertThat(reloaded.getSubmittedSha()).isEqualTo("submitted-sha");
    }
}
