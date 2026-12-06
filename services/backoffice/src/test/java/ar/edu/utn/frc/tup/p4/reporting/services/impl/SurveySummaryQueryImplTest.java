package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyNpsSummary;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveyNpsSummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CourseSurveyCounts;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.NpsCounts;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.SurveyCounts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The query reads the survey counts inside the scope of the caller. The scope
 * must be resolved first and inside the read-only transaction: the V20 policies
 * rely on it, and a denied caller must never reach the table.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class SurveySummaryQueryImplTest {

    @Mock
    private ReportScopeResolver reportScopeResolver;

    @Mock
    private SurveySummaryRepository surveySummaryRepository;

    @Mock
    private SurveyNpsSummaryRepository surveyNpsSummaryRepository;

    private SurveySummaryQueryImpl query;

    @BeforeEach
    void setUp() {
        query = new SurveySummaryQueryImpl(reportScopeResolver, surveySummaryRepository, surveyNpsSummaryRepository);
    }

    private static SurveySummary summary(String courseId, int fourStars, int fiveStars, boolean surveyClosed) {
        return new SurveySummary(courseId, SurveyDimension.COURSE, TestOrganizations.ORGANIZATION_ID, 0, 0, 0, fourStars, fiveStars, 1, surveyClosed, null, null);
    }

    @Test
    @DisplayName("The class runs every read inside a read-only transaction")
    void transactional_queryImpl_isReadOnly() {
        // GIVEN
        Class<SurveySummaryQueryImpl> type = SurveySummaryQueryImpl.class;

        // WHEN
        Transactional transactional = AnnotatedElementUtils.findMergedAnnotation(type, Transactional.class);

        // THEN
        assertNotNull(transactional, "The scope needs an active transaction (SET LOCAL)");
        assertTrue(transactional.readOnly());
    }

    @Test
    @DisplayName("A course is read only after its scope was resolved")
    void findCourseCounts_existingSummary_resolvesTheScopeBeforeReading() {
        // GIVEN
        when(surveySummaryRepository.findByCourseIdAndDimension("C-1", SurveyDimension.COURSE))
                .thenReturn(Optional.of(summary("C-1", 3, 4, true)));
        when(surveyNpsSummaryRepository.findByCourseId("C-1")).thenReturn(Optional.empty());

        // WHEN
        Optional<CourseSurveyCounts> counts = query.findCourseCounts("C-1");

        // THEN
        assertEquals(Optional.of(new CourseSurveyCounts("C-1", new SurveyCounts(0, 0, 0, 3, 4, 1, true), null)), counts);
        InOrder order = inOrder(reportScopeResolver, surveySummaryRepository, surveyNpsSummaryRepository);
        order.verify(reportScopeResolver).resolve("C-1");
        order.verify(surveySummaryRepository).findByCourseIdAndDimension("C-1", SurveyDimension.COURSE);
        order.verify(surveyNpsSummaryRepository).findByCourseId("C-1");
    }

    @Test
    @DisplayName("findCourseCounts includes NPS counts when present")
    void findCourseCounts_withNpsSummary_includesNpsCounts() {
        // GIVEN
        when(surveySummaryRepository.findByCourseIdAndDimension("C-1", SurveyDimension.COURSE))
                .thenReturn(Optional.of(summary("C-1", 3, 4, true)));
        SurveyNpsSummary npsEntity = new SurveyNpsSummary(TestOrganizations.ORGANIZATION_ID, "C-1",
                0, 0, 0, 0, 0, 0, 0, 0, 2, 3);
        when(surveyNpsSummaryRepository.findByCourseId("C-1")).thenReturn(Optional.of(npsEntity));

        // WHEN
        Optional<CourseSurveyCounts> counts = query.findCourseCounts("C-1");

        // THEN
        assertTrue(counts.isPresent());
        assertEquals(new NpsCounts(0, 0, 0, 0, 0, 0, 0, 0, 2, 3), counts.get().npsCounts());
    }

    @Test
    @DisplayName("The course id is trimmed before the scope is resolved and the table is read")
    void findCourseCounts_idWithSpaces_resolvesAndReadsTheTrimmedId() {
        // GIVEN
        when(surveySummaryRepository.findByCourseIdAndDimension("C-1", SurveyDimension.COURSE))
                .thenReturn(Optional.empty());

        // WHEN
        query.findCourseCounts("  C-1 ");

        // THEN
        InOrder order = inOrder(reportScopeResolver, surveySummaryRepository);
        order.verify(reportScopeResolver).resolve("C-1");
        order.verify(surveySummaryRepository).findByCourseIdAndDimension("C-1", SurveyDimension.COURSE);
    }

    @Test
    @DisplayName("A course without a summary answers empty")
    void findCourseCounts_noSummary_returnsEmpty() {
        // GIVEN
        when(surveySummaryRepository.findByCourseIdAndDimension("C-9", SurveyDimension.COURSE))
                .thenReturn(Optional.empty());

        // WHEN
        Optional<CourseSurveyCounts> counts = query.findCourseCounts("C-9");

        // THEN
        assertTrue(counts.isEmpty());
    }

    @Test
    @DisplayName("A caller without access to the course never reaches the table")
    void findCourseCounts_scopeDenied_neverReadsTheTable() {
        // GIVEN
        doThrow(new AccessDeniedException("denied")).when(reportScopeResolver).resolve("C-1");

        // WHEN
        Executable reading = () -> query.findCourseCounts("C-1");

        // THEN
        assertThrows(AccessDeniedException.class, reading);
        verifyNoInteractions(surveySummaryRepository, surveyNpsSummaryRepository);
    }

    @Test
    @DisplayName("The platform asks for the platform scope, which is null, and keeps the repository order")
    void findPlatformCounts_severalCourses_resolvesThePlatformScopeAndKeepsTheOrder() {
        // GIVEN
        when(surveySummaryRepository.findByDimensionOrderByCourseIdAsc(SurveyDimension.COURSE))
                .thenReturn(List.of(summary("C-1", 3, 4, true), summary("C-2", 0, 5, false)));
        when(surveyNpsSummaryRepository.findAll()).thenReturn(List.of());

        // WHEN
        List<CourseSurveyCounts> counts = query.findPlatformCounts();

        // THEN
        assertEquals(List.of(
                new CourseSurveyCounts("C-1", new SurveyCounts(0, 0, 0, 3, 4, 1, true), null),
                new CourseSurveyCounts("C-2", new SurveyCounts(0, 0, 0, 0, 5, 1, false), null)), counts);
        InOrder order = inOrder(reportScopeResolver, surveySummaryRepository);
        order.verify(reportScopeResolver).resolve(null);
        order.verify(surveySummaryRepository).findByDimensionOrderByCourseIdAsc(SurveyDimension.COURSE);
    }

    @Test
    @DisplayName("A caller that is not an ADMIN never reaches the table of the platform")
    void findPlatformCounts_scopeDenied_neverReadsTheTable() {
        // GIVEN
        doThrow(new AccessDeniedException("denied")).when(reportScopeResolver).resolve(null);

        // WHEN
        Executable reading = () -> query.findPlatformCounts();

        // THEN
        assertThrows(AccessDeniedException.class, reading);
        verifyNoInteractions(surveySummaryRepository, surveyNpsSummaryRepository);
    }
}
