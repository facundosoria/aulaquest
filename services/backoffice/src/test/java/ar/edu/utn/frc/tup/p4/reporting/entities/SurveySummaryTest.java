package ar.edu.utn.frc.tup.p4.reporting.entities;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.SurveyCounts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
/**
 * The survey summary entity is the stored side of {@link SurveyCounts}: the
 * same counts, plus the course and the dimension they belong to.
 */
class SurveySummaryTest {

    @Test
    @DisplayName("The summary maps every count and the survey closed flag to the KPI input")
    void toCounts_filledSummary_mapsEveryCountAndTheSurveyClosedFlag() {
        // GIVEN
        SurveySummary summary = new SurveySummary("C-1", SurveyDimension.COURSE, TestOrganizations.ORGANIZATION_ID, 1, 2, 3, 4, 5, 6, true, null, null);

        // WHEN
        SurveyCounts counts = summary.toCounts();

        // THEN
        assertEquals(new SurveyCounts(1, 2, 3, 4, 5, 6, true), counts);
        assertEquals(15, counts.responses());
    }

    @Test
    @DisplayName("A new summary starts with no answers, no abstentions and an open survey")
    void toCounts_newSummary_isAllZeroAndOpen() {
        // GIVEN
        SurveySummary summary = new SurveySummary();

        // WHEN
        SurveyCounts counts = summary.toCounts();

        // THEN
        assertEquals(0, counts.responses());
        assertEquals(0, counts.abstentions());
        assertFalse(counts.surveyClosed());
    }

    @Test
    @DisplayName("A closed survey stays closed in the KPI input")
    void toCounts_closedSurvey_isClosedInTheKpiInput() {
        // GIVEN
        SurveySummary summary = new SurveySummary("C-2", SurveyDimension.CONTENT, TestOrganizations.ORGANIZATION_ID, 0, 0, 0, 0, 0, 0, true, null, null);

        // WHEN
        SurveyCounts counts = summary.toCounts();

        // THEN
        assertTrue(counts.surveyClosed());
    }
}
