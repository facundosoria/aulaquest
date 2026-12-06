package ar.edu.utn.frc.tup.p4.configs;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.StandardEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Binding and startup validation of {@link CourseClientProperties} (US-7343 T02, US-8067 T01 and T02): the Gateway
 * base path of Cursos, the connect/read timeouts of the membership call, its bounded retry (attempts, backoff and
 * deadline), the circuit breaker and the WARN interval, configurable through {@code market.course.*} and the
 * {@code MARKET_COURSE_*} environment variables of the main {@code application.properties}.
 */
class CourseClientPropertiesTest {

    private static final String PREFIX = "market.course.";
    /**
     * Range messages of the two keys whose out-of-range values also break a cross-field rule naming the same key:
     * asserting the range text keeps those rows from passing on the cross-field message alone.
     */
    private static final String MINIMUM_CALLS_RANGE = "market.course.breaker-minimum-calls must be between 1 and 1000";
    private static final String HALF_OPEN_CALLS_RANGE =
            "market.course.breaker-half-open-calls must be between 1 and 1000";
    private static final Path MAIN_PROPERTIES = Path.of("src/main/resources/application.properties");

    private static ValidatorFactory validatorFactory;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    PropertyPlaceholderAutoConfiguration.class,
                    ConfigurationPropertiesAutoConfiguration.class))
            .withInitializer(context -> removeSystemSources(context.getEnvironment()))
            .withUserConfiguration(CourseClientProperties.class);

    @BeforeAll
    static void buildValidatorFactory() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
    }

    @AfterAll
    static void closeValidatorFactory() {
        validatorFactory.close();
    }

    /**
     * Drops the real OS environment and JVM system properties so that an exported {@code MARKET_COURSE_*} cannot
     * change the outcome of a test.
     */
    private static void removeSystemSources(ConfigurableEnvironment environment) {
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
    }

    /**
     * The test classpath shadows the main file with {@code src/test/resources/application.properties}, so the main
     * file is read from disk and added as a property source, like the production environment would.
     */
    private ApplicationContextRunner runnerWithMainFile() throws IOException {
        Properties main = new Properties();
        try (Reader reader = Files.newBufferedReader(MAIN_PROPERTIES)) {
            main.load(reader);
        }
        return runner.withInitializer(context -> context.getEnvironment().getPropertySources()
                .addLast(new PropertiesPropertySource("main-application-properties", main)));
    }

    @Test
    @DisplayName("Defaults: /api/course, 500/2500 ms timeouts, retry 2/100/3000, breaker 20/50/20/10000/3, "
            + "WARN every 5 min")
    void defaultsApply() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            CourseClientProperties properties = context.getBean(CourseClientProperties.class);
            assertThat(properties.getBasePath()).isEqualTo("/api/course");
            assertThat(properties.getConnectTimeoutMs()).isEqualTo(500);
            assertThat(properties.getReadTimeoutMs()).isEqualTo(2500);
            assertThat(properties.getRetryMaxAttempts()).isEqualTo(2);
            assertThat(properties.getRetryBackoffMs()).isEqualTo(100);
            assertThat(properties.getRetryDeadlineMs()).isEqualTo(3000);
            assertThat(properties.getRosterCacheTtlSeconds()).isEqualTo(60);
            assertBreakerDefaults(properties);
        });
    }

    private static void assertBreakerDefaults(CourseClientProperties properties) {
        assertThat(properties.isBreakerEnabled()).isTrue();
        assertThat(properties.getBreakerWindowSize()).isEqualTo(20);
        assertThat(properties.getBreakerFailureRateThreshold()).isEqualTo(50);
        assertThat(properties.getBreakerMinimumCalls()).isEqualTo(20);
        assertThat(properties.getBreakerOpenDurationMs()).isEqualTo(10000);
        assertThat(properties.getBreakerHalfOpenCalls()).isEqualTo(3);
        assertThat(properties.getWarnIntervalMinutes()).isEqualTo(5);
    }

    @Test
    @DisplayName("Overrides bind: every property can be set under market.course")
    void overridesBind() {
        runner.withPropertyValues(
                        PREFIX + "base-path=/api/v2/course",
                        PREFIX + "connect-timeout-ms=1",
                        PREFIX + "read-timeout-ms=9000",
                        PREFIX + "retry-max-attempts=1",
                        PREFIX + "retry-backoff-ms=0",
                        PREFIX + "retry-deadline-ms=5000",
                        PREFIX + "roster-cache-ttl-seconds=120",
                        PREFIX + "breaker-enabled=false",
                        PREFIX + "breaker-window-size=10",
                        PREFIX + "breaker-failure-rate-threshold=75",
                        PREFIX + "breaker-minimum-calls=5",
                        PREFIX + "breaker-open-duration-ms=2000",
                        PREFIX + "breaker-half-open-calls=2",
                        PREFIX + "warn-interval-minutes=30")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    CourseClientProperties properties = context.getBean(CourseClientProperties.class);
                    assertBreakerOverrides(properties);
                    assertThat(properties.getBasePath()).isEqualTo("/api/v2/course");
                    assertThat(properties.getConnectTimeoutMs()).isEqualTo(1);
                    assertThat(properties.getReadTimeoutMs()).isEqualTo(9000);
                    assertThat(properties.getRetryMaxAttempts()).isEqualTo(1);
                    assertThat(properties.getRetryBackoffMs()).isZero();
                    assertThat(properties.getRetryDeadlineMs()).isEqualTo(5000);
                    assertThat(properties.getRosterCacheTtlSeconds()).isEqualTo(120);
                });
    }

    private static void assertBreakerOverrides(CourseClientProperties properties) {
        assertThat(properties.isBreakerEnabled()).isFalse();
        assertThat(properties.getBreakerWindowSize()).isEqualTo(10);
        assertThat(properties.getBreakerFailureRateThreshold()).isEqualTo(75);
        assertThat(properties.getBreakerMinimumCalls()).isEqualTo(5);
        assertThat(properties.getBreakerOpenDurationMs()).isEqualTo(2000);
        assertThat(properties.getBreakerHalfOpenCalls()).isEqualTo(2);
        assertThat(properties.getWarnIntervalMinutes()).isEqualTo(30);
    }

    @ParameterizedTest(name = "{0} fails the binding")
    @CsvSource(delimiter = '|', value = {
        PREFIX + "connect-timeout-ms=0|connectTimeoutMs",
        PREFIX + "connect-timeout-ms=-1|connectTimeoutMs",
        PREFIX + "read-timeout-ms=0|readTimeoutMs",
        PREFIX + "read-timeout-ms=-1|readTimeoutMs",
        PREFIX + "base-path=|basePath",
        PREFIX + "base-path=api/course|basePath",
        PREFIX + "base-path=/api/course/|basePath",
        PREFIX + "base-path=/|basePath",
        PREFIX + "base-path=/api/my course|basePath",
        PREFIX + "base-path=/api/{x}|basePath",
        PREFIX + "base-path=/api/course?debug|basePath",
        PREFIX + "base-path=/api/course#frag|basePath",
        PREFIX + "base-path=/api/c%2Fourse|basePath",
        PREFIX + "base-path=/api//course|basePath",
        PREFIX + "base-path=/api/..|basePath",
        PREFIX + "base-path=/./course|basePath",
        PREFIX + "base-path=/api/../admin|basePath",
        PREFIX + "retry-max-attempts=0|market.course.retry-max-attempts",
        PREFIX + "retry-max-attempts=3|market.course.retry-max-attempts",
        PREFIX + "retry-max-attempts=-1|market.course.retry-max-attempts",
        PREFIX + "retry-max-attempts=abc|market.course.retry-max-attempts",
        PREFIX + "retry-backoff-ms=-1|market.course.retry-backoff-ms",
        PREFIX + "retry-backoff-ms=1001|market.course.retry-backoff-ms",
        PREFIX + "retry-backoff-ms=abc|market.course.retry-backoff-ms",
        PREFIX + "retry-deadline-ms=0|market.course.retry-deadline-ms",
        PREFIX + "retry-deadline-ms=-5|market.course.retry-deadline-ms",
        PREFIX + "retry-deadline-ms=abc|market.course.retry-deadline-ms",
        PREFIX + "roster-cache-ttl-seconds=-1|market.course.roster-cache-ttl-seconds",
        PREFIX + "roster-cache-ttl-seconds=601|market.course.roster-cache-ttl-seconds",
        PREFIX + "roster-cache-ttl-seconds=abc|market.course.roster-cache-ttl-seconds",
        PREFIX + "breaker-enabled=abc|market.course.breaker-enabled",
        PREFIX + "breaker-window-size=0|market.course.breaker-window-size",
        PREFIX + "breaker-window-size=1001|market.course.breaker-window-size",
        PREFIX + "breaker-window-size=-1|market.course.breaker-window-size",
        PREFIX + "breaker-window-size=abc|market.course.breaker-window-size",
        PREFIX + "breaker-failure-rate-threshold=0|market.course.breaker-failure-rate-threshold",
        PREFIX + "breaker-failure-rate-threshold=101|market.course.breaker-failure-rate-threshold",
        PREFIX + "breaker-failure-rate-threshold=-1|market.course.breaker-failure-rate-threshold",
        PREFIX + "breaker-failure-rate-threshold=abc|market.course.breaker-failure-rate-threshold",
        PREFIX + "breaker-minimum-calls=0|" + MINIMUM_CALLS_RANGE,
        PREFIX + "breaker-minimum-calls=1001|" + MINIMUM_CALLS_RANGE,
        PREFIX + "breaker-minimum-calls=-1|" + MINIMUM_CALLS_RANGE,
        PREFIX + "breaker-minimum-calls=abc|market.course.breaker-minimum-calls",
        PREFIX + "breaker-open-duration-ms=0|market.course.breaker-open-duration-ms",
        PREFIX + "breaker-open-duration-ms=-5|market.course.breaker-open-duration-ms",
        PREFIX + "breaker-open-duration-ms=abc|market.course.breaker-open-duration-ms",
        PREFIX + "breaker-half-open-calls=0|market.course.breaker-half-open-calls",
        PREFIX + "breaker-half-open-calls=1001|" + HALF_OPEN_CALLS_RANGE,
        PREFIX + "breaker-half-open-calls=-1|market.course.breaker-half-open-calls",
        PREFIX + "breaker-half-open-calls=abc|market.course.breaker-half-open-calls",
        PREFIX + "warn-interval-minutes=0|market.course.warn-interval-minutes",
        PREFIX + "warn-interval-minutes=61|market.course.warn-interval-minutes",
        PREFIX + "warn-interval-minutes=-1|market.course.warn-interval-minutes",
        PREFIX + "warn-interval-minutes=abc|market.course.warn-interval-minutes"})
    @DisplayName("Invalid values stop the context and name the offending property")
    void invalidValuesFailTheBinding(String property, String field) {
        runner.withPropertyValues(property).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining(field);
        });
    }

    /**
     * Pins the design assumption of the cross-field rules: the validator reads a getter-only {@code @AssertTrue}
     * constraint and the binder ignores the setter-less boolean property. A {@code null} value keeps the default.
     */
    @ParameterizedTest(name = "window {0} with minimum calls {1} (breaker enabled {2}) fails the startup")
    @CsvSource({
        "10,11,true",
        "1,2,true",
        "10,,true",
        "10,11,false"})
    @DisplayName("Minimum calls above the window size stop the context and name both keys, whatever the flag is")
    void minimumCallsAboveTheWindowFailTheBinding(String window, String minimum, boolean enabled) {
        runner.withPropertyValues(
                        crossFieldValues("breaker-window-size", window, "breaker-minimum-calls", minimum, enabled))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("market.course.breaker-minimum-calls")
                            .hasStackTraceContaining("market.course.breaker-window-size");
                });
    }

    @ParameterizedTest(name = "minimum calls {0} with half-open calls {1} (breaker enabled {2}) fails the startup")
    @CsvSource({
        "2,,true",
        "5,6,true",
        ",21,true",
        "2,3,false"})
    @DisplayName("Half-open calls above the minimum calls stop the context and name both keys, "
            + "whatever the flag is")
    void halfOpenCallsAboveTheMinimumFailTheBinding(String minimum, String halfOpen, boolean enabled) {
        runner.withPropertyValues(
                        crossFieldValues("breaker-minimum-calls", minimum, "breaker-half-open-calls", halfOpen, enabled))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("market.course.breaker-half-open-calls")
                            .hasStackTraceContaining("market.course.breaker-minimum-calls");
                });
    }

    private static String[] crossFieldValues(String firstKey, String first, String secondKey, String second,
            boolean enabled) {
        return Stream.of(
                        PREFIX + "breaker-enabled=" + enabled,
                        first == null ? null : PREFIX + firstKey + "=" + first,
                        second == null ? null : PREFIX + secondKey + "=" + second)
                .filter(Objects::nonNull)
                .toArray(String[]::new);
    }

    @ParameterizedTest(name = "{0} is accepted")
    @CsvSource(delimiter = '|', value = {
        "breaker-window-size=1,breaker-minimum-calls=1,breaker-half-open-calls=1",
        "breaker-window-size=1000,breaker-minimum-calls=1000,breaker-half-open-calls=1000",
        "breaker-minimum-calls=3,breaker-half-open-calls=3",
        "breaker-failure-rate-threshold=1",
        "breaker-failure-rate-threshold=100",
        "breaker-open-duration-ms=1",
        "warn-interval-minutes=1",
        "warn-interval-minutes=60"})
    @DisplayName("Breaker and WARN interval boundary values are accepted and bind as written")
    void breakerBoundaryValuesAreAccepted(String assignments) {
        String[] values = Arrays.stream(assignments.split(",")).map(assignment -> PREFIX + assignment)
                .toArray(String[]::new);
        runner.withPropertyValues(values).run(context -> {
            assertThat(context).hasNotFailed();
            CourseClientProperties properties = context.getBean(CourseClientProperties.class);
            for (String assignment : assignments.split(",")) {
                String[] keyAndValue = assignment.split("=");
                assertThat(boundBreakerValue(properties, keyAndValue[0])).isEqualTo(Integer.parseInt(keyAndValue[1]));
            }
        });
    }

    private static int boundBreakerValue(CourseClientProperties properties, String key) {
        return switch (key) {
            case "breaker-window-size" -> properties.getBreakerWindowSize();
            case "breaker-failure-rate-threshold" -> properties.getBreakerFailureRateThreshold();
            case "breaker-minimum-calls" -> properties.getBreakerMinimumCalls();
            case "breaker-open-duration-ms" -> properties.getBreakerOpenDurationMs();
            case "breaker-half-open-calls" -> properties.getBreakerHalfOpenCalls();
            case "warn-interval-minutes" -> properties.getWarnIntervalMinutes();
            default -> throw new IllegalArgumentException("Unexpected key " + key);
        };
    }

    @ParameterizedTest(name = "retry {0}={1} is accepted")
    @CsvSource({
        "retry-max-attempts,1",
        "retry-max-attempts,2",
        "retry-backoff-ms,0",
        "retry-backoff-ms,1000",
        "retry-deadline-ms,1",
        "roster-cache-ttl-seconds,0",
        "roster-cache-ttl-seconds,600"})
    @DisplayName("Retry and roster cache boundary values are accepted and bind as written")
    void retryBoundaryValuesAreAccepted(String key, int value) {
        runner.withPropertyValues(PREFIX + key + "=" + value).run(context -> {
            assertThat(context).hasNotFailed();
            CourseClientProperties properties = context.getBean(CourseClientProperties.class);
            int bound = switch (key) {
                case "retry-max-attempts" -> properties.getRetryMaxAttempts();
                case "retry-backoff-ms" -> properties.getRetryBackoffMs();
                case "roster-cache-ttl-seconds" -> properties.getRosterCacheTtlSeconds();
                default -> properties.getRetryDeadlineMs();
            };
            assertThat(bound).isEqualTo(value);
        });
    }

    /**
     * The binder names the kebab key only through the test property source origin; in production the origin is the
     * file position, so the explicit constraint message is what guarantees the key and is asserted on its own.
     */
    @ParameterizedTest(name = "{0}={1} violates a constraint whose message starts with {2}")
    @CsvSource({
        "retryMaxAttempts,0,market.course.retry-max-attempts",
        "retryMaxAttempts,3,market.course.retry-max-attempts",
        "retryBackoffMs,-1,market.course.retry-backoff-ms",
        "retryBackoffMs,1001,market.course.retry-backoff-ms",
        "retryDeadlineMs,0,market.course.retry-deadline-ms",
        "rosterCacheTtlSeconds,-1,market.course.roster-cache-ttl-seconds",
        "rosterCacheTtlSeconds,601,market.course.roster-cache-ttl-seconds"})
    @DisplayName("Retry constraint messages start with the kebab-case property key, not the Java field")
    void retryConstraintMessagesNameTheKebabKey(String field, int value, String key) {
        CourseClientProperties properties = new CourseClientProperties();
        new BeanWrapperImpl(properties).setPropertyValue(field, value);

        Set<ConstraintViolation<CourseClientProperties>> violations =
                validatorFactory.getValidator().validate(properties);

        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getMessage()).startsWith(key);
    }

    /**
     * Same reasoning as the retry rows: only the Jakarta validator proves that the explicit message of each new
     * constraint starts with the kebab-case key, because the binder adds the key through the property origin.
     */
    @ParameterizedTest(name = "{0}={1} violates a constraint whose message starts with {2}")
    @CsvSource({
        "breakerWindowSize,0,market.course.breaker-window-size",
        "breakerWindowSize,1001,market.course.breaker-window-size",
        "breakerFailureRateThreshold,0,market.course.breaker-failure-rate-threshold",
        "breakerFailureRateThreshold,101,market.course.breaker-failure-rate-threshold",
        "breakerMinimumCalls,0,market.course.breaker-minimum-calls",
        "breakerMinimumCalls,1001,market.course.breaker-minimum-calls",
        "breakerOpenDurationMs,0,market.course.breaker-open-duration-ms",
        "breakerHalfOpenCalls,0,market.course.breaker-half-open-calls",
        "breakerHalfOpenCalls,1001,market.course.breaker-half-open-calls",
        "warnIntervalMinutes,0,market.course.warn-interval-minutes",
        "warnIntervalMinutes,61,market.course.warn-interval-minutes"})
    @DisplayName("Breaker constraint messages start with the kebab-case property key, not the Java field")
    void breakerConstraintMessagesNameTheKebabKey(String field, int value, String key) {
        CourseClientProperties properties = new CourseClientProperties();
        new BeanWrapperImpl(properties).setPropertyValue(field, value);

        Set<ConstraintViolation<CourseClientProperties>> violations =
                validatorFactory.getValidator().validate(properties);

        List<String> messages = violations.stream()
                .filter(violation -> field.equals(violation.getPropertyPath().toString()))
                .map(ConstraintViolation::getMessage)
                .toList();
        assertThat(messages).hasSize(1);
        assertThat(messages.get(0)).startsWith(key);
    }

    @ParameterizedTest(name = "{0}={1} and {2}={3} violate the rule: {4}")
    @CsvSource(delimiter = '|', value = {
        "breakerWindowSize|10|breakerMinimumCalls|11|market.course.breaker-minimum-calls must not exceed "
                + "market.course.breaker-window-size",
        "breakerMinimumCalls|2|breakerHalfOpenCalls|3|market.course.breaker-half-open-calls must not exceed "
                + "market.course.breaker-minimum-calls"})
    @DisplayName("Cross-field rules carry their exact message, naming both kebab-case keys")
    void crossFieldRulesCarryTheirExactMessage(String firstField, int first, String secondField, int second,
            String message) {
        CourseClientProperties properties = new CourseClientProperties();
        BeanWrapperImpl wrapper = new BeanWrapperImpl(properties);
        wrapper.setPropertyValue(firstField, first);
        wrapper.setPropertyValue(secondField, second);

        Set<ConstraintViolation<CourseClientProperties>> violations =
                validatorFactory.getValidator().validate(properties);

        assertThat(violations).extracting(ConstraintViolation::getMessage).contains(message);
    }

    @Test
    @DisplayName("The defaults satisfy every constraint and both cross-field rules")
    void defaultsViolateNothing() {
        assertThat(validatorFactory.getValidator().validate(new CourseClientProperties())).isEmpty();
    }

    @Test
    @DisplayName("Main application.properties: no env vars give the defaults")
    void mainFileDefaults() throws IOException {
        runnerWithMainFile().run(context -> {
            assertThat(context).hasNotFailed();
            CourseClientProperties properties = context.getBean(CourseClientProperties.class);
            assertThat(properties.getBasePath()).isEqualTo("/api/course");
            assertThat(properties.getConnectTimeoutMs()).isEqualTo(500);
            assertThat(properties.getReadTimeoutMs()).isEqualTo(2500);
            assertThat(properties.getRetryMaxAttempts()).isEqualTo(2);
            assertThat(properties.getRetryBackoffMs()).isEqualTo(100);
            assertThat(properties.getRetryDeadlineMs()).isEqualTo(3000);
            assertThat(properties.getRosterCacheTtlSeconds()).isEqualTo(60);
            assertBreakerDefaults(properties);
        });
    }

    @Test
    @DisplayName("Main application.properties: MARKET_COURSE_* env vars reach the properties")
    void mainFileMapsEnvironmentVariables() throws IOException {
        runnerWithMainFile().withPropertyValues(
                        "MARKET_COURSE_BASE_PATH=/env/course",
                        "MARKET_COURSE_CONNECT_TIMEOUT_MS=750",
                        "MARKET_COURSE_READ_TIMEOUT_MS=4000",
                        "MARKET_COURSE_RETRY_MAX_ATTEMPTS=1",
                        "MARKET_COURSE_RETRY_BACKOFF_MS=250",
                        "MARKET_COURSE_RETRY_DEADLINE_MS=4000",
                        "MARKET_COURSE_ROSTER_CACHE_TTL_SECONDS=300",
                        "MARKET_COURSE_BREAKER_ENABLED=false",
                        "MARKET_COURSE_BREAKER_WINDOW_SIZE=10",
                        "MARKET_COURSE_BREAKER_FAILURE_RATE_THRESHOLD=75",
                        "MARKET_COURSE_BREAKER_MINIMUM_CALLS=5",
                        "MARKET_COURSE_BREAKER_OPEN_DURATION_MS=2000",
                        "MARKET_COURSE_BREAKER_HALF_OPEN_CALLS=2",
                        "MARKET_COURSE_WARN_INTERVAL_MINUTES=30")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    CourseClientProperties properties = context.getBean(CourseClientProperties.class);
                    assertBreakerOverrides(properties);
                    assertThat(properties.getBasePath()).isEqualTo("/env/course");
                    assertThat(properties.getConnectTimeoutMs()).isEqualTo(750);
                    assertThat(properties.getReadTimeoutMs()).isEqualTo(4000);
                    assertThat(properties.getRetryMaxAttempts()).isEqualTo(1);
                    assertThat(properties.getRetryBackoffMs()).isEqualTo(250);
                    assertThat(properties.getRetryDeadlineMs()).isEqualTo(4000);
                    assertThat(properties.getRosterCacheTtlSeconds()).isEqualTo(300);
                });
    }
}
