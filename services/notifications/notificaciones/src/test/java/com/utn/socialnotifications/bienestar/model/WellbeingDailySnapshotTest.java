package com.utn.socialnotifications.bienestar.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** One day of a student's wellbeing in a course, updated as the day goes on. */
class WellbeingDailySnapshotTest {

    private static final Instant T0 = Instant.parse("2026-10-30T08:00:00Z");

    @Test
    void keepsTheDayAndFollowsTheLatestScore() {
        final UUID student = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final LocalDate day = LocalDate.of(2026, 10, 30);
        final WellbeingDailySnapshot snapshot = new WellbeingDailySnapshot(student, course, day, 40,
                WellbeingState.TRISTE, 100L, T0);

        snapshot.apply(70, WellbeingState.NEUTRO, 150L, T0.plusSeconds(60));

        assertThat(snapshot.getStudentId()).isEqualTo(student);
        assertThat(snapshot.getCourseId()).isEqualTo(course);
        assertThat(snapshot.getSnapshotDate()).isEqualTo(day);
        assertThat(snapshot.getScore()).isEqualTo(70);
        assertThat(snapshot.getState()).isEqualTo(WellbeingState.NEUTRO);
        assertThat(snapshot.getXpTotal()).isEqualTo(150L);
        assertThat(snapshot.getCreatedAt()).isEqualTo(T0);
        assertThat(snapshot.getUpdatedAt()).isEqualTo(T0.plusSeconds(60));
    }

    @Test
    void anUnknownXpKeepsTheLastOneAndAStateIsRequired() {
        final WellbeingDailySnapshot snapshot = new WellbeingDailySnapshot(UUID.randomUUID(), UUID.randomUUID(),
                LocalDate.of(2026, 10, 30), 40, WellbeingState.TRISTE, 100L, T0);

        snapshot.apply(50, WellbeingState.TRISTE, null, T0.plusSeconds(1));

        assertThat(snapshot.getXpTotal()).isEqualTo(100L);
        assertThrows(NullPointerException.class, () -> snapshot.apply(50, null, null, T0));
        assertThrows(NullPointerException.class, () -> snapshot.apply(50, WellbeingState.TRISTE, null, null));
    }
}
