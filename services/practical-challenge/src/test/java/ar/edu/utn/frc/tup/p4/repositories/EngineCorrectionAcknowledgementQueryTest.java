package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.services.DatabaseEvaluationProfileProvider;
import ar.edu.utn.frc.tup.p4.services.EngineCorrectionMapper;
import ar.edu.utn.frc.tup.p4.services.EngineCorrectionWriter;
import ar.edu.utn.frc.tup.p4.services.EngineProfileSeeder;
import ar.edu.utn.frc.tup.p4.services.EvaluationProfileMapper;
import ar.edu.utn.frc.tup.p4.services.ExecutionMapper;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.EngineFixtures;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The acknowledgement of the hand-over to the Sandbox, as the database sees it: a correction is
 * acknowledged when it is final or when it already carries the id of its Sandbox run; a
 * {@code PARTIAL} correction without that id is a hand-over that never reached the Sandbox.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import({EngineCorrectionWriter.class, EngineCorrectionMapper.class, ExecutionMapper.class,
        EvaluationProfileMapper.class, EngineProfileSeeder.class, DatabaseEvaluationProfileProvider.class})
class EngineCorrectionAcknowledgementQueryTest {

    @Autowired
    private EngineCorrectionJpaRepository corrections;

    @Autowired
    private EngineCorrectionWriter writer;

    @Autowired
    private EngineProfileSeeder seeder;

    @Autowired
    private DatabaseEvaluationProfileProvider profileProvider;

    @Autowired
    private LanguageJpaRepository languages;

    @Autowired
    private ProfileJpaRepository profiles;

    @Autowired
    private ChallengeTypeJpaRepository challengeTypes;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private AttemptJpaRepository attempts;

    private AttemptEntity attempt;

    private EvaluationProfile profile;

    @BeforeEach
    void createsAnAttempt() {
        seeder.seed();
        profile = profileProvider.findProfile("advanced").orElseThrow();
        attempt = new AttemptFixture(languages, profiles, challengeTypes, challenges, attempts)
                .createAttempt("student-1");
    }

    @Test
    void anAttemptWithoutCorrectionsIsNotAcknowledged() {
        assertThat(corrections.existsAcknowledgedEvaluation(attempt.getId())).isFalse();
        assertThat(corrections.findUnacknowledgedPartialIds(attempt.getId(), PageRequest.ofSize(1))).isEmpty();
    }

    @Test
    void aPartialCorrectionWithoutSandboxRunIsNotAcknowledgedAndIsListedForRedispatch() {
        EngineCorrectionEntity partial = writer.save(attempt, profile, EngineFixtures.pending(profile));

        assertThat(corrections.existsAcknowledgedEvaluation(attempt.getId())).isFalse();
        assertThat(corrections.findUnacknowledgedPartialIds(attempt.getId(), PageRequest.ofSize(1)))
                .containsExactly(partial.getId());
    }

    @Test
    void aPartialCorrectionWithSandboxRunIsAcknowledgedAndNotListedForRedispatch() {
        EngineCorrectionEntity partial = writer.save(attempt, profile, EngineFixtures.pending(profile));
        writer.recordSandboxExecutionId(partial.getId(), "run-1");

        assertThat(corrections.existsAcknowledgedEvaluation(attempt.getId())).isTrue();
        List<UUID> unacknowledged = corrections.findUnacknowledgedPartialIds(attempt.getId(), PageRequest.ofSize(1));
        assertThat(unacknowledged).isEmpty();
    }

    @Test
    void aFinalCorrectionIsAcknowledged() {
        writer.save(attempt, profile, EngineFixtures.completed(profile));

        assertThat(corrections.existsAcknowledgedEvaluation(attempt.getId())).isTrue();
        assertThat(corrections.findUnacknowledgedPartialIds(attempt.getId(), PageRequest.ofSize(1))).isEmpty();
    }

    @Test
    void theCorrectionsOfOtherAttemptsDoNotCount() {
        AttemptEntity other = new AttemptFixture(languages, profiles, challengeTypes, challenges, attempts)
                .createAttempt("student-2");
        writer.save(other, profile, EngineFixtures.completed(profile));

        assertThat(corrections.existsAcknowledgedEvaluation(attempt.getId())).isFalse();
    }
}
