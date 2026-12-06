package com.utn.socialnotifications.bienestar.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WellbeingDailySnapshotIdTest {

    @Test
    void identifiesASnapshotByStudentCourseAndDay() {
        final UUID student = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final LocalDate day = LocalDate.of(2026, 10, 30);
        final WellbeingDailySnapshotId id = new WellbeingDailySnapshotId(student, course, day);
        final WellbeingDailySnapshotId empty = new WellbeingDailySnapshotId();

        assertEquals(student, id.getStudentId());
        assertEquals(course, id.getCourseId());
        assertEquals(day, id.getSnapshotDate());
        assertNull(empty.getStudentId());
        assertNull(empty.getCourseId());
        assertNull(empty.getSnapshotDate());
        assertEquals(id, id);
        assertEquals(id, new WellbeingDailySnapshotId(student, course, day));
        assertEquals(id.hashCode(), new WellbeingDailySnapshotId(student, course, day).hashCode());
        assertNotEquals(id, new WellbeingDailySnapshotId(UUID.randomUUID(), course, day));
        assertNotEquals(id, new WellbeingDailySnapshotId(student, UUID.randomUUID(), day));
        assertNotEquals(id, new WellbeingDailySnapshotId(student, course, day.plusDays(1)));
        assertNotEquals(id, "id");
    }
}
