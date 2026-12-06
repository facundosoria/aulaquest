package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.models.AvailabilityWindow;
import com.utn.tpi.roadmap.models.WindowStatus;
import com.utn.tpi.roadmap.services.ChallengeCalendarService.CalendarFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reglas puras del calendario de desafíos: estado de la ventana para el alumno,
 * solapamiento con el rango y filtro por desafío.
 */
class ChallengeCalendarServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-10T12:00:00Z");

    private static Instant days(int amount) {
        return NOW.plus(Duration.ofDays(amount));
    }

    @Nested
    @DisplayName("statusOf")
    class StatusOf {

        @Test
        @DisplayName("completado gana sobre cualquier fecha")
        void completedWins() {
            assertThat(ChallengeCalendarService.statusOf(new AvailabilityWindow(days(-5), days(-1)), true, NOW))
                    .isEqualTo(WindowStatus.COMPLETED);
        }

        @Test
        @DisplayName("cerrado si ya pasó el cierre, que es exclusivo")
        void closedAtUntil() {
            assertThat(ChallengeCalendarService.statusOf(new AvailabilityWindow(days(-5), NOW), false, NOW))
                    .isEqualTo(WindowStatus.CLOSED);
        }

        @Test
        @DisplayName("próximo si todavía no abrió")
        void upcomingBeforeFrom() {
            assertThat(ChallengeCalendarService.statusOf(new AvailabilityWindow(days(2), null), false, NOW))
                    .isEqualTo(WindowStatus.UPCOMING);
        }

        @Test
        @DisplayName("abierto desde la apertura, que es inclusiva, y también sin cierre")
        void openFromInclusive() {
            assertThat(ChallengeCalendarService.statusOf(new AvailabilityWindow(NOW, days(1)), false, NOW))
                    .isEqualTo(WindowStatus.OPEN);
            assertThat(ChallengeCalendarService.statusOf(new AvailabilityWindow(days(-1), null), false, NOW))
                    .isEqualTo(WindowStatus.OPEN);
            assertThat(ChallengeCalendarService.statusOf(new AvailabilityWindow(null, days(1)), false, NOW))
                    .isEqualTo(WindowStatus.OPEN);
        }
    }

    @Nested
    @DisplayName("CalendarFilter")
    class Filter {

        @ParameterizedTest(name = "ventana [{0}, {1}) vs rango [{2}, {3}) -> {4}")
        @CsvSource(nullValues = "-", value = {
            "0, 5, 1, 2, true",
            "0, 5, 5, 8, false",
            "3, 6, 0, 3, false",
            "3, 6, 0, 4, true",
            "-, 2, 1, 9, true",
            "-, 1, 1, 9, false",
            "4, -, 1, 5, true",
            "5, -, 1, 5, false",
            "0, 5, -, 1, true",
            "0, 5, 4, -, true",
            "0, 5, 5, -, false",
            "-, -, 1, 2, true"
        })
        @DisplayName("se solapa con [from, to) usando cierre exclusivo")
        void overlaps(Integer from, Integer until, Integer rangeFrom, Integer rangeTo, boolean expected) {
            CalendarFilter filter = new CalendarFilter(Set.of(), at(rangeFrom), at(rangeTo), false);

            assertThat(filter.overlaps(new AvailabilityWindow(at(from), at(until)))).isEqualTo(expected);
        }

        @Test
        @DisplayName("sin rango, toda ventana entra")
        void noRangeMatchesEverything() {
            CalendarFilter filter = new CalendarFilter(null, null, null, false);

            assertThat(filter.overlaps(new AvailabilityWindow(days(-100), days(-99)))).isTrue();
        }

        @Test
        @DisplayName("sin desafíos, no filtra; con desafíos, solo esos")
        void challengeFilter() {
            UUID wanted = UUID.randomUUID();

            assertThat(new CalendarFilter(null, null, null, false).matchesChallenge(UUID.randomUUID())).isTrue();
            CalendarFilter only = new CalendarFilter(Set.of(wanted), null, null, false);
            assertThat(only.matchesChallenge(wanted)).isTrue();
            assertThat(only.matchesChallenge(UUID.randomUUID())).isFalse();
        }

        @ParameterizedTest(name = "[{0}, {1}) inválido = {2}")
        @CsvSource(nullValues = "-", value = {"1, 2, false", "2, 2, true", "3, 2, true", "-, 2, false", "1, -, false"})
        @DisplayName("el rango es inválido solo si from >= to")
        void invalidRange(Integer from, Integer to, boolean expected) {
            assertThat(new CalendarFilter(null, at(from), at(to), false).invalidRange()).isEqualTo(expected);
        }

        private Instant at(Integer amount) {
            return amount == null ? null : days(amount);
        }
    }
}
