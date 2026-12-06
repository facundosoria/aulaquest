package com.utn.tpi.roadmap.services.dashboard;

import com.utn.tpi.roadmap.common.web.ApiException;
import java.time.Instant;
import java.time.LocalDate;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Verifica cómo se arma, valida y traduce a instantes el período del resumen (#355). */
class SummaryPeriodTest {
    /** Fecha que hace de hoy en StudentZone. */
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 28);
    /** Primer día de octubre. */
    private static final LocalDate OCT_1 = LocalDate.of(2026, 10, 1);
    /** Último día de octubre. */
    private static final LocalDate OCT_31 = LocalDate.of(2026, 10, 31);

    /** Armado desde los parámetros opcionales del request. */
    @Nested
    class Of {
        /** Sin from ni to no hay período: el resumen es el acumulado. */
        @Test
        void withoutFromNorToThereIsNoPeriod() {
            assertThat(SummaryPeriod.of(null, null, TODAY)).isNull();
        }

        /** Sin to, el rango termina hoy. */
        @Test
        void withoutToTheRangeEndsToday() {
            assertThat(SummaryPeriod.of(OCT_1, null, TODAY)).isEqualTo(new SummaryPeriod(OCT_1, TODAY));
        }

        /** Con las dos fechas, las respeta tal cual. */
        @Test
        void keepsBothDatesWhenGiven() {
            assertThat(SummaryPeriod.of(OCT_1, OCT_31, TODAY)).isEqualTo(new SummaryPeriod(OCT_1, OCT_31));
        }

        /** Un to sin from no indica desde cuándo: es 400. */
        @Test
        void rejectsToWithoutFrom() {
            assertRangeInvalid(() -> SummaryPeriod.of(null, OCT_31, TODAY));
        }

        /** Un from posterior a hoy sin to queda invertido y se rechaza. */
        @Test
        void rejectsFromAfterTodayWithoutTo() {
            assertRangeInvalid(() -> SummaryPeriod.of(TODAY.plusDays(1), null, TODAY));
        }
    }

    /** Límites del rango. */
    @Nested
    class Validation {
        /** Un solo día es un rango válido. */
        @Test
        void acceptsASingleDay() {
            assertThat(new SummaryPeriod(OCT_1, OCT_1).from()).isEqualTo(OCT_1);
        }

        /** Exactamente 53 semanas es el máximo permitido. */
        @Test
        void acceptsExactlyFiftyThreeWeeks() {
            LocalDate from = TODAY.minusWeeks(SummaryPeriod.MAX_RANGE_WEEKS);
            assertThat(new SummaryPeriod(from, TODAY).from()).isEqualTo(from);
        }

        /** Un día más que 53 semanas se rechaza. */
        @Test
        void rejectsOneDayOverFiftyThreeWeeks() {
            assertRangeInvalid(() -> new SummaryPeriod(
                    TODAY.minusWeeks(SummaryPeriod.MAX_RANGE_WEEKS).minusDays(1), TODAY));
        }

        /** Un rango invertido se rechaza. */
        @Test
        void rejectsFromAfterTo() {
            assertRangeInvalid(() -> new SummaryPeriod(OCT_31, OCT_1));
        }

        /** Un rango que termina en el futuro es válido: todavía no tiene datos. */
        @Test
        void acceptsARangeEndingInTheFuture() {
            assertThat(new SummaryPeriod(TODAY, TODAY.plusDays(7)).to()).isEqualTo(TODAY.plusDays(7));
        }
    }

    /** Traducción a instantes en la zona del alumno. */
    @Nested
    class Instants {
        /** El inicio es la medianoche argentina del primer día (UTC-3). */
        @Test
        void startIsLocalMidnightOfFrom() {
            assertThat(new SummaryPeriod(OCT_1, OCT_31).start()).isEqualTo(Instant.parse("2026-10-01T03:00:00Z"));
        }

        /** El fin es exclusivo: la medianoche argentina del día siguiente a to. */
        @Test
        void endIsLocalMidnightAfterTo() {
            assertThat(new SummaryPeriod(OCT_1, OCT_31).end()).isEqualTo(Instant.parse("2026-11-01T03:00:00Z"));
        }
    }

    /** Verifica el 400 con el código compartido con xp-timeline.
     * @param call construcción que debe fallar
     */
    private static void assertRangeInvalid(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(ApiException.class)
                .satisfies(error -> {
                    ApiException api = (ApiException) error;
                    assertThat(api.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(api.getMessageKey()).isEqualTo("timeline.range-invalid");
                });
    }
}
