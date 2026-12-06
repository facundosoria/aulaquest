package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.DateWindow;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import com.utn.tpi.roadmap.models.AvailabilityWindow;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Collapses the DATE conditions of a Courses restriction into one effective window.
 * ALL means every window must hold (latest opening, earliest closing); ANY means
 * one is enough (earliest opening, latest closing, and an open end wins).
 */
class CourseDateWindowsTest {

    private static final ZoneId UTC = ZoneOffset.UTC;

    private static final UUID GROUP_A = UUID.randomUUID();

    private static final UUID GROUP_B = UUID.randomUUID();

    private static LocalDateTime day(int dayOfMonth) {
        return LocalDateTime.of(2026, 3, dayOfMonth, 0, 0);
    }

    private static Instant instant(int dayOfMonth) {
        return day(dayOfMonth).toInstant(ZoneOffset.UTC);
    }

    private static SectionGroupRestriction restriction(Operator operator, List<UUID> groups, DateWindow... windows) {
        return new SectionGroupRestriction(operator, groups, List.of(windows));
    }

    @Test
    @DisplayName("ALL takes the latest opening and the earliest closing")
    void allIntersectsWindows() {
        SectionGroupRestriction restriction = restriction(Operator.ALL, List.of(),
                new DateWindow(day(1), day(20)), new DateWindow(day(5), day(15)));

        AvailabilityWindow window = CourseDateWindows.cohortWindow(restriction, UTC);

        assertEquals(new AvailabilityWindow(instant(5), instant(15)), window);
    }

    @Test
    @DisplayName("ALL ignores open ends instead of treating them as the limit")
    void allSkipsNullBounds() {
        SectionGroupRestriction restriction = restriction(Operator.ALL, List.of(),
                new DateWindow(null, day(20)), new DateWindow(day(5), null));

        AvailabilityWindow window = CourseDateWindows.cohortWindow(restriction, UTC);

        assertEquals(new AvailabilityWindow(instant(5), instant(20)), window);
    }

    @Test
    @DisplayName("ANY takes the earliest opening and the latest closing")
    void anyUnionsWindows() {
        SectionGroupRestriction restriction = restriction(Operator.ANY, List.of(),
                new DateWindow(day(5), day(10)), new DateWindow(day(1), day(8)));

        AvailabilityWindow window = CourseDateWindows.cohortWindow(restriction, UTC);

        assertEquals(new AvailabilityWindow(instant(1), instant(10)), window);
    }

    @Test
    @DisplayName("ANY: a single open-ended window leaves that side unbounded")
    void anyOpenEndWins() {
        SectionGroupRestriction restriction = restriction(Operator.ANY, List.of(),
                new DateWindow(null, day(10)), new DateWindow(day(5), null));

        AvailabilityWindow window = CourseDateWindows.cohortWindow(restriction, UTC);

        assertEquals(new AvailabilityWindow(null, null), window);
    }

    @Test
    @DisplayName("local date times are converted using the course zone")
    void usesProvidedZone() {
        ZoneId buenosAires = ZoneId.of("America/Argentina/Buenos_Aires");
        SectionGroupRestriction restriction = restriction(Operator.ALL, List.of(), new DateWindow(day(1), null));

        AvailabilityWindow window = CourseDateWindows.cohortWindow(restriction, buenosAires);

        assertEquals(day(1).atZone(buenosAires).toInstant(), window.from());
        assertNull(window.until());
    }

    @Test
    @DisplayName("no restriction or no DATE condition means no window")
    void noWindowWithoutDates() {
        assertNull(CourseDateWindows.cohortWindow(null, UTC));
        assertNull(CourseDateWindows.cohortWindow(SectionGroupRestriction.NONE, UTC));
        assertNull(CourseDateWindows.studentWindow(null, UTC, Set.of()));
        assertNull(CourseDateWindows.studentWindow(SectionGroupRestriction.NONE, UTC, Set.of()));
    }

    @Test
    @DisplayName("cohort view: ANY with a GROUP condition has no cohort-wide window")
    void cohortWindowIsUndefinedForAnyWithGroups() {
        SectionGroupRestriction restriction = restriction(Operator.ANY, List.of(GROUP_A),
                new DateWindow(day(1), day(10)));

        assertNull(CourseDateWindows.cohortWindow(restriction, UTC));
    }

    @Test
    @DisplayName("cohort view: ALL with a GROUP condition still exposes the dates")
    void cohortWindowKeepsDatesForAll() {
        SectionGroupRestriction restriction = restriction(Operator.ALL, List.of(GROUP_A),
                new DateWindow(day(1), day(10)));

        assertEquals(new AvailabilityWindow(instant(1), instant(10)),
                CourseDateWindows.cohortWindow(restriction, UTC));
    }

    @Test
    @DisplayName("student view: ANY is satisfied by a group the student belongs to, so dates do not apply")
    void studentInMatchingGroupSkipsDates() {
        SectionGroupRestriction restriction = restriction(Operator.ANY, List.of(GROUP_A, GROUP_B),
                new DateWindow(day(1), day(10)));

        assertNull(CourseDateWindows.studentWindow(restriction, UTC, Set.of(GROUP_B)));
    }

    @Test
    @DisplayName("student view: ANY without a matching group falls back to the date window")
    void studentOutsideGroupsUsesDates() {
        SectionGroupRestriction restriction = restriction(Operator.ANY, List.of(GROUP_A),
                new DateWindow(day(1), day(10)));

        assertEquals(new AvailabilityWindow(instant(1), instant(10)),
                CourseDateWindows.studentWindow(restriction, UTC, Set.of(GROUP_B)));
    }

    @Test
    @DisplayName("student view: ALL never skips the dates, even inside the group")
    void studentWithAllAlwaysUsesDates() {
        SectionGroupRestriction restriction = restriction(Operator.ALL, List.of(GROUP_A),
                new DateWindow(day(1), day(10)));

        assertEquals(new AvailabilityWindow(instant(1), instant(10)),
                CourseDateWindows.studentWindow(restriction, UTC, Set.of(GROUP_A)));
    }
}
