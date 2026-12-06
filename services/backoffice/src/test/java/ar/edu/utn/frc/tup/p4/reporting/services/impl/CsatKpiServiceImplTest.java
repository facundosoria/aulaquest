package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CourseKpiPageRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CsatKpiDto;
import ar.edu.utn.frc.tup.p4.reporting.mappers.CsatKpiMapper;
import ar.edu.utn.frc.tup.p4.reporting.services.DataFreshnessProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.SurveySummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CourseSurveyCounts;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.NpsCounts;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.SurveyCounts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The service orchestrates the HU13 report: scope and counts first, then
 * PAR-18 and the freshness. A denied caller must stop before anything else is
 * read, and a missing or invalid PAR-18 falls back to its default of 5.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class CsatKpiServiceImplTest {

    private static final String COURSE_ID = "C-1";

    private static final List<String> SOURCE_TEAMS = List.of("T02");

    @Mock
    private SurveySummaryQuery surveySummaryQuery;

    @Mock
    private GlobalParameterService globalParameterService;

    @Mock
    private DataFreshnessProvider dataFreshnessProvider;

    private CsatKpiServiceImpl service;

    private final DataFreshnessDto freshness = DataFreshnessDto.builder()
            .stale(false).thresholdMinutes(15).sources(List.of()).build();

    @BeforeEach
    void setUp() {
        service = new CsatKpiServiceImpl(surveySummaryQuery, new MinimumSampleProviderImpl(globalParameterService),
                dataFreshnessProvider, new CsatKpiMapper());
    }

    private void givenMinimum(Object value) {
        when(globalParameterService.findByKey("PAR-18"))
                .thenReturn(ParameterResponseDto.builder().key("PAR-18").value(value).build());
    }

    private void givenFreshness() {
        when(dataFreshnessProvider.freshnessOf(SOURCE_TEAMS)).thenReturn(freshness);
    }

    private static SurveyCounts counts(int oneStar, int fourStars, int fiveStars, int abstentions,
                                       boolean surveyClosed) {
        return new SurveyCounts(oneStar, 0, 0, fourStars, fiveStars, abstentions, surveyClosed);
    }

    private static CourseSurveyCounts course(String courseId, int fourStars, int fiveStars, boolean surveyClosed) {
        return new CourseSurveyCounts(courseId, counts(0, fourStars, fiveStars, 2, surveyClosed));
    }

    static Stream<Object> invalidMinimums() {
        return Stream.of(0, -2, "five");
    }

    // ---------------------------------------------------------- course view

    @Test
    @DisplayName("A closed survey with enough answers returns the values and the freshness of T02")
    void getCourseKpis_closedSurveyEnoughAnswers_returnsTheValues() {
        // GIVEN: 10 answers, 1 detractor, 9 satisfied
        when(surveySummaryQuery.findCourseCounts(COURSE_ID)).thenReturn(Optional.of(new CourseSurveyCounts(COURSE_ID, counts(1, 4, 5, 2, true))));
        givenMinimum(5);
        givenFreshness();

        // WHEN
        CsatKpiDto dto = service.getCourseKpis(COURSE_ID);

        // THEN
        assertEquals(COURSE_ID, dto.getCourseId());
        assertEquals(10L, dto.getResponses());
        assertEquals(2L, dto.getAbstentions());
        assertEquals(new BigDecimal("90.0"), dto.getSatisfiedPct());
        assertEquals(new BigDecimal("10.0"), dto.getDetractorPct());
        assertFalse(dto.isInsufficientSample());
        assertFalse(dto.isAvailableAfterCourseClose());
        assertSame(freshness, dto.getFreshness());
    }

    @Test
    @DisplayName("Fewer answers than PAR-18 hide every value but the count, abstentions included")
    void getCourseKpis_fewAnswers_returnsInsufficientSampleWithoutValues() {
        // GIVEN: 3 answers and the survey closed
        when(surveySummaryQuery.findCourseCounts(COURSE_ID)).thenReturn(Optional.of(new CourseSurveyCounts(COURSE_ID, counts(0, 1, 2, 7, true))));
        givenMinimum(5);
        givenFreshness();

        // WHEN
        CsatKpiDto dto = service.getCourseKpis(COURSE_ID);

        // THEN
        assertTrue(dto.isInsufficientSample());
        assertEquals(3L, dto.getResponses());
        assertNull(dto.getAbstentions());
        assertTrue(dto.getDistribution().isEmpty());
        assertNull(dto.getSatisfiedPct());
        assertNull(dto.getDetractorPct());
    }

    @Test
    @DisplayName("A survey that has not closed hides the values and says so, whatever the role")
    void getCourseKpis_openSurvey_returnsAvailableAfterCourseClose() {
        // GIVEN: enough answers but the survey is still open
        when(surveySummaryQuery.findCourseCounts(COURSE_ID)).thenReturn(Optional.of(new CourseSurveyCounts(COURSE_ID, counts(0, 5, 5, 0, false))));
        givenMinimum(5);
        givenFreshness();

        // WHEN
        CsatKpiDto dto = service.getCourseKpis(COURSE_ID);

        // THEN
        assertTrue(dto.isAvailableAfterCourseClose());
        assertFalse(dto.isInsufficientSample());
        assertEquals(10L, dto.getResponses());
        assertNull(dto.getAbstentions());
        assertNull(dto.getSatisfiedPct());
    }

    @Test
    @DisplayName("A course without a survey summary answers zero responses and no flag")
    void getCourseKpis_noSummary_returnsZeroResponsesAndNoFlags() {
        // GIVEN
        when(surveySummaryQuery.findCourseCounts(COURSE_ID)).thenReturn(Optional.empty());
        givenMinimum(5);
        givenFreshness();

        // WHEN
        CsatKpiDto dto = service.getCourseKpis(COURSE_ID);

        // THEN
        assertEquals(COURSE_ID, dto.getCourseId());
        assertEquals(0L, dto.getResponses());
        assertFalse(dto.isInsufficientSample());
        assertFalse(dto.isAvailableAfterCourseClose());
        assertNull(dto.getAbstentions());
        assertNull(dto.getSatisfiedPct());
        assertSame(freshness, dto.getFreshness());
    }

    @Test
    @DisplayName("PAR-18 moves the threshold: 3 answers are enough when PAR-18 is 3")
    void getCourseKpis_customMinimum_usesPar18() {
        // GIVEN
        when(surveySummaryQuery.findCourseCounts(COURSE_ID)).thenReturn(Optional.of(new CourseSurveyCounts(COURSE_ID, counts(0, 1, 2, 0, true))));
        givenMinimum(3);
        givenFreshness();

        // WHEN
        CsatKpiDto dto = service.getCourseKpis(COURSE_ID);

        // THEN
        assertFalse(dto.isInsufficientSample());
        assertEquals(new BigDecimal("100.0"), dto.getSatisfiedPct());
    }

    @Test
    @DisplayName("A missing PAR-18 falls back to the default minimum of 5")
    void getCourseKpis_missingParameter_usesTheDefaultMinimum() {
        // GIVEN: 4 answers
        when(surveySummaryQuery.findCourseCounts(COURSE_ID)).thenReturn(Optional.of(new CourseSurveyCounts(COURSE_ID, counts(0, 2, 2, 0, true))));
        when(globalParameterService.findByKey("PAR-18")).thenThrow(new ParameterNotFoundException("PAR-18"));
        givenFreshness();

        // WHEN
        CsatKpiDto dto = service.getCourseKpis(COURSE_ID);

        // THEN
        assertTrue(dto.isInsufficientSample());
    }

    @ParameterizedTest(name = "PAR-18 = {0}")
    @MethodSource("invalidMinimums")
    @DisplayName("A PAR-18 that is not a positive number falls back to the default minimum of 5")
    void getCourseKpis_invalidParameter_usesTheDefaultMinimum(Object invalid) {
        // GIVEN: 4 answers, which a minimum of 0 or less would wrongly show
        when(surveySummaryQuery.findCourseCounts(COURSE_ID)).thenReturn(Optional.of(new CourseSurveyCounts(COURSE_ID, counts(0, 2, 2, 0, true))));
        givenMinimum(invalid);
        givenFreshness();

        // WHEN
        CsatKpiDto dto = service.getCourseKpis(COURSE_ID);

        // THEN
        assertTrue(dto.isInsufficientSample());
    }

    @Test
    @DisplayName("The course id is trimmed before it is asked for")
    void getCourseKpis_idWithSpaces_asksTheTrimmedId() {
        // GIVEN
        when(surveySummaryQuery.findCourseCounts(COURSE_ID)).thenReturn(Optional.empty());
        givenMinimum(5);
        givenFreshness();

        // WHEN
        CsatKpiDto dto = service.getCourseKpis("  C-1 ");

        // THEN
        assertEquals(COURSE_ID, dto.getCourseId());
    }

    @Test
    @DisplayName("A caller without access stops before PAR-18 and the freshness are read")
    void getCourseKpis_scopeDenied_stopsBeforeReadingAnythingElse() {
        // GIVEN
        when(surveySummaryQuery.findCourseCounts(COURSE_ID)).thenThrow(new AccessDeniedException("denied"));

        // WHEN
        Executable requesting = () -> service.getCourseKpis(COURSE_ID);

        // THEN
        assertThrows(AccessDeniedException.class, requesting);
        verifyNoInteractions(globalParameterService, dataFreshnessProvider);
    }

    @Test
    @DisplayName("A blank course id is rejected before anything is read")
    void getCourseKpis_blankCourseId_isRejected() {
        // GIVEN
        String blank = "   ";

        // WHEN
        Executable requesting = () -> service.getCourseKpis(blank);

        // THEN
        assertThrows(IllegalArgumentException.class, requesting);
        verifyNoInteractions(surveySummaryQuery, globalParameterService, dataFreshnessProvider);
    }

    @Test
    @DisplayName("A null course id is rejected before anything is read")
    void getCourseKpis_nullCourseId_isRejected() {
        // GIVEN
        String missing = null;

        // WHEN
        Executable requesting = () -> service.getCourseKpis(missing);

        // THEN
        assertThrows(IllegalArgumentException.class, requesting);
        verifyNoInteractions(surveySummaryQuery, globalParameterService, dataFreshnessProvider);
    }

    // -------------------------------------------------------- platform view

    @Test
    @DisplayName("The platform answers the consolidated first and then one entry per course, sorted by id")
    void getPlatformKpis_severalCourses_returnsTheConsolidatedThenEveryCourse() {
        // GIVEN
        when(surveySummaryQuery.findPlatformCounts())
                .thenReturn(List.of(course("C-1", 3, 3, true), course("C-2", 2, 4, true)));
        givenMinimum(5);
        givenFreshness();

        // WHEN
        List<CsatKpiDto> kpis = service.getPlatformKpis();

        // THEN
        assertEquals(List.of("ALL", "C-1", "C-2"), kpis.stream().map(CsatKpiDto::getCourseId).toList());
        assertEquals(12L, kpis.get(0).getResponses());
        assertEquals(6L, kpis.get(1).getResponses());
        assertEquals(6L, kpis.get(2).getResponses());
    }

    @Test
    @DisplayName("A course below PAR-18 is listed without values and stays out of the consolidated")
    void getPlatformKpis_smallCourse_isHiddenAndLeftOutOfTheConsolidated() {
        // GIVEN: C-2 has 3 answers
        when(surveySummaryQuery.findPlatformCounts())
                .thenReturn(List.of(course("C-1", 3, 3, true), course("C-2", 1, 2, true)));
        givenMinimum(5);
        givenFreshness();

        // WHEN
        List<CsatKpiDto> kpis = service.getPlatformKpis();

        // THEN
        assertEquals(6L, kpis.get(0).getResponses());
        CsatKpiDto small = kpis.get(2);
        assertEquals("C-2", small.getCourseId());
        assertTrue(small.isInsufficientSample());
        assertEquals(3L, small.getResponses());
        assertNull(small.getAbstentions());
        assertNull(small.getSatisfiedPct());
    }

    @Test
    @DisplayName("Every entry carries the same freshness, computed once")
    void getPlatformKpis_everyEntry_carriesTheSameFreshnessComputedOnce() {
        // GIVEN
        when(surveySummaryQuery.findPlatformCounts())
                .thenReturn(List.of(course("C-1", 3, 3, true), course("C-2", 3, 3, true)));
        givenMinimum(5);
        givenFreshness();

        // WHEN
        List<CsatKpiDto> kpis = service.getPlatformKpis();

        // THEN
        kpis.forEach(kpi -> assertSame(freshness, kpi.getFreshness()));
        verify(dataFreshnessProvider, times(1)).freshnessOf(SOURCE_TEAMS);
    }

    @Test
    @DisplayName("Without courses the platform answers only a consolidated with no data")
    void getPlatformKpis_noCourses_returnsOnlyAnEmptyConsolidated() {
        // GIVEN
        when(surveySummaryQuery.findPlatformCounts()).thenReturn(List.of());
        givenMinimum(5);
        givenFreshness();

        // WHEN
        List<CsatKpiDto> kpis = service.getPlatformKpis();

        // THEN
        assertEquals(1, kpis.size());
        assertEquals("ALL", kpis.get(0).getCourseId());
        assertEquals(0L, kpis.get(0).getResponses());
        assertFalse(kpis.get(0).isInsufficientSample());
        assertNull(kpis.get(0).getSatisfiedPct());
    }

    @Test
    @DisplayName("A caller that is not an ADMIN stops before PAR-18 and the freshness are read")
    void getPlatformKpis_scopeDenied_stopsBeforeReadingAnythingElse() {
        // GIVEN
        when(surveySummaryQuery.findPlatformCounts()).thenThrow(new AccessDeniedException("denied"));

        // WHEN
        Executable requesting = () -> service.getPlatformKpis();

        // THEN
        assertThrows(AccessDeniedException.class, requesting);
        verifyNoInteractions(globalParameterService, dataFreshnessProvider);
    }

    @Test
    @DisplayName("The page by course leaves out the consolidated and counts every matching course")
    void getPlatformCoursePage_severalCourses_pagesTheCoursesWithoutTheConsolidated() {
        // GIVEN: three courses, two of them asked for, one per page
        when(surveySummaryQuery.findPlatformCounts()).thenReturn(List.of(course("C-1", 3, 3, true),
                course("C-2", 2, 4, true), course("C-3", 1, 5, true)));
        givenMinimum(5);
        givenFreshness();
        CourseKpiPageRequestDto request = CourseKpiPageRequestDto.builder()
                .courseIds(List.of("C-3", "C-1")).page(1).size(1).build();

        // WHEN
        PageDto<CsatKpiDto> page = service.getPlatformCoursePage(request);

        // THEN: C-1 is the second one asked for
        assertEquals(List.of("C-1"), page.getContent().stream().map(CsatKpiDto::getCourseId).toList());
        assertEquals(2L, page.getTotalElements());
        assertEquals(1, page.getPage());
    }

    @Test
    @DisplayName("The consolidated alone adds only the visible courses and carries the freshness")
    void getPlatformConsolidated_severalCourses_returnsOnlyTheConsolidated() {
        // GIVEN: C-2 has 3 answers, under PAR-18
        when(surveySummaryQuery.findPlatformCounts())
                .thenReturn(List.of(course("C-1", 3, 3, true), course("C-2", 1, 2, true)));
        givenMinimum(5);
        givenFreshness();

        // WHEN
        CsatKpiDto consolidated = service.getPlatformConsolidated();

        // THEN
        assertEquals("ALL", consolidated.getCourseId());
        assertEquals(6L, consolidated.getResponses());
        assertSame(freshness, consolidated.getFreshness());
    }

    @Test
    @DisplayName("The consolidated alone stops before PAR-18 and the freshness when the caller is not an ADMIN")
    void getPlatformConsolidated_scopeDenied_stopsBeforeReadingAnythingElse() {
        // GIVEN
        when(surveySummaryQuery.findPlatformCounts()).thenThrow(new AccessDeniedException("denied"));

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> service.getPlatformConsolidated());
        verifyNoInteractions(globalParameterService, dataFreshnessProvider);
    }

    @Test
    @DisplayName("The page by course of a platform without courses is empty")
    void getPlatformCoursePage_noCourses_returnsAnEmptyPage() {
        // GIVEN
        when(surveySummaryQuery.findPlatformCounts()).thenReturn(List.of());
        givenMinimum(5);
        givenFreshness();

        // WHEN
        PageDto<CsatKpiDto> page = service.getPlatformCoursePage(new CourseKpiPageRequestDto());

        // THEN
        assertTrue(page.getContent().isEmpty());
        assertEquals(0L, page.getTotalElements());
        assertEquals(CourseKpiPageRequestDto.DEFAULT_SIZE, page.getSize());
    }

    @Test
    @DisplayName("getCourseKpis includes NPS and participation when available")
    void getCourseKpis_withNpsAndParticipation_returnsThemInDto() {
        // GIVEN
        SurveyCounts surveyCounts = new SurveyCounts(1, 2, 5, 12, 8, 3, true, 40, 31);
        NpsCounts npsCounts = new NpsCounts(0, 0, 1, 0, 1, 4, 4, 6, 8, 7);
        when(surveySummaryQuery.findCourseCounts(COURSE_ID))
                .thenReturn(Optional.of(new CourseSurveyCounts(COURSE_ID, surveyCounts, npsCounts)));
        givenMinimum(5);
        givenFreshness();

        // WHEN
        CsatKpiDto dto = service.getCourseKpis(COURSE_ID);

        // THEN
        assertEquals("AVAILABLE", dto.getStatus());
        assertNotNull(dto.getParticipation());
        assertEquals(40, dto.getParticipation().getEligible());
        assertEquals(31, dto.getParticipation().getSubmissions());
        assertEquals(new BigDecimal("77.5"), dto.getParticipation().getRatePct());

        assertNotNull(dto.getNps());
        assertEquals(new BigDecimal("29.0"), dto.getNps().getScore());
        assertEquals(new BigDecimal("48.4"), dto.getNps().getPromotersPct());
        assertEquals(31, dto.getNps().getResponses());
    }

}
