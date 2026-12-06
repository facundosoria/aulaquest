package ar.edu.utn.frc.tup.p4.reporting.services.lives.impl;

import ar.edu.utn.frc.tup.p4.reporting.configs.StudentLivesProperties;
import ar.edu.utn.frc.tup.p4.reporting.entities.LivesBalanceSource;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentLivesBalance;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.LivesLookup;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.LivesSeed;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.StudentLivesBalanceStore;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.StudentLivesLookupPort;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests of the background seed of the current lives from T08: which students
 * a run asks and in which order, that one student failing never blocks the
 * others, and that T08 being down pauses the course with a single WARN.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("T08StudentLivesSeeder")
class T08StudentLivesSeederTest {

    private static final String COURSE = "C-1";
    private static final Instant NOW = Instant.parse("2026-10-19T12:00:00Z");
    private static final OffsetDateTime NOW_UTC = OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC);

    @Mock
    private StudentLivesLookupPort port;

    @Mock
    private StudentLivesBalanceStore store;

    @Mock
    private LivesSeedQueue queue;

    private StudentLivesProperties properties;

    private final AtomicReference<Instant> now = new AtomicReference<>(NOW);

    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    };

    private ListAppender<ILoggingEvent> logs;
    private Logger seederLogger;
    private Level previousLevel;

    @BeforeEach
    void setUp() {
        properties = new StudentLivesProperties();
        properties.setEnabled(true);
        // The queue runs each job on the spot, so a test sees the whole run.
        when(queue.submit(anyString(), any())).thenAnswer(call -> {
            Runnable run = call.getArgument(1);
            run.run();
            return true;
        });
        seederLogger = (Logger) LoggerFactory.getLogger(T08StudentLivesSeeder.class);
        previousLevel = seederLogger.getLevel();
        seederLogger.setLevel(Level.ALL);
        logs = new ListAppender<>();
        logs.start();
        seederLogger.addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        seederLogger.detachAppender(logs);
        seederLogger.setLevel(previousLevel);
    }

    private T08StudentLivesSeeder seeder() {
        return new T08StudentLivesSeeder(properties, Optional.of(port), store, queue, clock);
    }

    private static StudentLivesBalance row(String studentId, LivesBalanceSource source, Duration age) {
        OffsetDateTime asOf = NOW_UTC.minus(age);
        Integer lives = source == LivesBalanceSource.SEED || source == LivesBalanceSource.EVENT ? 2 : null;
        return new StudentLivesBalance(COURSE, studentId, lives, source, asOf, null, asOf);
    }

    @SuppressWarnings("unchecked")
    private List<LivesSeed> savedSeeds() {
        ArgumentCaptor<List<LivesSeed>> captor = ArgumentCaptor.forClass(List.class);
        verify(store).saveSeeds(eq(COURSE), captor.capture());
        return captor.getValue();
    }

    private long warnings() {
        return logs.list.stream().filter(event -> event.getLevel() == Level.WARN).count();
    }

    @Test
    @DisplayName("Without the T08 client (flag off) nothing is scheduled")
    void requestSeed_noLookupPort_doesNothing() {
        // GIVEN
        T08StudentLivesSeeder seeder = new T08StudentLivesSeeder(properties, Optional.empty(), store, queue, clock);

        // WHEN
        seeder.requestSeed(COURSE, List.of("s-1"), Map.of());

        // THEN
        verifyNoInteractions(store, queue);
    }

    @Test
    @DisplayName("A course id outside the strict pattern is never seeded")
    void requestSeed_invalidCourse_doesNothing() {
        // GIVEN / WHEN
        seeder().requestSeed("c.1", List.of("s-1"), Map.of());
        seeder().requestSeed("all", List.of("s-1"), Map.of());

        // THEN
        verifyNoInteractions(port, store, queue);
    }

    @Test
    @DisplayName("Student ids outside the strict pattern are dropped: never asked nor stored")
    void requestSeed_invalidStudentIds_areDropped() {
        // GIVEN
        when(port.lookUp(COURSE, "s-1")).thenReturn(LivesLookup.found(3));

        // WHEN
        seeder().requestSeed(COURSE, List.of("a.b", " s-2", "s-1", ".."), Map.of());

        // THEN
        verify(port, times(1)).lookUp(anyString(), anyString());
        assertEquals(List.of(new LivesSeed("s-1", LivesLookup.found(3), NOW_UTC)), savedSeeds());
    }

    @Test
    @DisplayName("Students without a row are scheduled in the course queue and saved with the instant of the call")
    void requestSeed_studentsWithoutRow_schedulesAndSavesThem() {
        // GIVEN
        when(port.lookUp(COURSE, "s-1")).thenReturn(LivesLookup.found(3));
        when(port.lookUp(COURSE, "s-2")).thenReturn(LivesLookup.noAccount());

        // WHEN
        seeder().requestSeed(COURSE, List.of("s-1", "s-2"), Map.of());

        // THEN
        verify(queue).submit(eq(COURSE), any());
        assertEquals(List.of(new LivesSeed("s-1", LivesLookup.found(3), NOW_UTC),
                new LivesSeed("s-2", LivesLookup.noAccount(), NOW_UTC)), savedSeeds());
    }

    @Test
    @DisplayName("Rows kept by events and rows not yet due are never asked: nothing is scheduled")
    void requestSeed_eventAndFreshRows_schedulesNothing() {
        // GIVEN
        Map<String, StudentLivesBalance> known = Map.of(
                "s-event", row("s-event", LivesBalanceSource.EVENT, Duration.ofDays(30)),
                "s-seed", row("s-seed", LivesBalanceSource.SEED, Duration.ofHours(5)),
                "s-failed", row("s-failed", LivesBalanceSource.LOOKUP_FAILED, Duration.ofHours(5)),
                "s-none", row("s-none", LivesBalanceSource.NO_ACCOUNT, Duration.ofMinutes(9)));

        // WHEN
        seeder().requestSeed(COURSE, List.of("s-event", "s-seed", "s-failed", "s-none"), known);

        // THEN
        verifyNoInteractions(port, store, queue);
    }

    @Test
    @DisplayName("NO_ACCOUNT is due after 10 minutes, SEED and LOOKUP_FAILED after 6 hours, oldest first")
    void requestSeed_dueRows_asksMissingFirstThenOldest() {
        // GIVEN
        Map<String, StudentLivesBalance> known = Map.of(
                "s-none", row("s-none", LivesBalanceSource.NO_ACCOUNT, Duration.ofMinutes(11)),
                "s-seed", row("s-seed", LivesBalanceSource.SEED, Duration.ofHours(7)),
                "s-failed", row("s-failed", LivesBalanceSource.LOOKUP_FAILED, Duration.ofHours(8)));
        when(port.lookUp(eq(COURSE), anyString())).thenReturn(LivesLookup.found(1));

        // WHEN
        seeder().requestSeed(COURSE, List.of("s-none", "s-missing", "s-seed", "s-failed"), known);

        // THEN
        InOrder order = inOrder(port);
        order.verify(port).lookUp(COURSE, "s-missing");
        order.verify(port).lookUp(COURSE, "s-failed");
        order.verify(port).lookUp(COURSE, "s-seed");
        order.verify(port).lookUp(COURSE, "s-none");
    }

    @Test
    @DisplayName("At most max-seeds-per-run students are asked in one run")
    void requestSeed_moreCandidatesThanTheLimit_asksOnlyTheLimit() {
        // GIVEN
        properties.setMaxSeedsPerRun(2);
        when(port.lookUp(eq(COURSE), anyString())).thenReturn(LivesLookup.found(1));

        // WHEN
        seeder().requestSeed(COURSE, List.of("s-1", "s-2", "s-3", "s-4"), Map.of());

        // THEN
        verify(port, times(2)).lookUp(eq(COURSE), anyString());
        verify(port, never()).lookUp(COURSE, "s-3");
        assertEquals(2, savedSeeds().size());
    }

    @Test
    @DisplayName("A student T08 rejects is saved as rejected and the run goes on with the others")
    void requestSeed_studentRejected_continuesWithTheOthers() {
        // GIVEN
        when(port.lookUp(COURSE, "s-1")).thenReturn(LivesLookup.studentRejected());
        when(port.lookUp(COURSE, "s-2")).thenReturn(LivesLookup.found(2));

        // WHEN
        seeder().requestSeed(COURSE, List.of("s-1", "s-2"), Map.of());

        // THEN
        assertEquals(List.of(new LivesSeed("s-1", LivesLookup.studentRejected(), NOW_UTC),
                new LivesSeed("s-2", LivesLookup.found(2), NOW_UTC)), savedSeeds());
        assertEquals(0, warnings());
    }

    @Test
    @DisplayName("An isolated service failure after a good answer only marks that student and the run goes on")
    void requestSeed_isolatedServiceFailure_marksTheStudentAndContinues() {
        // GIVEN
        when(port.lookUp(COURSE, "s-0")).thenReturn(LivesLookup.found(3));
        when(port.lookUp(COURSE, "s-1")).thenReturn(LivesLookup.serviceUnavailable());
        when(port.lookUp(COURSE, "s-2")).thenReturn(LivesLookup.found(2));
        T08StudentLivesSeeder seeder = seeder();

        // WHEN
        seeder.requestSeed(COURSE, List.of("s-0", "s-1", "s-2"), Map.of());

        // THEN
        assertEquals(List.of(new LivesSeed("s-0", LivesLookup.found(3), NOW_UTC),
                new LivesSeed("s-1", LivesLookup.studentRejected(), NOW_UTC),
                new LivesSeed("s-2", LivesLookup.found(2), NOW_UTC)), savedSeeds());
        assertFalse(seeder.isPaused(COURSE));
        assertEquals(0, warnings());
    }

    @Test
    @DisplayName("An isolated service failure on the last student is marked too")
    void requestSeed_serviceFailureOnTheLastStudent_marksIt() {
        // GIVEN
        when(port.lookUp(COURSE, "s-0")).thenReturn(LivesLookup.found(3));
        when(port.lookUp(COURSE, "s-1")).thenReturn(LivesLookup.serviceUnavailable());

        // WHEN
        seeder().requestSeed(COURSE, List.of("s-0", "s-1"), Map.of());

        // THEN
        assertEquals(List.of(new LivesSeed("s-0", LivesLookup.found(3), NOW_UTC),
                new LivesSeed("s-1", LivesLookup.studentRejected(), NOW_UTC)), savedSeeds());
    }

    @Test
    @DisplayName("Two service failures in a row end the run, keep what it had and pause the course with one WARN")
    void requestSeed_twoServiceFailuresInARow_pausesTheCourse() {
        // GIVEN
        when(port.lookUp(COURSE, "s-0")).thenReturn(LivesLookup.found(2));
        when(port.lookUp(COURSE, "s-1")).thenReturn(LivesLookup.serviceUnavailable());
        when(port.lookUp(COURSE, "s-2")).thenReturn(LivesLookup.serviceUnavailable());
        T08StudentLivesSeeder seeder = seeder();

        // WHEN
        seeder.requestSeed(COURSE, List.of("s-0", "s-1", "s-2", "s-3"), Map.of());
        now.set(NOW.plus(Duration.ofMinutes(4)));
        seeder.requestSeed(COURSE, List.of("s-3"), Map.of());

        // THEN
        verify(port, never()).lookUp(COURSE, "s-3");
        assertEquals(List.of(new LivesSeed("s-0", LivesLookup.found(2), NOW_UTC)), savedSeeds());
        verify(queue, times(1)).submit(eq(COURSE), any());
        assertTrue(seeder.isPaused(COURSE));
        assertEquals(1, warnings());
    }

    @Test
    @DisplayName("A service failure on the first call pauses the course; the pause lasts service-failure-backoff")
    void requestSeed_firstCallFails_pausesThenAsksAgain() {
        // GIVEN
        when(port.lookUp(COURSE, "s-1")).thenReturn(LivesLookup.serviceUnavailable(), LivesLookup.found(3));
        when(port.lookUp("C-2", "s-9")).thenReturn(LivesLookup.found(1));
        T08StudentLivesSeeder seeder = seeder();
        seeder.requestSeed(COURSE, List.of("s-1"), Map.of());
        verify(store, never()).saveSeeds(anyString(), anyList());

        // WHEN
        seeder.requestSeed("C-2", List.of("s-9"), Map.of());
        now.set(NOW.plus(Duration.ofMinutes(5)));
        seeder.requestSeed(COURSE, List.of("s-1"), Map.of());

        // THEN
        verify(port, times(2)).lookUp(COURSE, "s-1");
        verify(port).lookUp("C-2", "s-9");
        assertFalse(seeder.isPaused(COURSE));
    }

    @Test
    @DisplayName("A new pause after the first one expired warns again, once")
    void requestSeed_newFailureAfterThePause_warnsOncePerPause() {
        // GIVEN
        when(port.lookUp(eq(COURSE), anyString())).thenReturn(LivesLookup.serviceUnavailable());
        T08StudentLivesSeeder seeder = seeder();
        seeder.requestSeed(COURSE, List.of("s-1"), Map.of());

        // WHEN
        now.set(NOW.plus(Duration.ofMinutes(6)));
        seeder.requestSeed(COURSE, List.of("s-2"), Map.of());

        // THEN
        assertEquals(2, warnings());
        verify(store, never()).saveSeeds(anyString(), anyList());
    }

    @Test
    @DisplayName("A suspect failing again is stored as LOOKUP_FAILED, without a new pause nor WARN")
    void requestSeed_suspectFailsAgain_isStoredWithoutPausing() {
        // GIVEN
        when(port.lookUp(COURSE, "s-1")).thenReturn(LivesLookup.serviceUnavailable());
        T08StudentLivesSeeder seeder = seeder();
        seeder.requestSeed(COURSE, List.of("s-1"), Map.of());

        // WHEN
        now.set(NOW.plus(Duration.ofMinutes(6)));
        seeder.requestSeed(COURSE, List.of("s-1"), Map.of());

        // THEN
        assertEquals(1, warnings());
        assertFalse(seeder.isPaused(COURSE));
        assertEquals(List.of(new LivesSeed("s-1", LivesLookup.studentRejected(),
                OffsetDateTime.ofInstant(NOW.plus(Duration.ofMinutes(6)), ZoneOffset.UTC))), savedSeeds());
    }

    @Test
    @DisplayName("A suspect that T08 answers again leaves the suspects and counts as usual")
    void requestSeed_suspectAnswersAgain_leavesTheSuspects() {
        // GIVEN: s-1 pauses the course, then answers; later s-1 and s-2 fail in a row
        when(port.lookUp(COURSE, "s-1")).thenReturn(LivesLookup.serviceUnavailable(), LivesLookup.found(2),
                LivesLookup.serviceUnavailable());
        when(port.lookUp(COURSE, "s-0")).thenReturn(LivesLookup.found(1));
        when(port.lookUp(COURSE, "s-2")).thenReturn(LivesLookup.serviceUnavailable());
        T08StudentLivesSeeder seeder = seeder();
        seeder.requestSeed(COURSE, List.of("s-1"), Map.of());
        now.set(NOW.plus(Duration.ofMinutes(5)));
        seeder.requestSeed(COURSE, List.of("s-1"), Map.of());

        // WHEN
        now.set(NOW.plus(Duration.ofMinutes(10)));
        seeder.requestSeed(COURSE, List.of("s-0", "s-1", "s-2"), Map.of());

        // THEN: s-1 is no longer a suspect, so s-1 then s-2 failing is T08 down
        assertTrue(seeder.isPaused(COURSE));
        assertEquals(2, warnings());
    }

    @Test
    @DisplayName("The student that paused the course goes last in the next run")
    void requestSeed_afterAPause_theStudentThatFailedGoesLast() {
        // GIVEN
        when(port.lookUp(COURSE, "s-1")).thenReturn(LivesLookup.serviceUnavailable());
        when(port.lookUp(COURSE, "s-2")).thenReturn(LivesLookup.found(2));
        when(port.lookUp(COURSE, "s-3")).thenReturn(LivesLookup.found(1));
        T08StudentLivesSeeder seeder = seeder();
        seeder.requestSeed(COURSE, List.of("s-1", "s-2", "s-3"), Map.of());

        // WHEN
        now.set(NOW.plus(Duration.ofMinutes(5)));
        seeder.requestSeed(COURSE, List.of("s-1", "s-2", "s-3"), Map.of());

        // THEN
        InOrder order = inOrder(port);
        order.verify(port).lookUp(COURSE, "s-1");
        order.verify(port).lookUp(COURSE, "s-2");
        order.verify(port).lookUp(COURSE, "s-3");
        order.verify(port).lookUp(COURSE, "s-1");
    }

    @Test
    @DisplayName("Review scenario: T08 failing only for s-1 never keeps s-2 and s-3 from being seeded")
    void requestSeed_oneStudentAlwaysFailing_theOthersAreSeeded() {
        // GIVEN: a store that keeps what the runs write, and s-0 already seeded
        Map<String, StudentLivesBalance> known = new HashMap<>();
        known.put("s-0", row("s-0", LivesBalanceSource.SEED, Duration.ZERO));
        when(port.lookUp(eq(COURSE), anyString())).thenAnswer(call ->
                "s-1".equals(call.getArgument(1)) ? LivesLookup.serviceUnavailable() : LivesLookup.found(2));
        when(store.saveSeeds(eq(COURSE), anyList())).thenAnswer(call -> {
            List<LivesSeed> seeds = call.getArgument(1);
            seeds.forEach(seed -> known.put(seed.studentId(), seed.toBalance(COURSE)));
            return seeds.size();
        });
        T08StudentLivesSeeder seeder = seeder();

        // WHEN: 50 refreshes of the panel, one per minute
        for (int refresh = 0; refresh < 50; refresh++) {
            seeder.requestSeed(COURSE, List.of("s-0", "s-1", "s-2", "s-3"), Map.copyOf(known));
            now.set(now.get().plus(Duration.ofMinutes(1)));
        }

        // THEN
        verify(port, atLeastOnce()).lookUp(COURSE, "s-2");
        verify(port, atLeastOnce()).lookUp(COURSE, "s-3");
        assertEquals(LivesBalanceSource.SEED, known.get("s-2").getSource());
        assertEquals(LivesBalanceSource.SEED, known.get("s-3").getSource());
        assertEquals(LivesBalanceSource.LOOKUP_FAILED, known.get("s-1").getSource());
    }

    /** What the fake store and port saw over many refreshes. */
    private record Simulation(Map<String, StudentLivesBalance> known, Map<String, Integer> asked) {
    }

    // A store that keeps the rows like V51 (a LOOKUP_FAILED over a SEED keeps
    // the lives and moves as_of) and a T08 that fails as a service for the bad
    // students; one refresh of the panel per minute.
    private Simulation simulate(List<String> roster, Set<String> bad, Map<String, StudentLivesBalance> start,
                                int refreshes) {
        Map<String, StudentLivesBalance> known = new HashMap<>(start);
        Map<String, Integer> asked = new HashMap<>();
        when(port.lookUp(eq(COURSE), anyString())).thenAnswer(call -> {
            String studentId = call.getArgument(1);
            asked.merge(studentId, 1, Integer::sum);
            return bad.contains(studentId) ? LivesLookup.serviceUnavailable() : LivesLookup.found(2);
        });
        when(store.saveSeeds(eq(COURSE), anyList())).thenAnswer(call -> {
            List<LivesSeed> seeds = call.getArgument(1);
            for (LivesSeed seed : seeds) {
                StudentLivesBalance stored = known.get(seed.studentId());
                StudentLivesBalance next = seed.toBalance(COURSE);
                if (stored != null && stored.getSource() == LivesBalanceSource.SEED
                        && next.getSource() == LivesBalanceSource.LOOKUP_FAILED) {
                    stored.setAsOf(next.getAsOf());
                } else {
                    known.put(seed.studentId(), next);
                }
            }
            return seeds.size();
        });
        T08StudentLivesSeeder seeder = seeder();
        for (int refresh = 0; refresh < refreshes; refresh++) {
            seeder.requestSeed(COURSE, roster, Map.copyOf(known));
            now.set(now.get().plus(Duration.ofMinutes(1)));
        }
        return new Simulation(known, asked);
    }

    @Test
    @DisplayName("Two bad students at the start of the roster: after a few runs the rest is seeded, two WARN in all")
    void simulate_twoBadAtTheStart_theRestIsSeeded() {
        // GIVEN / WHEN
        Simulation result = simulate(List.of("s-1", "s-2", "s-3", "s-4"), Set.of("s-1", "s-2"), Map.of(), 120);

        // THEN
        assertEquals(LivesBalanceSource.SEED, result.known().get("s-3").getSource());
        assertEquals(LivesBalanceSource.SEED, result.known().get("s-4").getSource());
        assertEquals(LivesBalanceSource.LOOKUP_FAILED, result.known().get("s-1").getSource());
        assertEquals(LivesBalanceSource.LOOKUP_FAILED, result.known().get("s-2").getSource());
        assertEquals(2, warnings());
    }

    @Test
    @DisplayName("Three bad students at the start: three pauses, then everyone has a row")
    void simulate_threeBadAtTheStart_theRestIsSeeded() {
        // GIVEN / WHEN
        Simulation result = simulate(List.of("s-1", "s-2", "s-3", "s-4", "s-5"), Set.of("s-1", "s-2", "s-3"),
                Map.of(), 120);

        // THEN
        assertEquals(LivesBalanceSource.SEED, result.known().get("s-4").getSource());
        assertEquals(LivesBalanceSource.SEED, result.known().get("s-5").getSource());
        assertEquals(5, result.known().size());
        assertEquals(3, warnings());
    }

    @Test
    @DisplayName("Two bad students in the middle: one pause, then the rest is seeded")
    void simulate_twoBadInTheMiddle_theRestIsSeeded() {
        // GIVEN / WHEN
        Simulation result = simulate(List.of("s-0", "s-1", "s-2", "s-3"), Set.of("s-1", "s-2"), Map.of(), 120);

        // THEN
        assertEquals(LivesBalanceSource.SEED, result.known().get("s-0").getSource());
        assertEquals(LivesBalanceSource.SEED, result.known().get("s-3").getSource());
        assertEquals(LivesBalanceSource.LOOKUP_FAILED, result.known().get("s-1").getSource());
        assertEquals(1, warnings());
    }

    @Test
    @DisplayName("A single bad student as the only candidate warns once, not every five minutes")
    void simulate_singleBadOnlyCandidate_warnsOnce() {
        // GIVEN / WHEN: 13 hours of refreshes, so its LOOKUP_FAILED row falls due twice
        Simulation result = simulate(List.of("s-1"), Set.of("s-1"), Map.of(), 800);

        // THEN
        assertEquals(1, warnings());
        assertEquals(LivesBalanceSource.LOOKUP_FAILED, result.known().get("s-1").getSource());
        assertTrue(result.asked().get("s-1") >= 3, "asked again when due: " + result.asked());
    }

    @Test
    @DisplayName("Seeded students fall due and are asked again even with bad students in the roster")
    void simulate_dueSeedsWithBadStudents_areAskedAgain() {
        // GIVEN: s-0 and s-3 seeded, s-1 and s-2 always failing
        Map<String, StudentLivesBalance> start = Map.of(
                "s-0", row("s-0", LivesBalanceSource.SEED, Duration.ZERO),
                "s-3", row("s-3", LivesBalanceSource.SEED, Duration.ZERO));

        // WHEN: 13 hours of refreshes, two reseed ages
        Simulation result = simulate(List.of("s-0", "s-1", "s-2", "s-3"), Set.of("s-1", "s-2"), start, 800);

        // THEN
        assertTrue(result.asked().getOrDefault("s-0", 0) >= 2, "s-0 reseeded: " + result.asked());
        assertTrue(result.asked().getOrDefault("s-3", 0) >= 2, "s-3 reseeded: " + result.asked());
        assertEquals(2, result.known().get("s-0").getCurrentLives());
    }

    @Test
    @DisplayName("A save that fails is logged and never thrown to the queue")
    void requestSeed_saveFails_doesNotThrow() {
        // GIVEN
        when(port.lookUp(COURSE, "s-1")).thenReturn(LivesLookup.found(4));
        when(store.saveSeeds(eq(COURSE), anyList())).thenThrow(new DataAccessResourceFailureException("down"));

        // WHEN / THEN
        assertDoesNotThrow(() -> seeder().requestSeed(COURSE, List.of("s-1"), Map.of()));
        assertEquals(1, warnings());
    }

    @Test
    @DisplayName("A panel without students schedules nothing")
    void requestSeed_noStudents_doesNothing() {
        // GIVEN / WHEN
        seeder().requestSeed(COURSE, List.of(), Map.of());

        // THEN
        verifyNoInteractions(port, store, queue);
    }
}
