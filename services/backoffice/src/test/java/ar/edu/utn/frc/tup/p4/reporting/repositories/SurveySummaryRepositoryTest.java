package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveySummary;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the survey summary mapping behind the CSAT KPIs of HU13: one row of
 * counts per course and dimension, never an individual answer (RF-ENC-04).
 */
@Tag("integration")
@DataJpaTest
class SurveySummaryRepositoryTest {

    @Autowired
    private SurveySummaryRepository repository;

    private static SurveySummary summary(String courseId, SurveyDimension dimension, int fourStars,
                                         int fiveStars, boolean surveyClosed) {
        return new SurveySummary(courseId, dimension, TestOrganizations.ORGANIZATION_ID, 0, 0, 0, fourStars, fiveStars, 0, surveyClosed, null, null);
    }

    @Test
    @DisplayName("A summary keeps every count, the abstentions and the closed flag")
    void saveAndFlush_summary_roundTripsCountsAbstentionsAndClosedFlag() {
        // GIVEN
        repository.saveAndFlush(new SurveySummary("C-1", SurveyDimension.COURSE, TestOrganizations.ORGANIZATION_ID, 1, 2, 3, 4, 5, 6, true, null, null));

        // WHEN
        SurveySummary reloaded = repository.findByCourseIdAndDimension("C-1", SurveyDimension.COURSE)
                .orElseThrow();

        // THEN
        assertEquals(1, reloaded.getOneStar());
        assertEquals(2, reloaded.getTwoStars());
        assertEquals(3, reloaded.getThreeStars());
        assertEquals(4, reloaded.getFourStars());
        assertEquals(5, reloaded.getFiveStars());
        assertEquals(6, reloaded.getAbstentions());
        assertTrue(reloaded.isSurveyClosed());
    }

    @Test
    @DisplayName("The same course has one row per dimension")
    void saveAndFlush_sameCourseTwoDimensions_storesTwoRows() {
        // GIVEN
        repository.saveAndFlush(summary("C-1", SurveyDimension.COURSE, 1, 1, false));
        repository.saveAndFlush(summary("C-1", SurveyDimension.CONTENT, 2, 2, false));

        // WHEN
        long rows = repository.count();

        // THEN
        assertEquals(2, rows);
    }

    @Test
    @DisplayName("Saving the same course and dimension again updates the row instead of adding one")
    void saveAndFlush_sameCourseAndDimension_updatesTheSameRow() {
        // GIVEN
        repository.saveAndFlush(summary("C-1", SurveyDimension.COURSE, 1, 1, false));

        // WHEN: more answers arrive and the survey closes
        repository.saveAndFlush(summary("C-1", SurveyDimension.COURSE, 4, 6, true));

        // THEN
        SurveySummary reloaded = repository.findByCourseIdAndDimension("C-1", SurveyDimension.COURSE)
                .orElseThrow();
        assertEquals(1, repository.count());
        assertEquals(6, reloaded.getFiveStars());
        assertTrue(reloaded.isSurveyClosed());
    }

    @Test
    @DisplayName("A course without a summary is not found")
    void findByCourseIdAndDimension_missing_returnsEmpty() {
        // GIVEN
        repository.saveAndFlush(summary("C-1", SurveyDimension.COURSE, 1, 1, false));

        // WHEN
        Optional<SurveySummary> otherDimension = repository.findByCourseIdAndDimension("C-1",
                SurveyDimension.CONTENT);
        Optional<SurveySummary> otherCourse = repository.findByCourseIdAndDimension("C-9",
                SurveyDimension.COURSE);

        // THEN
        assertFalse(otherDimension.isPresent());
        assertFalse(otherCourse.isPresent());
    }

    @Test
    @DisplayName("The platform view reads one dimension, sorted by course id and not by a metric")
    void findByDimensionOrderByCourseIdAsc_mixedDimensions_returnsOnlyThatOneSortedById() {
        // GIVEN: the best course has the highest id
        repository.saveAndFlush(summary("C-3", SurveyDimension.COURSE, 0, 10, true));
        repository.saveAndFlush(summary("C-1", SurveyDimension.COURSE, 10, 0, true));
        repository.saveAndFlush(summary("C-2", SurveyDimension.CONTENT, 5, 5, true));

        // WHEN
        List<SurveySummary> courses = repository.findByDimensionOrderByCourseIdAsc(SurveyDimension.COURSE);

        // THEN
        assertEquals(List.of("C-1", "C-3"), courses.stream().map(SurveySummary::getCourseId).toList());
    }
}
