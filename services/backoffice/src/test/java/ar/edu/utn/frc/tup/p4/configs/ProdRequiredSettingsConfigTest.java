package ar.edu.utn.frc.tup.p4.configs;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests of the prod startup guard (issue 184): prod has no defaults, so it must not start without its
 * required settings, and neither dev nor the shared properties may bring a profile or a fallback back.
 */
class ProdRequiredSettingsConfigTest {

    /** Context with only the guard, as the prod profile would load it. */
    private final ApplicationContextRunner prodRunner = new ApplicationContextRunner()
            .withUserConfiguration(ProdRequiredSettingsConfig.class)
            .withInitializer(context -> context.getEnvironment().setActiveProfiles("prod"));

    /** Every required setting with a value, plus the declared (empty) shared secret. */
    private MockEnvironment completeEnvironment() {
        return new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://db:5432/backoffice")
                .withProperty("spring.datasource.username", "backoffice")
                .withProperty("spring.datasource.password", "not-a-real-password")
                .withProperty("spring.kafka.bootstrap-servers", "event-bus:29092")
                .withProperty("app.integration.gateway.base-url", "http://api-gateway:8080")
                .withProperty("eureka.client.service-url.defaultZone", "http://eureka:8761/eureka/")
                .withProperty("app.security.gateway.shared-secret", "");
    }

    @Test
    @DisplayName("With every required setting and an explicitly empty shared secret, the guard passes")
    void verify_everythingProvided_passes() {
        assertDoesNotThrow(() -> ProdRequiredSettingsConfig.verify(completeEnvironment()));
    }

    @Test
    @DisplayName("Without any setting it fails and names each one, not their values")
    void verify_nothingProvided_failsNamingEverySetting() {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ProdRequiredSettingsConfig.verify(new MockEnvironment()));

        String message = failure.getMessage();
        assertThat(message).contains("spring.datasource.url", "spring.datasource.username",
                "spring.datasource.password", "spring.kafka.bootstrap-servers",
                "app.integration.gateway.base-url", "eureka.client.service-url.defaultZone",
                "app.security.gateway.shared-secret");
    }

    @Test
    @DisplayName("A blank value is the same as a missing one (an empty Compose variable reaches the app as '')")
    void verify_blankValues_fail() {
        MockEnvironment environment = completeEnvironment()
                .withProperty("spring.datasource.url", "  ")
                .withProperty("spring.datasource.password", "")
                .withProperty("spring.kafka.bootstrap-servers", "");

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ProdRequiredSettingsConfig.verify(environment));

        assertThat(failure.getMessage())
                .contains("spring.datasource.url", "spring.datasource.password", "spring.kafka.bootstrap-servers")
                .doesNotContain("spring.datasource.username", "app.integration.gateway.base-url");
    }

    @Test
    @DisplayName("A setting built on a placeholder nobody resolves counts as missing")
    void verify_unresolvablePlaceholder_isMissing() {
        MockEnvironment environment = completeEnvironment()
                .withProperty("spring.datasource.url", "${SPRING_DATASOURCE_URL:${DB_URL}}")
                .withProperty("app.security.gateway.shared-secret", "${GATEWAY_SHARED_SECRET}");

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ProdRequiredSettingsConfig.verify(environment));

        assertThat(failure.getMessage()).contains("spring.datasource.url", "app.security.gateway.shared-secret");
    }

    @Test
    @DisplayName("The failure message never prints a value that was provided")
    void verify_failure_doesNotLeakValues() {
        MockEnvironment environment = completeEnvironment()
                .withProperty("spring.datasource.password", "super-secret-value")
                .withProperty("spring.kafka.bootstrap-servers", "");

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ProdRequiredSettingsConfig.verify(environment));

        assertFalse(failure.getMessage().contains("super-secret-value"));
    }

    @Test
    @DisplayName("The shared secret may be empty (T01: the Gateway sends none) but must be declared")
    void verify_sharedSecret_emptyIsValidUndeclaredIsNot() {
        assertDoesNotThrow(() -> ProdRequiredSettingsConfig.verify(completeEnvironment()));

        MockEnvironment undeclared = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://db:5432/backoffice")
                .withProperty("spring.datasource.username", "backoffice")
                .withProperty("spring.datasource.password", "not-a-real-password")
                .withProperty("spring.kafka.bootstrap-servers", "event-bus:29092")
                .withProperty("app.integration.gateway.base-url", "http://api-gateway:8080")
                .withProperty("eureka.client.service-url.defaultZone", "http://eureka:8761/eureka/");
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ProdRequiredSettingsConfig.verify(undeclared));
        assertThat(failure.getMessage()).contains("app.security.gateway.shared-secret");
    }

    @Test
    @DisplayName("An empty secret starts but warns, in prod terms, that the Gateway origin check is off")
    void verify_emptySecret_warnsThatTheOriginCheckIsOff() {
        Logger guardLogger = (Logger) LoggerFactory.getLogger(ProdRequiredSettingsConfig.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        guardLogger.addAppender(appender);
        try {
            ProdRequiredSettingsConfig.verify(completeEnvironment());
        } finally {
            guardLogger.detachAppender(appender);
        }

        assertThat(appender.list).anyMatch(event -> event.getLevel() == Level.WARN
                && event.getFormattedMessage().contains("origin check is OFF")
                && event.getFormattedMessage().contains("GATEWAY_SHARED_SECRET"));
    }

    @Test
    @DisplayName("With a secret the guard stays silent and never logs its value")
    void verify_secretSet_doesNotWarnNorLogTheValue() {
        Logger guardLogger = (Logger) LoggerFactory.getLogger(ProdRequiredSettingsConfig.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        guardLogger.addAppender(appender);
        try {
            ProdRequiredSettingsConfig.verify(
                    completeEnvironment().withProperty("app.security.gateway.shared-secret", "s3cr3t-value"));
        } finally {
            guardLogger.detachAppender(appender);
        }

        assertThat(appender.list).isEmpty();
    }

    @Test
    @DisplayName("The hint says that an empty SPRING_DATASOURCE_URL wins over DB_URL")
    void verify_emptyPrimaryVariable_hintExplainsThatItWinsOverTheFallback() {
        MockEnvironment environment = completeEnvironment().withProperty("spring.datasource.url", "");

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ProdRequiredSettingsConfig.verify(environment));

        assertThat(failure.getMessage()).contains("an empty SPRING_DATASOURCE_URL wins over DB_URL",
                "DB_URL with SPRING_DATASOURCE_URL unset");
    }

    @Test
    @DisplayName("The Eureka URL is only required while the Eureka client is enabled")
    void verify_eurekaDisabled_doesNotRequireItsUrl() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://db:5432/backoffice")
                .withProperty("spring.datasource.username", "backoffice")
                .withProperty("spring.datasource.password", "not-a-real-password")
                .withProperty("spring.kafka.bootstrap-servers", "event-bus:29092")
                .withProperty("app.integration.gateway.base-url", "http://api-gateway:8080")
                .withProperty("app.security.gateway.shared-secret", "")
                .withProperty("eureka.client.enabled", "false");

        assertDoesNotThrow(() -> ProdRequiredSettingsConfig.verify(environment));
    }

    @Test
    @DisplayName("With the prod profile and no settings the context does not start")
    void prodProfile_withoutSettings_contextFailsToStart() {
        prodRunner.run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure().getMessage()).contains("Profile prod cannot start");
        });
    }

    @Test
    @DisplayName("With the prod profile and every setting the context starts")
    void prodProfile_withSettings_contextStarts() {
        prodRunner.withPropertyValues(
                "spring.datasource.url=jdbc:postgresql://db:5432/backoffice",
                "spring.datasource.username=backoffice",
                "spring.datasource.password=not-a-real-password",
                "spring.kafka.bootstrap-servers=event-bus:29092",
                "app.integration.gateway.base-url=http://api-gateway:8080",
                "eureka.client.service-url.defaultZone=http://eureka:8761/eureka/",
                "app.security.gateway.shared-secret=")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    @DisplayName("Outside prod the guard is not loaded: dev keeps starting with its own defaults")
    void devProfile_guardIsNotLoaded() {
        new ApplicationContextRunner()
                .withUserConfiguration(ProdRequiredSettingsConfig.class)
                .withInitializer(context -> context.getEnvironment().setActiveProfiles("dev"))
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    @DisplayName("application.properties does not hardcode any Spring profile")
    void sharedProperties_doNotHardcodeTheProfile() throws IOException {
        Properties shared = new Properties();
        try (InputStream in = Files.newInputStream(Path.of("src/main/resources/application.properties"))) {
            shared.load(in);
        }

        assertFalse(shared.containsKey("spring.profiles.active"),
                "the environment defines the profile (SPRING_PROFILES_ACTIVE), never the packaged jar");
        assertFalse(shared.containsKey("spring.flyway.baseline-on-migrate"));
        assertFalse(shared.containsKey("spring.flyway.out-of-order"));
    }

    @Test
    @DisplayName("application-prod.properties has no localhost, no default credentials and strict Flyway")
    void prodProperties_haveNoFallbacksAndKeepFlywayStrict() throws IOException {
        Properties prod = loadProd();

        for (String key : prod.stringPropertyNames()) {
            String value = prod.getProperty(key);
            assertFalse(value.contains("localhost"), key + " must not fall back to localhost");
        }
        for (String key : new String[] {"spring.datasource.url", "spring.datasource.username",
            "spring.datasource.password", "spring.kafka.bootstrap-servers", "eureka.client.service-url.defaultZone",
            "app.integration.gateway.base-url", "app.security.gateway.shared-secret"}) {
            // ${VAR} or ${VAR:${OTHER_VAR}}: the only fallback allowed is another variable, never a literal
            assertThat(prod.getProperty(key)).as(key).isNotNull()
                    .matches("\\$\\{[A-Z0-9_]+(:\\$\\{[A-Z0-9_]+})?}");
        }
        assertTrue("false".equals(prod.getProperty("spring.flyway.baseline-on-migrate")));
        assertTrue("false".equals(prod.getProperty("spring.flyway.out-of-order")));
        assertTrue("never".equals(prod.getProperty("spring.sql.init.mode")));
    }

    @Test
    @DisplayName("The dev profile keeps the Flyway conveniences it had before")
    void devProperties_keepFlywayConveniences() throws IOException {
        Properties dev = new Properties();
        try (InputStream in = new ClassPathResource("application-dev.properties").getInputStream()) {
            dev.load(in);
        }

        assertTrue("true".equals(dev.getProperty("spring.flyway.baseline-on-migrate")));
        assertTrue("true".equals(dev.getProperty("spring.flyway.out-of-order")));
    }

    private Properties loadProd() throws IOException {
        Properties prod = new Properties();
        try (InputStream in = new ClassPathResource("application-prod.properties").getInputStream()) {
            prod.load(in);
        }
        return prod;
    }
}
