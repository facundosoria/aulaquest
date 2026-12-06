package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.ApplicationContext;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class ChallengeCompositionPersistenceTest {

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ApplicationContext context;

    @Test
    void theVersionAndTheFunctionRoundTripThroughTheDatabase() {
        PracticalChallengeEntity stored = challenges.saveAndFlush(
                challengeOfFixtureType(1, ExecutionFunction.FRONTEND));
        entityManager.clear();

        PracticalChallengeEntity read = challenges.findById(stored.getId()).orElseThrow();

        assertThat(read.getCompositionVersion()).isEqualTo(1);
        assertThat(read.getExecutionFunction()).isEqualTo(ExecutionFunction.FRONTEND);
    }

    @Test
    void aRowWithoutTheColumnsReadsAsTheLegacyState() {
        PracticalChallengeEntity stored = challenges.saveAndFlush(challengeOfFixtureType(null, null));
        entityManager.clear();

        PracticalChallengeEntity read = challenges.findById(stored.getId()).orElseThrow();

        assertThat(read.getCompositionVersion()).isNull();
        assertThat(read.getExecutionFunction()).isNull();
    }

    @Test
    void editingTheStatementOfAStoredChallengeKeepsItsComposition() {
        PracticalChallengeEntity stored = challenges.saveAndFlush(
                challengeOfFixtureType(1, ExecutionFunction.BACKEND));
        entityManager.clear();

        PracticalChallengeEntity loaded = challenges.findById(stored.getId()).orElseThrow();
        loaded.updateStatement("Edited");
        challenges.saveAndFlush(loaded);
        entityManager.clear();

        PracticalChallengeEntity read = challenges.findById(stored.getId()).orElseThrow();
        assertThat(read.getStatement()).isEqualTo("Edited");
        assertThat(read.getCompositionVersion()).isEqualTo(1);
        assertThat(read.getExecutionFunction()).isEqualTo(ExecutionFunction.BACKEND);
    }

    private PracticalChallengeEntity challengeOfFixtureType(Integer version, ExecutionFunction function) {
        ChallengeTypeEntity type = new AttemptFixture(context).createAttempt("student-1")
                .getPracticalChallenge().getChallengeType();
        return PracticalChallengeEntity.builder().id(UUID.randomUUID().toString()).challengeType(type)
                .statement("Sum").repositoryUrl("org/challenge").creationDatetime(Instant.now()).version(1)
                .compositionVersion(version).executionFunction(function).build();
    }
}
