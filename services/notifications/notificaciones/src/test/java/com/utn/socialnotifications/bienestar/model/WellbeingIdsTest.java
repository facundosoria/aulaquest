package com.utn.socialnotifications.bienestar.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The composite keys of the wellbeing tables: same parts, same row. */
class WellbeingIdsTest {

    private final UUID student = UUID.randomUUID();
    private final UUID course = UUID.randomUUID();
    private final LocalDate monday = LocalDate.of(2026, 10, 26);

    @Test
    void weeklyActivityIsPerStudentCourseAndWeek() {
        final WellbeingWeeklyActivityId id = new WellbeingWeeklyActivityId(student, course, monday);

        assertEquals(student, id.getStudentId());
        assertEquals(course, id.getCourseId());
        assertEquals(monday, id.getWeekStart());
        assertNull(new WellbeingWeeklyActivityId().getWeekStart());
        assertSameKey(id, new WellbeingWeeklyActivityId(student, course, monday));
        assertNotEquals(id, new WellbeingWeeklyActivityId(UUID.randomUUID(), course, monday));
        assertNotEquals(id, new WellbeingWeeklyActivityId(student, UUID.randomUUID(), monday));
        assertNotEquals(id, new WellbeingWeeklyActivityId(student, course, monday.plusWeeks(1)));
    }

    @Test
    void anAiScoreIsPerStudentCourseAndAttempt() {
        final WellbeingAiScoreId id = new WellbeingAiScoreId(student, course, "attempt-1");

        assertEquals(student, id.getStudentId());
        assertEquals(course, id.getCourseId());
        assertEquals("attempt-1", id.getAttemptId());
        assertNull(new WellbeingAiScoreId().getAttemptId());
        assertSameKey(id, new WellbeingAiScoreId(student, course, "attempt-1"));
        assertNotEquals(id, new WellbeingAiScoreId(UUID.randomUUID(), course, "attempt-1"));
        assertNotEquals(id, new WellbeingAiScoreId(student, UUID.randomUUID(), "attempt-1"));
        assertNotEquals(id, new WellbeingAiScoreId(student, course, "attempt-2"));
    }

    @Test
    void recalculationsCurrentStateAndSignalsArePerStudentAndCourse() {
        final WellbeingRecalculationId recalculation = new WellbeingRecalculationId(student, course);
        final WellbeingCurrentId current = new WellbeingCurrentId(student, course);
        final WellbeingSignalsId signals = new WellbeingSignalsId(student, course);

        assertEquals(student, recalculation.getStudentId());
        assertEquals(course, recalculation.getCourseId());
        assertEquals(student, current.getStudentId());
        assertEquals(course, current.getCourseId());
        assertEquals(student, signals.getStudentId());
        assertEquals(course, signals.getCourseId());
        assertNull(new WellbeingRecalculationId().getStudentId());
        assertNull(new WellbeingCurrentId().getStudentId());
        assertNull(new WellbeingSignalsId().getStudentId());
        assertSameKey(recalculation, new WellbeingRecalculationId(student, course));
        assertSameKey(current, new WellbeingCurrentId(student, course));
        assertSameKey(signals, new WellbeingSignalsId(student, course));
        assertNotEquals(recalculation, new WellbeingRecalculationId(student, UUID.randomUUID()));
        assertNotEquals(recalculation, new WellbeingRecalculationId(UUID.randomUUID(), course));
        assertNotEquals(current, new WellbeingCurrentId(student, UUID.randomUUID()));
        assertNotEquals(current, new WellbeingCurrentId(UUID.randomUUID(), course));
        assertNotEquals(signals, new WellbeingSignalsId(student, UUID.randomUUID()));
        assertNotEquals(signals, new WellbeingSignalsId(UUID.randomUUID(), course));
    }

    @Test
    void aMessageTemplateIsPerKeyAndVariant() {
        final WellbeingMessageTemplateId id = new WellbeingMessageTemplateId("RISK_HIGH", 2);

        assertEquals("RISK_HIGH", id.getTemplateKey());
        assertEquals(2, id.getVariant());
        assertNull(new WellbeingMessageTemplateId().getVariant());
        assertSameKey(id, new WellbeingMessageTemplateId("RISK_HIGH", 2));
        assertNotEquals(id, new WellbeingMessageTemplateId("RISK_LOW", 2));
        assertNotEquals(id, new WellbeingMessageTemplateId("RISK_HIGH", 1));
    }

    private static void assertSameKey(final Object id, final Object same) {
        assertEquals(id, id);
        assertEquals(id, same);
        assertEquals(id.hashCode(), same.hashCode());
        assertNotEquals(id, "key");
    }
}
