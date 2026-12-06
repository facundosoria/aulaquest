package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.practice.PracticeSnapshotFreshness;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ScopedReportRunnerTest {

    private static final int MINIMUM_SAMPLE = 5;

    private static final ReportPlan PLAN = new ReportPlan(List.of(ReportMetric.ACTIVE_STUDENTS), List.of(),
            List.of(), new ReportPlan.Period(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30),
            Instant.parse("2026-09-01T03:00:00Z"), Instant.parse("2026-10-01T03:00:00Z"), ZoneOffset.UTC));

    @Mock
    private TenantContext tenantContext;

    @Mock
    private DynamicReportExecutor executor;

    @Mock
    private PracticeSnapshotFreshness practiceFreshness;

    @InjectMocks
    private ScopedReportRunner runner;

    @Test
    @DisplayName("run - allowed caller: applies the already resolved scope first and executes the plan inside it")
    void run_allowedCaller_appliesScopeThenExecutes() {
        // GIVEN
        ReportScope scope = ReportScope.ofCourse("c-101");
        List<ReportRowDto> rows = List.of(new ReportRowDto());
        when(executor.execute(PLAN, scope, MINIMUM_SAMPLE)).thenReturn(rows);

        // WHEN
        List<ReportRowDto> result = runner.run(PLAN, scope, MINIMUM_SAMPLE);

        // THEN
        assertSame(rows, result);
        InOrder order = inOrder(tenantContext, executor);
        order.verify(tenantContext).apply(scope);
        order.verify(executor).execute(PLAN, scope, MINIMUM_SAMPLE);
    }

    @Test
    @DisplayName("run - scope application failure prevents report reads")
    void run_scopeApplicationFails_readsNothing() {
        // GIVEN
        doThrow(new AccessDeniedException("denied")).when(tenantContext).apply(ReportScope.ofCourse("c-999"));

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> runner.run(PLAN, ReportScope.ofCourse("c-999"), MINIMUM_SAMPLE));
        verifyNoInteractions(executor);
    }

    @Test
    @DisplayName("practiceSnapshotSyncOf - applies the already resolved scope first and dates the counts inside it")
    void practiceSnapshotSyncOf_allowedCaller_appliesScopeThenReadsTheRefresh() {
        // GIVEN
        ReportScope scope = ReportScope.ofCourse("c-101");
        Optional<OffsetDateTime> syncedAt = Optional.of(OffsetDateTime.parse("2026-11-06T11:30:00Z"));
        when(practiceFreshness.oldestSyncOf(scope)).thenReturn(syncedAt);

        // WHEN
        Optional<OffsetDateTime> result = runner.practiceSnapshotSyncOf(scope);

        // THEN
        assertSame(syncedAt, result);
        InOrder order = inOrder(tenantContext, practiceFreshness);
        order.verify(tenantContext).apply(scope);
        order.verify(practiceFreshness).oldestSyncOf(scope);
    }

    @Test
    @DisplayName("practiceSnapshotSyncOf - scope application failure prevents freshness reads")
    void practiceSnapshotSyncOf_scopeApplicationFails_readsNothing() {
        // GIVEN
        doThrow(new AccessDeniedException("denied")).when(tenantContext).apply(ReportScope.ofCourse("c-999"));

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> runner.practiceSnapshotSyncOf(ReportScope.ofCourse("c-999")));
        verifyNoInteractions(practiceFreshness);
    }

    @Test
    @DisplayName("practiceSnapshotSyncOf - is a read-only transaction: the scope is applied to it")
    void practiceSnapshotSyncOf_declaration_isReadOnlyTransaction() throws NoSuchMethodException {
        // GIVEN / WHEN
        Transactional transactional = ScopedReportRunner.class
                .getMethod("practiceSnapshotSyncOf", ReportScope.class).getAnnotation(Transactional.class);

        // THEN
        assertNotNull(transactional);
        assertTrue(transactional.readOnly());
    }

    @Test
    @DisplayName("run - is a read-only transaction: the supplied scope is applied without resolving authorization")
    void run_declaration_isReadOnlyTransaction() throws NoSuchMethodException {
        // GIVEN / WHEN
        Transactional transactional = ScopedReportRunner.class
                .getMethod("run", ReportPlan.class, ReportScope.class, int.class).getAnnotation(Transactional.class);

        // THEN
        assertNotNull(transactional);
        assertTrue(transactional.readOnly());
    }
}
