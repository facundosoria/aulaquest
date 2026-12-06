package ar.edu.utn.frc.tup.p4.reporting.services.lives;

import ar.edu.utn.frc.tup.p4.reporting.entities.LivesBalanceSource;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentLivesBalance;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The store of the current lives on a real PostgreSQL with the V51 policies,
 * one test per combination of what is stored and what arrives: a seed never
 * replaces an event, an event always replaces a seed or a row without lives,
 * and between events the later timestamp wins.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("StudentLivesBalanceStore on PostgreSQL with row level security (V51)")
class StudentLivesBalanceStoreIntegrationTest {

    private static final String COURSE_A = "CURS-A";
    private static final String COURSE_B = "CURS-B";
    private static final String STUDENT = "s-1";
    private static final OffsetDateTime T0 = OffsetDateTime.of(2026, 10, 18, 12, 0, 0, 0, ZoneOffset.UTC);

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private final StudentLivesBalanceStore store;
    private final JdbcTemplate jdbcTemplate;

    StudentLivesBalanceStoreIntegrationTest(StudentLivesBalanceStore store, JdbcTemplate jdbcTemplate) {
        this.store = store;
        this.jdbcTemplate = jdbcTemplate;
    }

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
    }

    @BeforeEach
    void clean() {
        jdbcTemplate.update("DELETE FROM reporting.student_lives_balance");
    }

    private boolean event(String courseId, int lives, OffsetDateTime asOf, String eventId) {
        return store.applyEvent(new StudentLivesBalance(courseId, STUDENT, lives, LivesBalanceSource.EVENT, asOf,
                eventId, asOf));
    }

    private int seed(LivesLookup lookup, OffsetDateTime asOf) {
        return store.saveSeeds(COURSE_A, List.of(new LivesSeed(STUDENT, lookup, asOf)));
    }

    private StudentLivesBalance stored() {
        return store.findByCourse(COURSE_A).get(STUDENT);
    }

    @Test
    @DisplayName("EVENT then later EVENT: replaced; then an older EVENT arriving late: ignored")
    void applyEvent_outOfOrder_keepsTheLaterEvent() {
        // GIVEN
        event(COURSE_A, 3, T0, "e-1");
        boolean later = event(COURSE_A, 2, T0.plusMinutes(5), "e-3");

        // WHEN
        boolean older = event(COURSE_A, 1, T0.plusMinutes(2), "e-2");

        // THEN
        assertTrue(later);
        assertFalse(older);
        assertEquals(2, stored().getCurrentLives());
        assertEquals("e-3", stored().getLastEventId());
    }

    @Test
    @DisplayName("Two events of the same instant apply in the order they arrive (the partition order)")
    void applyEvent_sameTimestamp_lastOneWins() {
        // GIVEN
        event(COURSE_A, 3, T0, "e-1");

        // WHEN
        boolean written = event(COURSE_A, 2, T0, "e-2");

        // THEN
        assertTrue(written);
        assertEquals(2, stored().getCurrentLives());
    }

    @Test
    @DisplayName("EVENT then a newer SEED: the seed never replaces an event")
    void saveSeeds_newerThanEvent_neverReplacesIt() {
        // GIVEN
        event(COURSE_A, 1, T0, "e-1");

        // WHEN
        int written = seed(LivesLookup.found(3), T0.plusHours(1));

        // THEN
        assertEquals(0, written);
        assertEquals(1, stored().getCurrentLives());
        assertEquals(LivesBalanceSource.EVENT, stored().getSource());
        assertEquals("e-1", stored().getLastEventId());
    }

    @Test
    @DisplayName("EVENT then a newer NO_ACCOUNT or LOOKUP_FAILED: neither replaces the event")
    void saveSeeds_withoutLivesNewerThanEvent_neverReplacesIt() {
        // GIVEN
        event(COURSE_A, 2, T0, "e-1");

        // WHEN
        int noAccount = seed(LivesLookup.noAccount(), T0.plusHours(1));
        int rejected = seed(LivesLookup.studentRejected(), T0.plusHours(2));

        // THEN
        assertEquals(0, noAccount + rejected);
        assertEquals(2, stored().getCurrentLives());
        assertEquals(LivesBalanceSource.EVENT, stored().getSource());
    }

    @Test
    @DisplayName("EVENT, then NO_ACCOUNT with a later as_of, then a later LIFE_DEBITED: the debit stays")
    void reproducedScenario_eventNoAccountDebit_keepsTheDebit() {
        // GIVEN
        event(COURSE_A, 3, T0, "e-initial");
        seed(LivesLookup.noAccount(), T0.plusMinutes(10));

        // WHEN
        boolean debit = event(COURSE_A, 2, T0.plusMinutes(5), "e-debit");

        // THEN
        assertTrue(debit);
        StudentLivesBalance balance = stored();
        assertEquals(2, balance.getCurrentLives());
        assertEquals(LivesBalanceSource.EVENT, balance.getSource());
        assertEquals("e-debit", balance.getLastEventId());
    }

    @Test
    @DisplayName("SEED then an older EVENT: the event replaces the seed whatever its timestamp")
    void applyEvent_olderThanSeed_replacesTheSeed() {
        // GIVEN
        seed(LivesLookup.found(3), T0.plusHours(1));
        assertNull(stored().getLastEventId(), "a seed leaves no event id");

        // WHEN
        boolean written = event(COURSE_A, 2, T0, "e-1");

        // THEN
        assertTrue(written);
        assertEquals(2, stored().getCurrentLives());
        assertEquals(LivesBalanceSource.EVENT, stored().getSource());
    }

    @Test
    @DisplayName("NO_ACCOUNT or LOOKUP_FAILED then an older EVENT: the event replaces them")
    void applyEvent_olderThanRowsWithoutLives_replacesThem() {
        // GIVEN
        seed(LivesLookup.noAccount(), T0.plusHours(1));
        assertNull(stored().getCurrentLives());

        // WHEN
        boolean first = event(COURSE_A, 3, T0, "e-initial");
        jdbcTemplate.update("DELETE FROM reporting.student_lives_balance");
        seed(LivesLookup.studentRejected(), T0.plusHours(1));
        boolean second = event(COURSE_A, 1, T0, "e-other");

        // THEN
        assertTrue(first);
        assertTrue(second);
        assertEquals(1, stored().getCurrentLives());
        assertEquals(LivesBalanceSource.EVENT, stored().getSource());
    }

    @Test
    @DisplayName("SEED then a newer SEED replaces it; a SEED of the same instant does not")
    void saveSeeds_newerAndSameInstant_onlyNewerWrites() {
        // GIVEN
        seed(LivesLookup.found(3), T0);

        // WHEN
        int same = seed(LivesLookup.found(1), T0);
        int newer = seed(LivesLookup.found(2), T0.plusHours(7));

        // THEN
        assertEquals(0, same);
        assertEquals(1, newer);
        assertEquals(2, stored().getCurrentLives());
    }

    @Test
    @DisplayName("SEED then a newer LOOKUP_FAILED: the lives are kept, only as_of moves")
    void saveSeeds_lookupFailedAfterSeed_keepsTheLives() {
        // GIVEN
        seed(LivesLookup.found(3), T0);

        // WHEN
        int written = seed(LivesLookup.studentRejected(), T0.plusHours(7));

        // THEN
        assertEquals(1, written);
        StudentLivesBalance balance = stored();
        assertEquals(3, balance.getCurrentLives());
        assertEquals(LivesBalanceSource.SEED, balance.getSource());
        assertEquals(T0.plusHours(7).toInstant(), balance.getAsOf().toInstant());
    }

    @Test
    @DisplayName("NO_ACCOUNT then a newer LOOKUP_FAILED: still no lives, marked as failed")
    void saveSeeds_lookupFailedAfterNoAccount_marksItFailed() {
        // GIVEN
        seed(LivesLookup.noAccount(), T0);

        // WHEN
        seed(LivesLookup.studentRejected(), T0.plusMinutes(11));

        // THEN
        assertNull(stored().getCurrentLives());
        assertEquals(LivesBalanceSource.LOOKUP_FAILED, stored().getSource());
    }

    @Test
    @DisplayName("One invalid answer in a run does not lose the others")
    void saveSeeds_invalidAnswerAmongValid_storesTheValidOnes() {
        // GIVEN
        List<LivesSeed> seeds = List.of(new LivesSeed("bad id", LivesLookup.studentRejected(), T0),
                new LivesSeed(STUDENT, LivesLookup.found(2), T0));

        // WHEN
        int written = store.saveSeeds(COURSE_A, seeds);

        // THEN
        assertEquals(1, written);
        assertEquals(2, stored().getCurrentLives());
    }

    @Test
    @DisplayName("NO_ACCOUNT then a newer SEED: the student got an account")
    void saveSeeds_seedAfterNoAccount_replacesIt() {
        // GIVEN
        seed(LivesLookup.noAccount(), T0);

        // WHEN
        int written = seed(LivesLookup.found(3), T0.plusMinutes(11));

        // THEN
        assertEquals(1, written);
        assertEquals(3, stored().getCurrentLives());
        assertEquals(LivesBalanceSource.SEED, stored().getSource());
        assertNull(stored().getLastEventId());
    }

    @Test
    @DisplayName("Lives above PAR-12 max_lives are stored as T08 sends them")
    void applyEvent_livesAboveMax_storedAsSent() {
        // GIVEN / WHEN
        event(COURSE_A, 9, T0, "e-1");

        // THEN
        assertEquals(9, stored().getCurrentLives());
    }

    @Test
    @DisplayName("A report read sees only the balances of its course")
    void findByCourse_twoCourses_readsOnlyTheRequestedOne() {
        // GIVEN
        event(COURSE_A, 3, T0, "e-a");
        event(COURSE_B, 1, T0, "e-b");

        // WHEN
        Map<String, StudentLivesBalance> courseA = store.findByCourse(COURSE_A);

        // THEN
        assertEquals(1, courseA.size());
        assertEquals(COURSE_A, courseA.get(STUDENT).getCourseId());
        assertEquals(3, courseA.get(STUDENT).getCurrentLives());
    }
}
