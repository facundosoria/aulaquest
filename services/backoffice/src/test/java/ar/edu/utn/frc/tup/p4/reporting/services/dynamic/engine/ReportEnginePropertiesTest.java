package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.core.NestedExceptionUtils;

import java.time.ZoneId;
import java.util.Arrays;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

@Tag("unit")
class ReportEnginePropertiesTest {

    private static final String PREFIX = "reporting.dynamic.";

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Config.class);

    @TestConfiguration(proxyBeanMethods = false)
    @EnableConfigurationProperties(ReportEngineProperties.class)
    static class Config {
    }

    /** Turns "a=1; b=2" into the prefixed property pairs of the engine. */
    private static String[] pairs(String properties) {
        return Arrays.stream(properties.split("; ")).map(PREFIX::concat).toArray(String[]::new);
    }

    @Test
    @DisplayName("bind - without properties every value takes its default")
    void bind_noProperties_usesDefaults() {
        // GIVEN / WHEN
        runner.run(context -> {
            ReportEngineProperties properties = context.getBean(ReportEngineProperties.class);

            // THEN
            assertEquals(7, properties.getMinPeriodDays());
            assertEquals(180, properties.getMaxPeriodDays());
            assertEquals(30, properties.getDefaultPeriodDays());
            assertEquals(ZoneId.of("America/Argentina/Cordoba"), properties.getZoneId());
            assertEquals(20_000, properties.getMaxFacts());
            assertEquals(Set.of("PROMOTED"), properties.getPromotedStatuses());
            assertEquals(Set.of("DROPPED_OUT"), properties.getDropoutStatuses());
        });
    }

    @Test
    @DisplayName("bind - the codes that count as a promotion or a dropout are configurable")
    void bind_statusCodes_overridesDefaults() {
        // GIVEN
        String[] custom = pairs("promoted-statuses=PROMOTED,REGULAR; dropout-statuses=DROPPED_OUT,NOT_REGULAR");

        // WHEN
        runner.withPropertyValues(custom).run(context -> {
            ReportEngineProperties properties = context.getBean(ReportEngineProperties.class);

            // THEN
            assertNull(context.getStartupFailure());
            assertEquals(Set.of("PROMOTED", "REGULAR"), properties.getPromotedStatuses());
            assertEquals(Set.of("DROPPED_OUT", "NOT_REGULAR"), properties.getDropoutStatuses());
        });
    }

    @Test
    @DisplayName("bind - configured values replace the defaults, the zone included")
    void bind_customProperties_overridesDefaults() {
        // GIVEN
        String[] custom = pairs("min-period-days=14; max-period-days=90; default-period-days=90; zone-id=UTC; max-facts=1");

        // WHEN
        runner.withPropertyValues(custom).run(context -> {
            ReportEngineProperties properties = context.getBean(ReportEngineProperties.class);

            // THEN
            assertNull(context.getStartupFailure());
            assertEquals(14, properties.getMinPeriodDays());
            assertEquals(90, properties.getMaxPeriodDays());
            assertEquals(90, properties.getDefaultPeriodDays());
            assertEquals(ZoneId.of("UTC"), properties.getZoneId());
            assertEquals(1, properties.getMaxFacts());
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "max-period-days=0",
        "default-period-days=0",
        "default-period-days=-5",
        "default-period-days=181",
        "max-period-days=29",
        "max-period-days=7; default-period-days=8",
        "min-period-days=0",
        "min-period-days=8; default-period-days=7", // the shortest period is longer than the default one
        "min-period-days=31",                       // longer than the default 30 days
        "min-period-days=200",                      // longer than the default and the maximum
        "max-facts=0",
        "promoted-statuses=",                                    // a promotion rate that counts nothing
        "dropout-statuses=",
        "promoted-statuses=PROMOTED,REGULAR; dropout-statuses=REGULAR" // one code cannot be both
    })
    @DisplayName("bind - a configuration that could never serve a report stops the startup")
    void bind_invalidConfiguration_failsAtStartup(String properties) {
        // GIVEN
        String[] invalid = pairs(properties);

        // WHEN / THEN
        runner.withPropertyValues(invalid).run(context -> {
            Throwable failure = context.getStartupFailure();
            assertNotNull(failure);
            assertInstanceOf(BindValidationException.class, NestedExceptionUtils.getMostSpecificCause(failure));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "min-period-days=1",
        "min-period-days=30",                                             // as long as the default period
        "min-period-days=7; default-period-days=7; max-period-days=7"     // all three equal
    })
    @DisplayName("bind - a minimum that fits in the default and the maximum is accepted")
    void bind_minimumWithinDefaultAndMaximum_isAccepted(String properties) {
        // GIVEN
        String[] valid = pairs(properties);

        // WHEN / THEN
        runner.withPropertyValues(valid).run(context -> assertNull(context.getStartupFailure()));
    }
}
