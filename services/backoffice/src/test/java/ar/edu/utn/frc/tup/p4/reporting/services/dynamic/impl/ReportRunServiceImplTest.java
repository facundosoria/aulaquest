package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.impl;

import ar.edu.utn.frc.tup.p4.administration.services.SystemSettingService;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRangeDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRunRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRunResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.DataFreshnessProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.MinimumSampleProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.ReadModelFreshnessProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ReportMetricAvailability;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ReportTemplateLookup;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.InvalidReportDefinitionException;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportDefinitionValidator;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportEngineProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportPeriodResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportPlan;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportScopeGuard;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ScopedReportRunner;
import ar.edu.utn.frc.tup.p4.reporting.services.practice.PracticeSnapshotFreshness;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.ACTIVE_STUDENTS;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.APPROVAL_RATE;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.CSAT_SATISFIED_PCT;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.AI_TUTOR_USAGE;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.DROPOUT_RATE;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.LATE_SUBMISSIONS;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.PROMOTION_RATE;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.RISK_DISTRIBUTION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ReportRunServiceImplTest {

    /** Noon of 2026-10-03 in Cordoba (UTC-3). */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-03T15:00:00Z"), ZoneOffset.UTC);

    private static final String COURSE = "c-101";

    private static final String CALLER = "usr-7";

    private static final long TEMPLATE_ID = 42L;

    @Mock
    private ReportScopeGuard scopeGuard;

    @Mock
    private ScopedReportRunner runner;

    @Mock
    private ReadModelFreshnessProvider readModelFreshnessProvider;

    @Mock
    private DataFreshnessProvider ingestionFreshnessProvider;

    @Mock
    private ObjectProvider<Clock> clocks;

    /** No SYS-05 bean: the engine properties give the period limits. */
    @Mock
    private ObjectProvider<SystemSettingService> systemSettings;

    @Mock
    private ReportTemplateLookup templateLookup;

    @Mock
    private ReportMetricAvailability availability;

    @Mock
    private MinimumSampleProvider minimumSampleProvider;

    @Mock
    private PracticeSnapshotFreshness practiceFreshness;

    /** What the read model holds: the projector may be behind the ingestion. */
    private final DataFreshnessDto readModelFreshness = DataFreshnessDto.builder().thresholdMinutes(15)
            .stale(true).build();

    /** What was ingested, whether it reached the read model or not. */
    private final DataFreshnessDto ingestionFreshness = DataFreshnessDto.builder().thresholdMinutes(15).build();

    private static final ReportScope COURSE_SCOPE = ReportScope.ofCourse(COURSE);

    private static final ReportScope PLATFORM_SCOPE = ReportScope.all();

    private ReportRunServiceImpl service;

    @BeforeEach
    void createService() {
        when(clocks.getIfAvailable(any())).thenReturn(CLOCK);
        ReportPeriodResolver periodResolver = new ReportPeriodResolver(new ReportEngineProperties(), clocks,
                systemSettings);
        service = new ReportRunServiceImpl(new ReportDefinitionValidator(), periodResolver, scopeGuard, runner,
                readModelFreshnessProvider, ingestionFreshnessProvider, templateLookup, availability,
                minimumSampleProvider, practiceFreshness);
        lenient().when(scopeGuard.resolve(COURSE)).thenReturn(COURSE_SCOPE);
        lenient().when(scopeGuard.resolve(null)).thenReturn(PLATFORM_SCOPE);
        lenient().when(readModelFreshnessProvider.freshness()).thenReturn(readModelFreshness);
        lenient().when(ingestionFreshnessProvider.freshnessOf(any())).thenReturn(ingestionFreshness);
        lenient().when(availability.availableMetrics()).thenReturn(EnumSet.allOf(ReportMetric.class));
    }

    private static ReportConfigDto config(ReportMetric... metrics) {
        return ReportConfigDto.builder().courseId(COURSE).metrics(List.of(metrics)).build();
    }

    private static ReportRunRequestDto inline(ReportConfigDto config) {
        return ReportRunRequestDto.builder().config(config).build();
    }

    private static ReportRunRequestDto template() {
        return ReportRunRequestDto.builder().templateId(TEMPLATE_ID).build();
    }

    private static List<ReportRowDto> rows(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> ReportRowDto.builder()
                        .dimensions(Map.of(ReportDimension.CHALLENGE, "ch-%02d".formatted(index)))
                        .values(Map.of(ACTIVE_STUDENTS, BigDecimal.valueOf(index)))
                        .build())
                .toList();
    }

    private void givenSavedConfig(ReportConfigDto saved) {
        when(scopeGuard.callerId()).thenReturn(CALLER);
        when(templateLookup.findOwnedConfig(TEMPLATE_ID, CALLER)).thenReturn(Optional.ofNullable(saved));
    }

    private ReportPlan planSentToTheRunner8() {
        ArgumentCaptor<ReportPlan> plan = ArgumentCaptor.forClass(ReportPlan.class);
        verify(runner).run(plan.capture(), any(), eq(8));
        return plan.getValue();
    }

    private ReportPlan planSentToTheRunner() {
        ArgumentCaptor<ReportPlan> plan = ArgumentCaptor.forClass(ReportPlan.class);
        verify(runner).run(plan.capture(), any(), anyInt());
        return plan.getValue();
    }

    @Test
    @DisplayName("run - filters and sorts every row before the page, and the total counts the matching ones")
    void run_rangeAndSort_pagesTheMatchingRowsInTheRequestedOrder() {
        // GIVEN: ten challenges with 0 to 9 active students, the ones with 3 or more, most first
        ReportConfigDto config = ReportConfigDto.builder().courseId(COURSE).metrics(List.of(ACTIVE_STUDENTS))
                .groupBy(List.of(ReportDimension.CHALLENGE)).build();
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(rows(10));
        ReportRunRequestDto request = ReportRunRequestDto.builder().config(config).page(1).size(2)
                .ranges(List.of(ReportRangeDto.builder().metric(ACTIVE_STUDENTS).min(BigDecimal.valueOf(3)).build()))
                .sort(List.of("ACTIVE_STUDENTS,desc")).build();

        // WHEN
        ReportRunResponseDto response = service.run(request);

        // THEN: 9, 8 | 7, 6 | 5, 4 | 3
        assertEquals(List.of("ch-07", "ch-06"), response.getRows().stream()
                .map(row -> row.getDimensions().get(ReportDimension.CHALLENGE)).toList());
        assertEquals(7L, response.getTotalElements());
        assertEquals(10L, response.getUnfilteredElements());
    }

    @Test
    @DisplayName("run - a sort on a metric the report does not ask for fails after the scope, before the run")
    void run_sortOutOfTheReport_failsBeforeRunning() {
        // GIVEN
        ReportRunRequestDto request = ReportRunRequestDto.builder().config(config(ACTIVE_STUDENTS))
                .sort(List.of("APPROVAL_RATE,desc")).build();

        // WHEN / THEN
        assertThrows(InvalidReportDefinitionException.class, () -> service.run(request));
        verify(scopeGuard).resolve(COURSE);
        verifyNoInteractions(runner);
    }

    @Test
    @DisplayName("run - a course the caller may not read answers 403 even with a key out of the report")
    void run_forbiddenCourseAndKeyOutOfTheReport_answers403First() {
        // GIVEN
        when(scopeGuard.resolve(COURSE)).thenThrow(new AccessDeniedException("denied"));
        ReportRunRequestDto request = ReportRunRequestDto.builder().config(config(ACTIVE_STUDENTS))
                .sort(List.of("APPROVAL_RATE,desc")).build();

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> service.run(request));
        verifyNoInteractions(runner);
    }

    @Test
    @DisplayName("run resolves authorization once before the transactional runner and reuses it for freshness")
    void run_practiceMetric_resolvesOnceBeforeTransactionAndReusesScope() throws NoSuchMethodException {
        // GIVEN
        when(minimumSampleProvider.getMinimumSample()).thenReturn(8);
        when(runner.run(any(), eq(COURSE_SCOPE), eq(8))).thenReturn(List.of());

        // WHEN
        service.run(inline(config(LATE_SUBMISSIONS, CSAT_SATISFIED_PCT)));

        // THEN
        InOrder order = inOrder(minimumSampleProvider, scopeGuard, runner);
        order.verify(scopeGuard).resolve(COURSE);
        order.verify(minimumSampleProvider).getMinimumSample();
        order.verify(runner).run(any(), eq(COURSE_SCOPE), eq(8));
        order.verify(runner).practiceSnapshotSyncOf(COURSE_SCOPE);
        verify(scopeGuard, times(1)).resolve(COURSE);
        assertNull(ReportRunServiceImpl.class.getAnnotation(Transactional.class));
        assertNull(ReportRunServiceImpl.class.getMethod("run", ReportRunRequestDto.class)
                .getAnnotation(Transactional.class));
    }

    @Test
    @DisplayName("run - inline config: runs the validated plan in the course and answers its rows and freshness")
    void run_inlineConfig_returnsRowsAndFreshness() {
        // GIVEN
        ReportConfigDto config = ReportConfigDto.builder().courseId("  c-101 ")
                .metrics(List.of(APPROVAL_RATE, ACTIVE_STUDENTS, APPROVAL_RATE))
                .groupBy(List.of(ReportDimension.WEEK)).riskLevels(List.of(RiskLevel.RED))
                .from(LocalDate.of(2026, 9, 1)).to(LocalDate.of(2026, 9, 30)).build();
        List<ReportRowDto> rows = rows(2);
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(rows);

        // WHEN
        ReportRunResponseDto response = service.run(inline(config));

        // THEN
        ReportPlan plan = planSentToTheRunner();
        assertEquals(List.of(APPROVAL_RATE, ACTIVE_STUDENTS), plan.metrics());
        assertEquals(List.of(ReportDimension.WEEK), plan.groupBy());
        assertEquals(List.of(RiskLevel.RED), plan.riskLevels());
        assertEquals(LocalDate.of(2026, 9, 1), plan.period().from());
        assertEquals(LocalDate.of(2026, 9, 30), plan.period().to());
        assertEquals(List.of(APPROVAL_RATE, ACTIVE_STUDENTS), response.getMetrics());
        assertEquals(List.of(ReportDimension.WEEK), response.getGroupBy());
        assertEquals(rows, response.getRows());
        assertEquals(List.of(), response.getUnavailableMetrics());
        assertEquals(0, response.getPage());
        assertEquals(ReportRunRequestDto.DEFAULT_PAGE_SIZE, response.getSize());
        assertEquals(2L, response.getTotalElements());
        assertSame(readModelFreshness, response.getFreshness());
        verifyNoInteractions(templateLookup, ingestionFreshnessProvider);
    }

    @Test
    @DisplayName("run - activity metric: the freshness is the one of the read model, asked after the read")
    void run_activityMetric_answersTheReadModelFreshnessAfterTheRead() {
        // GIVEN: the ingestion is up to date, but the projector fell behind
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(rows(1));

        // WHEN
        ReportRunResponseDto response = service.run(inline(config(ACTIVE_STUDENTS)));

        // THEN
        assertSame(readModelFreshness, response.getFreshness());
        assertNotSame(ingestionFreshness, response.getFreshness());
        assertTrue(response.getFreshness().isStale());
        InOrder order = inOrder(runner, readModelFreshnessProvider);
        order.verify(runner).run(any(), eq(COURSE_SCOPE), anyInt());
        order.verify(readModelFreshnessProvider).freshness();
        verifyNoInteractions(ingestionFreshnessProvider);
    }

    @Test
    @DisplayName("run - late submissions only: dated by the refresh of the counts, never by the events of T05")
    void run_lateSubmissionsOnly_answersTheFreshnessOfTheRefresh() {
        // GIVEN: the events of T05 may be fresh or off, the figure is as old as its refresh
        OffsetDateTime syncedAt = OffsetDateTime.parse("2026-10-03T14:40:00Z");
        DataFreshnessDto snapshotFreshness = DataFreshnessDto.builder().thresholdMinutes(90).stale(true).build();
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(rows(1));
        when(runner.practiceSnapshotSyncOf(COURSE_SCOPE)).thenReturn(Optional.of(syncedAt));
        when(practiceFreshness.freshnessOf(null, syncedAt)).thenReturn(snapshotFreshness);

        // WHEN
        ReportRunResponseDto response = service.run(inline(config(LATE_SUBMISSIONS)));

        // THEN
        assertSame(snapshotFreshness, response.getFreshness());
        InOrder order = inOrder(runner, practiceFreshness);
        order.verify(runner).run(any(), eq(COURSE_SCOPE), anyInt());
        order.verify(runner).practiceSnapshotSyncOf(COURSE_SCOPE);
        verifyNoInteractions(ingestionFreshnessProvider, readModelFreshnessProvider);
    }

    @Test
    @DisplayName("run - late submissions of a course never refreshed: the freshness has no instant")
    void run_lateSubmissionsNeverRefreshed_answersTheFreshnessWithoutAnInstant() {
        // GIVEN
        DataFreshnessDto neverRefreshed = DataFreshnessDto.builder().thresholdMinutes(90).stale(true).build();
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(List.of());
        when(runner.practiceSnapshotSyncOf(COURSE_SCOPE)).thenReturn(Optional.empty());
        when(practiceFreshness.freshnessOf(null, null)).thenReturn(neverRefreshed);

        // WHEN
        ReportRunResponseDto response = service.run(inline(config(LATE_SUBMISSIONS)));

        // THEN
        assertSame(neverRefreshed, response.getFreshness());
    }

    @Test
    @DisplayName("run - platform report of late submissions: the refresh is dated in the platform scope")
    void run_lateSubmissionsOnThePlatform_datesTheRefreshWithoutCourse() {
        // GIVEN
        ReportConfigDto platform = ReportConfigDto.builder().metrics(List.of(LATE_SUBMISSIONS)).build();
        when(runner.run(any(), eq(PLATFORM_SCOPE), anyInt())).thenReturn(List.of());

        // WHEN
        service.run(inline(platform));

        // THEN
        verify(runner).practiceSnapshotSyncOf(PLATFORM_SCOPE);
    }

    @Test
    @DisplayName("run - late submissions with an activity metric: the read model freshness is joined with the refresh")
    void run_lateSubmissionsWithActivity_joinsTheReadModelFreshnessWithTheRefresh() {
        // GIVEN
        OffsetDateTime syncedAt = OffsetDateTime.parse("2026-10-03T14:50:00Z");
        DataFreshnessDto joined = DataFreshnessDto.builder().thresholdMinutes(15).build();
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(rows(1));
        when(runner.practiceSnapshotSyncOf(COURSE_SCOPE)).thenReturn(Optional.of(syncedAt));
        when(practiceFreshness.freshnessOf(readModelFreshness, syncedAt)).thenReturn(joined);

        // WHEN
        ReportRunResponseDto response = service.run(inline(config(ACTIVE_STUDENTS, LATE_SUBMISSIONS)));

        // THEN: the events of T05 are not asked for the counts, only the read model for the activity
        assertSame(joined, response.getFreshness());
        verify(readModelFreshnessProvider).freshness();
        verifyNoInteractions(ingestionFreshnessProvider);
    }

    @Test
    @DisplayName("run - late submissions with a survey metric: the ingestion of the survey theme only, plus the refresh")
    void run_lateSubmissionsWithSurvey_asksTheIngestionOfTheSurveyThemeOnly() {
        // GIVEN
        OffsetDateTime syncedAt = OffsetDateTime.parse("2026-10-03T14:50:00Z");
        DataFreshnessDto joined = DataFreshnessDto.builder().thresholdMinutes(15).build();
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(rows(1));
        when(runner.practiceSnapshotSyncOf(COURSE_SCOPE)).thenReturn(Optional.of(syncedAt));
        when(practiceFreshness.freshnessOf(ingestionFreshness, syncedAt)).thenReturn(joined);

        // WHEN
        ReportRunResponseDto response = service.run(inline(config(CSAT_SATISFIED_PCT, LATE_SUBMISSIONS)));

        // THEN: T05 is not among the themes asked to the ingestion
        assertSame(joined, response.getFreshness());
        verify(ingestionFreshnessProvider).freshnessOf(List.of("T02"));
        verify(readModelFreshnessProvider, never()).freshness();
    }

    @Test
    @DisplayName("run - late submissions the catalog does not offer: nothing of the refresh is read or dated")
    void run_lateSubmissionsNotOffered_keepsTheIngestionFreshness() {
        // GIVEN: the metric waits for its contract, so it does not run
        when(availability.availableMetrics()).thenReturn(EnumSet.of(ACTIVE_STUDENTS));
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(List.of());

        // WHEN
        ReportRunResponseDto response = service.run(inline(config(LATE_SUBMISSIONS)));

        // THEN
        assertEquals(List.of(LATE_SUBMISSIONS), response.getUnavailableMetrics());
        assertSame(ingestionFreshness, response.getFreshness());
        verify(runner, never()).practiceSnapshotSyncOf(any());
        verifyNoInteractions(practiceFreshness);
    }

    @Test
    @DisplayName("run - no dates: the plan covers the default 30 days up to today in Cordoba")
    void run_withoutDates_usesTheDefaultPeriod() {
        // GIVEN
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(List.of());

        // WHEN
        service.run(inline(config(ACTIVE_STUDENTS)));

        // THEN
        ReportPlan plan = planSentToTheRunner();
        assertEquals(LocalDate.of(2026, 9, 4), plan.period().from());
        assertEquals(LocalDate.of(2026, 10, 3), plan.period().to());
    }

    @Test
    @DisplayName("run - platform config: the runner receives the authorized platform scope")
    void run_platformConfig_runsWithoutCourse() {
        // GIVEN
        ReportConfigDto config = ReportConfigDto.builder().metrics(List.of(ACTIVE_STUDENTS)).build();
        when(runner.run(any(), eq(PLATFORM_SCOPE), anyInt())).thenReturn(List.of());

        // WHEN
        ReportRunResponseDto response = service.run(inline(config));

        // THEN
        verify(runner).run(any(), eq(PLATFORM_SCOPE), anyInt());
        assertEquals(0L, response.getTotalElements());
    }

    @Test
    @DisplayName("run - metrics without contract: listed as unavailable and kept out of the plan")
    void run_unavailableMetrics_areReportedNotExecuted() {
        // GIVEN
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(rows(1));

        // WHEN
        ReportRunResponseDto response = service.run(inline(config(AI_TUTOR_USAGE, ACTIVE_STUDENTS)));

        // THEN
        assertEquals(List.of(ACTIVE_STUDENTS), planSentToTheRunner().metrics());
        assertEquals(List.of(ACTIVE_STUDENTS), response.getMetrics());
        assertEquals(List.of(AI_TUTOR_USAGE), response.getUnavailableMetrics());
        assertSame(readModelFreshness, response.getFreshness());
        verifyNoInteractions(ingestionFreshnessProvider);
    }

    @Test
    @DisplayName("run - every metric unavailable: 200 without rows, ingestion freshness of the themes asked")
    void run_everyMetricUnavailable_returnsNoRowsWithFreshness() {
        // GIVEN
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(List.of());

        // WHEN
        ReportRunResponseDto response = service.run(inline(config(AI_TUTOR_USAGE)));

        // THEN
        assertEquals(List.of(), planSentToTheRunner().metrics());
        assertEquals(List.of(), response.getMetrics());
        assertEquals(List.of(), response.getRows());
        assertEquals(List.of(AI_TUTOR_USAGE), response.getUnavailableMetrics());
        assertSame(ingestionFreshness, response.getFreshness());
        verify(ingestionFreshnessProvider).freshnessOf(List.of("T03"));
        verify(readModelFreshnessProvider, never()).freshness();
    }

    @Test
    @DisplayName("run - catalog says a metric is not available: it is not executed even if the engine could")
    void run_catalogMarksMetricUnavailable_isNotExecuted() {
        // GIVEN
        when(availability.availableMetrics()).thenReturn(EnumSet.complementOf(EnumSet.of(APPROVAL_RATE)));
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(List.of());

        // WHEN
        ReportRunResponseDto response = service.run(inline(config(APPROVAL_RATE, ACTIVE_STUDENTS)));

        // THEN
        assertEquals(List.of(ACTIVE_STUDENTS), planSentToTheRunner().metrics());
        assertEquals(List.of(APPROVAL_RATE), response.getUnavailableMetrics());
    }

    @Test
    @DisplayName("run - several metrics: the catalog is asked once for the whole run")
    void run_severalMetrics_asksTheCatalogOnce() {
        // GIVEN
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(List.of());

        // WHEN
        service.run(inline(config(APPROVAL_RATE, ACTIVE_STUDENTS, CSAT_SATISFIED_PCT, PROMOTION_RATE)));

        // THEN
        verify(availability, times(1)).availableMetrics();
    }

    @Test
    @DisplayName("run - catalog offers nothing: nothing is executed, every metric is unavailable")
    void run_catalogOffersNothing_executesNothing() {
        // GIVEN
        when(availability.availableMetrics()).thenReturn(EnumSet.noneOf(ReportMetric.class));
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(List.of());

        // WHEN
        ReportRunResponseDto response = service.run(inline(config(ACTIVE_STUDENTS)));

        // THEN
        assertEquals(List.of(), planSentToTheRunner().metrics());
        assertEquals(List.of(ACTIVE_STUDENTS), response.getUnavailableMetrics());
        assertSame(ingestionFreshness, response.getFreshness());
        verify(ingestionFreshnessProvider).freshnessOf(List.of("T03"));
    }

    @Test
    @DisplayName("run - catalog says a metric is available but the engine has no strategy: still unavailable")
    void run_catalogMarksUnsupportedMetricAvailable_staysUnavailable() {
        // GIVEN
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(List.of());

        // WHEN
        ReportRunResponseDto response = service.run(inline(config(AI_TUTOR_USAGE)));

        // THEN
        assertEquals(List.of(), planSentToTheRunner().metrics());
        assertEquals(List.of(AI_TUTOR_USAGE), response.getUnavailableMetrics());
    }

    @Test
    @DisplayName("run - survey metric: PAR-18 is read before the runner and travels with the plan, with ingestion freshness")
    void run_surveyMetric_readsTheMinimumSampleAndAsksTheCoursesFreshness() {
        // GIVEN
        when(minimumSampleProvider.getMinimumSample()).thenReturn(8);
        when(runner.run(any(), eq(COURSE_SCOPE), eq(8))).thenReturn(List.of());

        // WHEN
        ReportRunResponseDto response = service.run(inline(config(CSAT_SATISFIED_PCT)));

        // THEN
        assertEquals(List.of(CSAT_SATISFIED_PCT), planSentToTheRunner8().metrics());
        assertEquals(List.of(CSAT_SATISFIED_PCT), response.getMetrics());
        assertEquals(List.of(), response.getUnavailableMetrics());
        assertSame(ingestionFreshness, response.getFreshness());
        verify(ingestionFreshnessProvider).freshnessOf(List.of("T02"));
        verify(readModelFreshnessProvider, never()).freshness();
    }

    @Test
    @DisplayName("run - academic outcome metric: PAR-18 is read before the runner, with the freshness of Courses")
    void run_academicOutcomeMetric_readsTheMinimumSampleAndAsksTheCoursesFreshness() {
        // GIVEN
        when(minimumSampleProvider.getMinimumSample()).thenReturn(8);
        when(runner.run(any(), eq(COURSE_SCOPE), eq(8))).thenReturn(List.of());

        // WHEN
        ReportRunResponseDto response = service.run(inline(config(PROMOTION_RATE, DROPOUT_RATE)));

        // THEN
        assertEquals(List.of(PROMOTION_RATE, DROPOUT_RATE), planSentToTheRunner8().metrics());
        assertEquals(List.of(PROMOTION_RATE, DROPOUT_RATE), response.getMetrics());
        assertEquals(List.of(), response.getUnavailableMetrics());
        verify(ingestionFreshnessProvider).freshnessOf(List.of("T02"));
        verify(readModelFreshnessProvider, never()).freshness();
    }

    @Test
    @DisplayName("run - activity metrics only: PAR-18 is never read")
    void run_activityMetricsOnly_doesNotReadTheMinimumSample() {
        // GIVEN
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(List.of());

        // WHEN
        service.run(inline(config(ACTIVE_STUDENTS)));

        // THEN
        verifyNoInteractions(minimumSampleProvider);
    }

    @Test
    @DisplayName("run - second page: answers that slice and the total of the whole result")
    void run_secondPage_returnsThatSlice() {
        // GIVEN
        List<ReportRowDto> rows = rows(5);
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(rows);
        ReportRunRequestDto request = ReportRunRequestDto.builder().config(config(ACTIVE_STUDENTS))
                .page(1).size(2).build();

        // WHEN
        ReportRunResponseDto response = service.run(request);

        // THEN
        assertEquals(rows.subList(2, 4), response.getRows());
        assertEquals(1, response.getPage());
        assertEquals(2, response.getSize());
        assertEquals(5L, response.getTotalElements());
    }

    @Test
    @DisplayName("run - last partial page and page out of range: short slice, then no rows with the real total")
    void run_pagesAtAndPastTheEnd_returnShortThenEmpty() {
        // GIVEN
        List<ReportRowDto> rows = rows(5);
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(rows);

        // WHEN
        ReportRunResponseDto last = service.run(ReportRunRequestDto.builder().config(config(ACTIVE_STUDENTS))
                .page(2).size(2).build());
        ReportRunResponseDto beyond = service.run(ReportRunRequestDto.builder().config(config(ACTIVE_STUDENTS))
                .page(Integer.MAX_VALUE).size(100).build());

        // THEN
        assertEquals(rows.subList(4, 5), last.getRows());
        assertEquals(List.of(), beyond.getRows());
        assertEquals(5L, beyond.getTotalElements());
    }

    @Test
    @DisplayName("A scope denial precedes the minimum sample read, runner and freshness reads")
    void run_scopeDenied_propagatesWithoutMinimumSampleOrFreshness() {
        // GIVEN
        when(scopeGuard.resolve(COURSE)).thenThrow(new AccessDeniedException("denied"));

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> service.run(inline(config(CSAT_SATISFIED_PCT))));
        verifyNoInteractions(minimumSampleProvider, runner, readModelFreshnessProvider, ingestionFreshnessProvider);
    }

    @Test
    @DisplayName("run - invalid inline definition: 400 before anything is resolved or read")
    void run_invalidInlineDefinition_throwsBadRequest() {
        // GIVEN
        ReportRunRequestDto request = inline(config(RISK_DISTRIBUTION));

        // WHEN
        InvalidReportDefinitionException thrown = assertThrows(InvalidReportDefinitionException.class,
                () -> service.run(request));

        // THEN
        assertEquals(HttpStatus.BAD_REQUEST, thrown.getStatusCode());
        verifyNoInteractions(runner, readModelFreshnessProvider, ingestionFreshnessProvider);
    }

    @Test
    @DisplayName("run - inline period over the maximum: 422 before anything is read")
    void run_inlinePeriodTooLong_throwsUnprocessable() {
        // GIVEN
        ReportConfigDto config = config(ACTIVE_STUDENTS);
        config.setFrom(LocalDate.of(2026, 1, 1));
        config.setTo(LocalDate.of(2026, 9, 30));

        // WHEN / THEN
        assertThrows(BusinessRuleViolationException.class, () -> service.run(inline(config)));
        verifyNoInteractions(runner, readModelFreshnessProvider, ingestionFreshnessProvider);
    }

    @Test
    @DisplayName("run - neither template nor config, or both: 400 instead of a null definition")
    void run_templateAndConfigNotExclusive_throwsBadRequest() {
        // GIVEN
        ReportRunRequestDto neither = ReportRunRequestDto.builder().build();
        ReportRunRequestDto both = ReportRunRequestDto.builder().templateId(TEMPLATE_ID)
                .config(config(ACTIVE_STUDENTS)).build();

        // WHEN / THEN
        assertThrows(InvalidReportDefinitionException.class, () -> service.run(neither));
        assertThrows(InvalidReportDefinitionException.class, () -> service.run(both));
        verifyNoInteractions(runner, templateLookup, readModelFreshnessProvider, ingestionFreshnessProvider);
    }

    @Test
    @DisplayName("run - template of the caller: runs its saved definition")
    void run_ownedTemplate_runsTheSavedDefinition() {
        // GIVEN
        givenSavedConfig(config(ACTIVE_STUDENTS));
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(rows(1));

        // WHEN
        ReportRunResponseDto response = service.run(template());

        // THEN
        assertEquals(List.of(ACTIVE_STUDENTS), planSentToTheRunner().metrics());
        assertEquals(1L, response.getTotalElements());
        verify(templateLookup).findOwnedConfig(TEMPLATE_ID, CALLER);
    }

    @Test
    @DisplayName("run - template missing or owned by someone else: 404 that does not tell which")
    void run_templateNotOwned_throwsNotFound() {
        // GIVEN
        givenSavedConfig(null);

        // WHEN
        ResourceNotFoundException thrown = assertThrows(ResourceNotFoundException.class,
                () -> service.run(template()));

        // THEN
        assertEquals("Report template 42 was not found", thrown.getReason());
        verifyNoInteractions(runner, readModelFreshnessProvider, ingestionFreshnessProvider);
    }

    @Test
    @DisplayName("run - saved definition that no longer passes the rules: 422, not the 400 of an inline one")
    void run_templateWithInvalidDefinition_throwsUnprocessable() {
        // GIVEN
        givenSavedConfig(config(RISK_DISTRIBUTION));

        // WHEN
        BackofficeException thrown = assertThrows(BackofficeException.class, () -> service.run(template()));

        // THEN
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, thrown.getStatusCode());
        assertTrue(thrown.getReason().contains("requires grouping by RISK_LEVEL"));
        verifyNoInteractions(runner, readModelFreshnessProvider, ingestionFreshnessProvider);
    }

    @Test
    @DisplayName("run - saved definition with an inverted period: 422 as well")
    void run_templateWithInvertedPeriod_throwsUnprocessable() {
        // GIVEN
        ReportConfigDto saved = config(ACTIVE_STUDENTS);
        saved.setFrom(LocalDate.of(2026, 9, 30));
        saved.setTo(LocalDate.of(2026, 9, 1));
        givenSavedConfig(saved);

        // WHEN
        BackofficeException thrown = assertThrows(BackofficeException.class, () -> service.run(template()));

        // THEN
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, thrown.getStatusCode());
        verifyNoInteractions(runner);
    }

    @Test
    @DisplayName("run - first page of size one returns exactly the first row")
    void run_firstPageSizeOne_returnsFirstRow() {
        // GIVEN
        List<ReportRowDto> rows = rows(5);
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(rows);
        ReportRunRequestDto request = ReportRunRequestDto.builder().config(config(ACTIVE_STUDENTS))
                .page(0).size(1).build();

        // WHEN
        ReportRunResponseDto response = service.run(request);

        // THEN
        assertEquals(rows.subList(0, 1), response.getRows());
        assertEquals(5L, response.getTotalElements());
    }

    @Test
    @DisplayName("run - a page size of zero returns no rows but keeps the real total")
    void run_zeroSize_returnsEmptyRowsWithRealTotal() {
        // GIVEN
        when(runner.run(any(), eq(COURSE_SCOPE), anyInt())).thenReturn(rows(5));
        ReportRunRequestDto request = ReportRunRequestDto.builder().config(config(ACTIVE_STUDENTS))
                .page(0).size(0).build();

        // WHEN
        ReportRunResponseDto response = service.run(request);

        // THEN
        assertEquals(List.of(), response.getRows());
        assertEquals(5L, response.getTotalElements());
    }
}
