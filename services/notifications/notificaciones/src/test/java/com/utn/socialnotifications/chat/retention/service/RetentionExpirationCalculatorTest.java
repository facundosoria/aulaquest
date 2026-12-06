package com.utn.socialnotifications.chat.retention.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.Period;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link RetentionExpirationCalculator} covering leap years and month ends (HU 5/2 - T01, BR-01).
 */
class RetentionExpirationCalculatorTest {

    private RetentionExpirationCalculator calculator;

    @BeforeEach
    void setUp() {
        calculator = new RetentionExpirationCalculator();
    }

    @Test
    void standardFiveYearsCalculation() {
        Instant archivedAt = Instant.parse("2026-10-15T12:00:00Z");

        Instant expiresAt = calculator.calculateExpiration(archivedAt, "P5Y");
        assertThat(expiresAt).isEqualTo(Instant.parse("2031-10-15T12:00:00Z"));

        // Plain integer year string
        Instant expiresFromInt = calculator.calculateExpiration(archivedAt, "5");
        assertThat(expiresFromInt).isEqualTo(Instant.parse("2031-10-15T12:00:00Z"));
    }

    @Test
    void leapYearCalculations() {
        // Leap day 2024-02-29 + 1 year (to non-leap year 2025) rolls to Feb 28
        Instant leapDay2024 = Instant.parse("2024-02-29T10:00:00Z");
        Instant plusOneYear = calculator.calculateExpiration(leapDay2024, "P1Y");
        assertThat(plusOneYear).isEqualTo(Instant.parse("2025-02-28T10:00:00Z"));

        // Leap day 2024-02-29 + 4 years (to leap year 2028) lands on Feb 29
        Instant plusFourYears = calculator.calculateExpiration(leapDay2024, "P4Y");
        assertThat(plusFourYears).isEqualTo(Instant.parse("2028-02-29T10:00:00Z"));

        // Leap day 2024-02-29 + 5 years (standard HU period, to 2029) lands on Feb 28
        Instant plusFiveYears = calculator.calculateExpiration(leapDay2024, "P5Y");
        assertThat(plusFiveYears).isEqualTo(Instant.parse("2029-02-28T10:00:00Z"));
    }

    @Test
    void endOfMonthCalculations() {
        // Jan 31 + 1 month in non-leap year 2023 lands on Feb 28
        Instant jan31NonLeap = Instant.parse("2023-01-31T15:30:00Z");
        Instant febNonLeap = calculator.calculateExpiration(jan31NonLeap, "P1M");
        assertThat(febNonLeap).isEqualTo(Instant.parse("2023-02-28T15:30:00Z"));

        // Jan 31 + 1 month in leap year 2024 lands on Feb 29
        Instant jan31Leap = Instant.parse("2024-01-31T15:30:00Z");
        Instant febLeap = calculator.calculateExpiration(jan31Leap, "P1M");
        assertThat(febLeap).isEqualTo(Instant.parse("2024-02-29T15:30:00Z"));

        // Aug 31 + 1 month (September has 30 days) lands on Sep 30
        Instant aug31 = Instant.parse("2023-08-31T12:00:00Z");
        Instant sep30 = calculator.calculateExpiration(aug31, "P1M");
        assertThat(sep30).isEqualTo(Instant.parse("2023-09-30T12:00:00Z"));

        // Aug 31, 2023 + 6 months lands on Feb 29, 2024 (leap year)
        Instant plus6Months = calculator.calculateExpiration(aug31, "P6M");
        assertThat(plus6Months).isEqualTo(Instant.parse("2024-02-29T12:00:00Z"));
    }

    @Test
    void daysPeriodCalculation() {
        Instant start = Instant.parse("2026-10-01T00:00:00Z");
        Instant after30Days = calculator.calculateExpiration(start, Period.ofDays(30));
        assertThat(after30Days).isEqualTo(Instant.parse("2026-10-31T00:00:00Z"));
    }

    @Test
    void invalidExpressionsThrowIllegalArgumentException() {
        Instant now = Instant.now();

        assertThatThrownBy(() -> calculator.calculateExpiration(now, ""))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> calculator.calculateExpiration(now, "   "))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> calculator.calculateExpiration(now, "invalid-period"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void calculateWarningStartsAtSubtractsPeriod() {
        final Instant expiresAt = Instant.parse("2031-10-17T12:00:00Z");
        final Period warningWindow = Period.ofDays(90);

        final Instant warningStartsAt = calculator.calculateWarningStartsAt(expiresAt, warningWindow);

        // 90 days before 2031-10-17 is 2031-07-19
        assertThat(warningStartsAt).isEqualTo(Instant.parse("2031-07-19T12:00:00Z"));
    }
}
