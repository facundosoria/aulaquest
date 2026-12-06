package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.administration.services.ReportLimits;
import ar.edu.utn.frc.tup.p4.administration.services.SystemSettingService;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ReportPeriodResolverTest {

    private static final ZoneId CORDOBA = ZoneId.of("America/Argentina/Cordoba");

    /** Friday 2026-10-02 at 12:00 in Cordoba (UTC-3): "today" of most tests. */
    private static final String NOON_IN_CORDOBA = "2026-10-02T15:00:00Z";

    @Mock
    private ObjectProvider<Clock> clockProvider;

    /** No SYS-05 in the context unless a test says so: the engine properties apply. */
    @Mock
    private ObjectProvider<SystemSettingService> settingsProvider;

    @Mock
    private SystemSettingService systemSettings;

    private ReportPeriodResolver resolverAt(String instant, ReportEngineProperties properties) {
        when(clockProvider.getIfAvailable(any())).thenReturn(Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
        return new ReportPeriodResolver(properties, clockProvider, settingsProvider);
    }

    private ReportPeriodResolver resolverAt(String instant) {
        return resolverAt(instant, new ReportEngineProperties());
    }

    @ParameterizedTest(name = "from={0} to={1} gives {2}..{3}")
    @CsvSource({
        "          ,           , 2026-09-03, 2026-10-02", // no dates: last 30 days ending today
        "          , 2026-06-30, 2026-06-01, 2026-06-30", // only the end: starts 29 days before it
        "          , 2026-12-31, 2026-12-02, 2026-12-31", // an end in the future is accepted
        "2026-08-15,           , 2026-08-15, 2026-10-02", // only the start: ends today
        "2026-03-01, 2026-04-15, 2026-03-01, 2026-04-15"  // both dates: kept as they are
    })
    @DisplayName("resolve - missing dates are filled with the defaults")
    void resolve_optionalDates_fillsDefaults(LocalDate from, LocalDate to, LocalDate expectedFrom, LocalDate expectedTo) {
        // GIVEN
        ReportPeriodResolver resolver = resolverAt(NOON_IN_CORDOBA);

        // WHEN
        ReportPlan.Period period = resolver.resolve(from, to);

        // THEN
        assertEquals(expectedFrom, period.from());
        assertEquals(expectedTo, period.to());
    }

    @ParameterizedTest(name = "from={0} to={1}")
    @CsvSource({
        "2026-04-04, 2026-09-30",
        "2026-04-06,           " // open end: today is the day number 180
    })
    @DisplayName("resolve - a period of exactly 180 days is accepted")
    void resolve_exactlyMaximumPeriod_isAccepted(LocalDate from, LocalDate to) {
        // GIVEN
        ReportPeriodResolver resolver = resolverAt(NOON_IN_CORDOBA);

        // WHEN
        ReportPlan.Period period = resolver.resolve(from, to);

        // THEN
        assertEquals(from, period.from());
        assertEquals(180, ChronoUnit.DAYS.between(period.from(), period.to()) + 1);
    }

    @ParameterizedTest(name = "from={0} to={1}")
    @CsvSource({
        "2026-04-03, 2026-09-30",
        "2026-04-05,           " // open end: today is the day number 181
    })
    @DisplayName("resolve - a period of 181 days answers 422")
    void resolve_oneDayOverMaximum_throwsBusinessRuleViolation(LocalDate from, LocalDate to) {
        // GIVEN
        ReportPeriodResolver resolver = resolverAt(NOON_IN_CORDOBA);

        // WHEN
        BusinessRuleViolationException thrown = assertThrows(BusinessRuleViolationException.class,
                () -> resolver.resolve(from, to));

        // THEN
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, thrown.getStatusCode());
        assertEquals("The period covers 181 days and the maximum is 180", thrown.getReason());
    }

    @ParameterizedTest(name = "from={0} to={1} covers {2} days")
    @CsvSource({
        "2026-09-10, 2026-09-10, 1", // a single day
        "2026-09-10, 2026-09-15, 6", // one day under the minimum
        "2026-09-27,           , 6"  // open end: today is the day number 6
    })
    @DisplayName("resolve - a period shorter than 7 days answers 422")
    void resolve_oneDayUnderMinimum_throwsBusinessRuleViolation(LocalDate from, LocalDate to, long days) {
        // GIVEN
        ReportPeriodResolver resolver = resolverAt(NOON_IN_CORDOBA);

        // WHEN
        BusinessRuleViolationException thrown = assertThrows(BusinessRuleViolationException.class,
                () -> resolver.resolve(from, to));

        // THEN
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, thrown.getStatusCode());
        assertEquals("PERIOD_TOO_SHORT: The period covers %d days and the minimum is 7".formatted(days),
                thrown.getReason());
    }

    @ParameterizedTest(name = "from={0} to={1}")
    @CsvSource({
        "2026-09-10, 2026-09-16",
        "2026-09-26,           " // open end: today is the day number 7
    })
    @DisplayName("resolve - a period of exactly 7 days is accepted")
    void resolve_exactlyMinimumPeriod_isAccepted(LocalDate from, LocalDate to) {
        // GIVEN
        ReportPeriodResolver resolver = resolverAt(NOON_IN_CORDOBA);

        // WHEN
        ReportPlan.Period period = resolver.resolve(from, to);

        // THEN
        assertEquals(from, period.from());
        assertEquals(7, ChronoUnit.DAYS.between(period.from(), period.to()) + 1);
    }

    @ParameterizedTest(name = "from={0} to={1}")
    @CsvSource({
        "2026-09-10, 2026-09-09, The period must not end before it starts",
        "2026-10-03,           , The period must not start after today" // open end: the start is tomorrow
    })
    @DisplayName("resolve - a period that ends before it starts answers 400")
    void resolve_endBeforeStart_throwsInvalidDefinition(LocalDate from, LocalDate to, String message) {
        // GIVEN
        ReportPeriodResolver resolver = resolverAt(NOON_IN_CORDOBA);

        // WHEN
        InvalidReportDefinitionException thrown = assertThrows(InvalidReportDefinitionException.class,
                () -> resolver.resolve(from, to));

        // THEN
        assertEquals(HttpStatus.BAD_REQUEST, thrown.getStatusCode());
        assertEquals(message, thrown.getReason());
    }

    @ParameterizedTest(name = "{0}..{1} is [{2}, {3})")
    @CsvSource({
        "2026-09-01, 2026-09-30, 2026-09-01T03:00:00Z, 2026-10-01T03:00:00Z",
        "2026-09-14, 2026-09-20, 2026-09-14T03:00:00Z, 2026-09-21T03:00:00Z" // the shortest period: 7 days
    })
    @DisplayName("resolve - the instants cover whole days in the configured zone, end exclusive")
    void resolve_validPeriod_convertsToInstantsInConfiguredZone(LocalDate from, LocalDate to, Instant start,
            Instant end) {
        // GIVEN
        ReportPeriodResolver resolver = resolverAt(NOON_IN_CORDOBA);

        // WHEN
        ReportPlan.Period period = resolver.resolve(from, to);

        // THEN
        assertEquals(start, period.start());
        assertEquals(end, period.end());
        assertEquals(CORDOBA, period.zone());
    }

    @ParameterizedTest(name = "now={0} gives today={1}")
    @CsvSource({
        "2026-10-03T02:59:59Z, 2026-10-02, 2026-10-03T03:00:00Z", // 23:59:59 in Cordoba, already the 3rd in UTC
        "2026-10-03T03:00:00Z, 2026-10-03, 2026-10-04T03:00:00Z"  // 00:00:00 in Cordoba: the day changes
    })
    @DisplayName("resolve - today is taken in the configured zone, not in UTC")
    void resolve_aroundMidnightInCordoba_usesLocalDay(String now, LocalDate today, Instant end) {
        // GIVEN
        ReportPeriodResolver resolver = resolverAt(now);

        // WHEN
        ReportPlan.Period period = resolver.resolve(null, null);

        // THEN
        assertEquals(today, period.to());
        assertEquals(today.minusDays(29), period.from());
        assertEquals(end, period.end());
    }

    @Test
    @DisplayName("resolve - the configured default, maximum and zone are honoured")
    void resolve_customProperties_usesConfiguredValues() {
        // GIVEN: 7 days by default, 10 at most, days in UTC
        ReportEngineProperties properties = new ReportEngineProperties();
        properties.setDefaultPeriodDays(7);
        properties.setMaxPeriodDays(10);
        properties.setZoneId(ZoneOffset.UTC);
        ReportPeriodResolver resolver = resolverAt("2026-10-03T02:59:59Z", properties);

        // WHEN
        ReportPlan.Period period = resolver.resolve(null, null);

        // THEN
        assertEquals(LocalDate.of(2026, 9, 27), period.from());
        assertEquals(LocalDate.of(2026, 10, 3), period.to());
        assertEquals(Instant.parse("2026-09-27T00:00:00Z"), period.start());
        assertEquals(ZoneOffset.UTC, period.zone());
        assertEquals(LocalDate.of(2026, 9, 24), resolver.resolve(LocalDate.of(2026, 9, 24), null).from());
        assertThrows(BusinessRuleViolationException.class, () -> resolver.resolve(LocalDate.of(2026, 9, 23), null));
    }

    @Test
    @DisplayName("resolve - the configured minimum replaces the default of 7 days")
    void resolve_customMinimum_usesConfiguredValue() {
        // GIVEN: at least 3 days
        ReportEngineProperties properties = new ReportEngineProperties();
        properties.setMinPeriodDays(3);
        ReportPeriodResolver resolver = resolverAt(NOON_IN_CORDOBA, properties);

        // WHEN
        ReportPlan.Period period = resolver.resolve(LocalDate.of(2026, 9, 10), LocalDate.of(2026, 9, 12));
        BusinessRuleViolationException thrown = assertThrows(BusinessRuleViolationException.class,
                () -> resolver.resolve(LocalDate.of(2026, 9, 10), LocalDate.of(2026, 9, 11)));

        // THEN
        assertEquals(LocalDate.of(2026, 9, 12), period.to());
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, thrown.getStatusCode());
        assertEquals("PERIOD_TOO_SHORT: The period covers 2 days and the minimum is 3", thrown.getReason());
    }

    @Test
    @DisplayName("resolve - a day with a daylight saving change keeps its real length")
    void resolve_daylightSavingChange_usesZoneRulesNotFixedOffset() {
        // GIVEN: New York leaves daylight saving time on 2026-11-01 (25-hour day), inside a 7-day period
        ReportEngineProperties properties = new ReportEngineProperties();
        properties.setZoneId(ZoneId.of("America/New_York"));
        ReportPeriodResolver resolver = resolverAt(NOON_IN_CORDOBA, properties);
        LocalDate firstDay = LocalDate.of(2026, 11, 1);
        LocalDate lastDay = LocalDate.of(2026, 11, 7);

        // WHEN
        ReportPlan.Period period = resolver.resolve(firstDay, lastDay);

        // THEN
        assertEquals(Instant.parse("2026-11-01T04:00:00Z"), period.start());
        assertEquals(Instant.parse("2026-11-08T05:00:00Z"), period.end());
    }

    @Test
    @DisplayName("resolve - without a Clock bean the system clock is used")
    void resolve_noClockBean_usesSystemClock() {
        // GIVEN: the provider has no bean, so it hands back the fallback it is given
        when(clockProvider.getIfAvailable(any())).thenAnswer(call -> call.<Supplier<Clock>>getArgument(0).get());
        ReportPeriodResolver resolver = new ReportPeriodResolver(new ReportEngineProperties(), clockProvider,
                settingsProvider);
        LocalDate before = LocalDate.now(CORDOBA);

        // WHEN
        ReportPlan.Period period = resolver.resolve(null, null);

        // THEN
        LocalDate after = LocalDate.now(CORDOBA);
        assertFalse(period.to().isBefore(before));
        assertFalse(period.to().isAfter(after));
    }

    @Test
    @DisplayName("resolve - the minimum of SYS-05 is the one that applies")
    void resolve_sys05RaisesTheMinimum_refusesAShorterPeriod() {
        // GIVEN: an admin saved min_days = 10 in SYS-05
        when(settingsProvider.getIfAvailable()).thenReturn(systemSettings);
        when(systemSettings.findReportLimits()).thenReturn(new ReportLimits(10, 30, 180));
        ReportPeriodResolver resolver = resolverAt(NOON_IN_CORDOBA);

        // WHEN: a period of 8 days, which the engine defaults accept
        BusinessRuleViolationException thrown = assertThrows(BusinessRuleViolationException.class,
                () -> resolver.resolve(LocalDate.parse("2026-09-01"), LocalDate.parse("2026-09-08")));

        // THEN
        assertEquals(10, thrown.getParams().get("min"));
    }

    @Test
    @DisplayName("resolve - the maximum of SYS-05 is the one that applies")
    void resolve_sys05LowersTheMaximum_refusesALongerPeriod() {
        // GIVEN: an admin saved max_days = 20 in SYS-05
        when(settingsProvider.getIfAvailable()).thenReturn(systemSettings);
        when(systemSettings.findReportLimits()).thenReturn(new ReportLimits(7, 14, 20));
        ReportPeriodResolver resolver = resolverAt(NOON_IN_CORDOBA);

        // WHEN: a period of 21 days
        BusinessRuleViolationException thrown = assertThrows(BusinessRuleViolationException.class,
                () -> resolver.resolve(LocalDate.parse("2026-09-01"), LocalDate.parse("2026-09-21")));

        // THEN
        assertEquals(20, thrown.getParams().get("max"));
    }

    @Test
    @DisplayName("resolve - without dates the default length of SYS-05 is used")
    void resolve_sys05DefaultLength_fillsTheStart() {
        // GIVEN: SYS-05 with a default of 14 days
        when(settingsProvider.getIfAvailable()).thenReturn(systemSettings);
        when(systemSettings.findReportLimits()).thenReturn(new ReportLimits(7, 14, 180));
        ReportPeriodResolver resolver = resolverAt(NOON_IN_CORDOBA);

        // WHEN
        ReportPlan.Period period = resolver.resolve(null, null);

        // THEN: 14 days ending today, 2026-10-02
        assertEquals(LocalDate.parse("2026-09-19"), period.from());
        assertEquals(LocalDate.parse("2026-10-02"), period.to());
    }

    @Test
    @DisplayName("resolve - a failing read of SYS-05 falls back to the engine limits")
    void resolve_sys05ReadFails_usesTheEngineLimits() {
        // GIVEN: SYS-05 cannot be read
        when(settingsProvider.getIfAvailable()).thenReturn(systemSettings);
        when(systemSettings.findReportLimits()).thenThrow(new IllegalStateException("database down"));
        ReportPeriodResolver resolver = resolverAt(NOON_IN_CORDOBA);

        // WHEN: no dates, so the engine default of 30 days
        ReportPlan.Period period = resolver.resolve(null, null);

        // THEN
        assertEquals(LocalDate.parse("2026-09-03"), period.from());
        assertEquals(LocalDate.parse("2026-10-02"), period.to());
    }
}
