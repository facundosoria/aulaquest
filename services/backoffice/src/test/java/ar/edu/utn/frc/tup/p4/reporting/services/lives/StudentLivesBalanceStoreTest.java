package ar.edu.utn.frc.tup.p4.reporting.services.lives;

import ar.edu.utn.frc.tup.p4.reporting.entities.LivesBalanceSource;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentLivesBalance;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentLivesBalanceRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests of the store of the current lives (V51): the scope each transaction
 * applies, and which upsert each answer of T08 goes to.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("StudentLivesBalanceStore")
class StudentLivesBalanceStoreTest {

    private static final String COURSE = "C-1";
    private static final OffsetDateTime AS_OF = OffsetDateTime.of(2026, 10, 18, 12, 0, 0, 0, ZoneOffset.UTC);

    @Mock
    private StudentLivesBalanceRepository repository;

    @Mock
    private TenantContext tenantContext;

    private StudentLivesBalanceStore store;

    @BeforeEach
    void setUp() {
        store = new StudentLivesBalanceStore(repository, tenantContext);
    }

    @Test
    @DisplayName("The balances of a course are read in the scope of that course, by student")
    void findByCourse_storedRows_returnsThemByStudentInTheCourseScope() {
        // GIVEN
        StudentLivesBalance balance = new StudentLivesBalance(COURSE, "s-1", 2, LivesBalanceSource.EVENT,
                AS_OF, "e-1", AS_OF);
        when(repository.findByCourseId(COURSE)).thenReturn(List.of(balance));

        // WHEN
        Map<String, StudentLivesBalance> balances = store.findByCourse(COURSE);

        // THEN
        verify(tenantContext).apply(ReportScope.ofCourse(COURSE));
        assertEquals(Map.of("s-1", balance), balances);
    }

    @Test
    @DisplayName("An event is written in the platform scope and reports whether it was written")
    void applyEvent_writtenAndStale_reportsWhetherWritten() {
        // GIVEN
        StudentLivesBalance newer = new StudentLivesBalance(COURSE, "s-1", 2, LivesBalanceSource.EVENT,
                AS_OF, "e-1", AS_OF);
        StudentLivesBalance older = new StudentLivesBalance(COURSE, "s-1", 1, LivesBalanceSource.EVENT,
                AS_OF.minusHours(1), "e-0", AS_OF);
        when(repository.upsertFromEvent(newer)).thenReturn(1);
        when(repository.upsertFromEvent(older)).thenReturn(0);

        // WHEN
        boolean newerWritten = store.applyEvent(newer);
        boolean olderWritten = store.applyEvent(older);

        // THEN
        assertTrue(newerWritten);
        assertFalse(olderWritten);
        verify(tenantContext, times(2)).apply(ReportScope.all());
    }

    @Test
    @DisplayName("FOUND goes to the seed upsert, NO_ACCOUNT and rejected to the one without lives")
    void saveSeeds_mixedAnswers_routesEachAnswerAndCountsTheWrittenRows() {
        // GIVEN
        List<LivesSeed> seeds = List.of(
                new LivesSeed("s-found", LivesLookup.found(5), AS_OF),
                new LivesSeed("s-none", LivesLookup.noAccount(), AS_OF),
                new LivesSeed("s-bad", LivesLookup.studentRejected(), AS_OF),
                new LivesSeed("s-down", LivesLookup.serviceUnavailable(), AS_OF));
        when(repository.upsertSeed(any())).thenReturn(1);
        when(repository.upsertNoAccount(any())).thenReturn(1);
        when(repository.upsertLookupFailed(any())).thenReturn(0);

        // WHEN
        int written = store.saveSeeds(COURSE, seeds);

        // THEN
        verify(tenantContext).apply(ReportScope.ofCourse(COURSE));
        assertEquals(2, written);
        ArgumentCaptor<StudentLivesBalance> seeded = ArgumentCaptor.forClass(StudentLivesBalance.class);
        verify(repository).upsertSeed(seeded.capture());
        assertEquals(5, seeded.getValue().getCurrentLives());
        assertEquals(LivesBalanceSource.SEED, seeded.getValue().getSource());
        assertNull(seeded.getValue().getLastEventId());
        ArgumentCaptor<StudentLivesBalance> noAccount = ArgumentCaptor.forClass(StudentLivesBalance.class);
        verify(repository).upsertNoAccount(noAccount.capture());
        assertEquals(LivesBalanceSource.NO_ACCOUNT, noAccount.getValue().getSource());
        ArgumentCaptor<StudentLivesBalance> failed = ArgumentCaptor.forClass(StudentLivesBalance.class);
        verify(repository).upsertLookupFailed(failed.capture());
        assertEquals(LivesBalanceSource.LOOKUP_FAILED, failed.getValue().getSource());
        assertNull(failed.getValue().getCurrentLives());
    }

    @Test
    @DisplayName("Answers that would break a V51 rule are skipped, so the others are still stored")
    void saveSeeds_invalidAnswers_areSkippedAndTheRestStored() {
        // GIVEN
        List<LivesSeed> seeds = List.of(
                new LivesSeed("a.b", LivesLookup.studentRejected(), AS_OF),
                new LivesSeed(" s-1", LivesLookup.found(2), AS_OF),
                new LivesSeed("s-neg", new LivesLookup(LivesLookupStatus.FOUND, -1), AS_OF),
                new LivesSeed("s-null", new LivesLookup(LivesLookupStatus.FOUND, null), AS_OF),
                new LivesSeed("s-ok", LivesLookup.found(3), AS_OF));
        when(repository.upsertSeed(any())).thenReturn(1);

        // WHEN
        int written = store.saveSeeds(COURSE, seeds);

        // THEN
        assertEquals(1, written);
        verify(repository, times(1)).upsertSeed(any());
        verify(repository, never()).upsertLookupFailed(any());
    }

    @Test
    @DisplayName("A course id outside the pattern stores nothing")
    void saveSeeds_invalidCourse_storesNothing() {
        // GIVEN / WHEN
        int written = store.saveSeeds("all", List.of(new LivesSeed("s-1", LivesLookup.found(3), AS_OF)));

        // THEN
        assertEquals(0, written);
        verify(repository, never()).upsertSeed(any());
    }
}
