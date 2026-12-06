package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The lookup reads the real persisted owner of attempts and challenges. */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class PersistedOrganizationLookupTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    @Test
    void readsTheOwnerStampedOnTheAttemptAndItsChallenge() {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("student-1");
        entityManager.flush();
        PersistedOrganizationLookup lookup = new PersistedOrganizationLookup(jdbc);

        assertThat(lookup.ofAttempt(attempt.getId())).contains(attempt.getOrganizationId());
        assertThat(lookup.ofChallenge(attempt.getPracticalChallenge().getId()))
                .contains(attempt.getPracticalChallenge().getOrganizationId());
    }

    @Test
    void readsTheSingleOwnerOfACohortAndRefusesUnknownOrBlankOnes() {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("student-1");
        entityManager.flush();
        PersistedOrganizationLookup lookup = new PersistedOrganizationLookup(jdbc);

        assertThat(lookup.ofCohort(attempt.getCourseCohortId()))
                .contains(attempt.getPracticalChallenge().getOrganizationId());
        assertThat(lookup.ofCohort(UUID.randomUUID().toString())).isEmpty();
        assertThat(lookup.ofCohort(" ")).isEmpty();
        assertThat(lookup.ofCohort(null)).isEmpty();
    }

    @Test
    void anAttemptOwnerMustAgreeWithItsChallenge() {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("student-1");
        entityManager.flush();
        PersistedOrganizationLookup lookup = new PersistedOrganizationLookup(jdbc);
        String challengeId = attempt.getPracticalChallenge().getId();

        assertThat(lookup.ofAttemptInChallenge(attempt.getId(), challengeId)).contains(attempt.getOrganizationId());
        assertThat(lookup.ofAttemptInChallenge(attempt.getId(), UUID.randomUUID().toString())).isEmpty();
        assertThat(lookup.ofAttemptInChallenge(UUID.randomUUID().toString(), challengeId)).isEmpty();
        assertThat(lookup.ofAttemptInChallenge(null, challengeId)).isEmpty();
    }

    @Test
    void anUnknownBlankOrNullIdHasNoOwner() {
        PersistedOrganizationLookup lookup = new PersistedOrganizationLookup(jdbc);

        assertThat(lookup.ofAttempt(UUID.randomUUID().toString())).isEmpty();
        assertThat(lookup.ofChallenge(" ")).isEmpty();
        assertThat(lookup.ofChallenge(null)).isEmpty();
    }
}
