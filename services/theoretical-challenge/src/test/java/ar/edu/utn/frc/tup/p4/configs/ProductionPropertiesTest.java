package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.security.TrustedGatewayMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Issue #94: probar el enlace real de variables y archivos, sin conexiones a infraestructura. */
class ProductionPropertiesTest {

    /** Configuracion explicita y descartable del ensayo. */
    private static final String[] SETTINGS = {
        "GATEWAY_URL=http://gateway.example:8080", "EUREKA_URL=http://registry.example:8761/eureka/",
        "KAFKA_SERVERS=broker.example:9092", "DB_URL=jdbc:postgresql://database.example:5432/teoricos",
        "DB_USER=migration_owner", "DB_PASSWORD=database-test-secret", "APP_CLIENT_SECRET=client-test-secret", "ITEM_SHUFFLE_SECRET=shuffle-test-secret-of-at-least-32-bytes"
    };

    /** Solo el guard y el binding, antes de crear clientes o datasources. */
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(ProductionProperties.class)
    @Import(RequiredProfile.class)
    static class Binding {
    }

    /** Archivos de secretos descartables, nunca las credenciales de la plataforma. */
    @TempDir
    private Path secrets;

    /** Carga application.properties y el perfil prod reales. */
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Binding.class)
            .withPropertyValues("spring.profiles.active=prod")
            .withInitializer(new ConfigDataApplicationContextInitializer());

    @Test
    @DisplayName("Issue #94: prod acepta configuracion completa y habilita eventos tambien fuera de Docker")
    void acceptsExplicitProductionSettings() {
        runner.withPropertyValues(SETTINGS).run(context -> {
            assertThat(context).hasNotFailed();
            final ProductionProperties config = context.getBean(ProductionProperties.class);
            assertThat(config.databaseUser()).isEqualTo("teoricos_app");
            assertThat(config.migrationUser()).isEqualTo("migration_owner");
            assertThat(config.databasePassword()).isEqualTo("database-test-secret");
            assertThat(config.clientSecret()).isEqualTo("client-test-secret");
            assertThat(config.toString()).doesNotContain("database-test-secret", "client-test-secret");
            assertThat(context.getEnvironment().getProperty("app.events.publisher.enabled")).isEqualTo("true");
            assertThat(context.getEnvironment().getProperty("app.events.consumer.enabled")).isEqualTo("true");
        });
    }

    static Stream<String> requiredVariables() {
        return Arrays.stream(SETTINGS).map(setting -> setting.substring(0, setting.indexOf('=')));
    }

    @ParameterizedTest
    @MethodSource("requiredVariables")
    @DisplayName("Issue #94: quitar una variable obligatoria impide arrancar, sin fallback local")
    void missingVariableStopsStartup(final String variable) {
        final String[] settings = Arrays.stream(SETTINGS).filter(setting -> !setting.startsWith(variable + "="))
                .toArray(String[]::new);
        runner.withPropertyValues(settings).run(context -> {
            assertThat(context).hasFailed();
            assertThat(messages(context.getStartupFailure())).contains(variable);
        });
    }

    @ParameterizedTest
    @MethodSource("requiredVariables")
    @DisplayName("Issue #94: vacio o espacios no cuentan como configuracion de produccion")
    void blankVariableStopsStartup(final String variable) {
        for (String blank : new String[]{"", "   "}) {
            runner.withPropertyValues(SETTINGS).withPropertyValues(variable + "=" + blank).run(context -> {
                assertThat(context).hasFailed();
                assertThat(messages(context.getStartupFailure())).contains(variable);
            });
        }
    }

    @ParameterizedTest
    @CsvSource({
        "GATEWAY_URL, gateway", "EUREKA_URL, ftp://registry.example", "KAFKA_SERVERS, broker.example",
        "KAFKA_SERVERS, broker.example:0", "KAFKA_SERVERS, broker.example:65536",
        "KAFKA_SERVERS, 'broker.example:9092,'", "KAFKA_SERVERS, broker.example:9092/path",
        "DB_URL, jdbc:h2:mem:prod", "ITEM_SHUFFLE_SECRET, short-shuffle-secret"
    })
    @DisplayName("Issue #94: URLs y brokers invalidos se rechazan antes de conectar")
    void malformedSettingsStopStartup(final String variable, final String value) {
        runner.withPropertyValues(SETTINGS).withPropertyValues(variable + "=" + value)
                .run(context -> assertThat(context).hasFailed());
    }

    @ParameterizedTest
    @ValueSource(strings = {"spring.datasource.username", "spring.datasource.password", "spring.flyway.user",
        "spring.flyway.password", "app.service-token.client-id", "app.service-token.client-secret"})
    @DisplayName("Issue #94: tambien se validan los overrides de las propiedades efectivas")
    void blankEffectivePropertyStopsStartup(final String property) {
        runner.withPropertyValues(SETTINGS).withPropertyValues(property + "=").run(context -> {
            assertThat(context).hasFailed();
            assertThat(messages(context.getStartupFailure())).contains(property);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod,dev", "dev,prod", "prod,test", "test,prod"})
    @DisplayName("Issue #94: prod no puede activar stubs ni configuracion de dev o test")
    void mixedProfilesAreRejected(final String profiles) {
        runner.withPropertyValues(SETTINGS).withPropertyValues("spring.profiles.active=" + profiles).run(context -> {
            assertThat(context).hasFailed();
            assertThat(messages(context.getStartupFailure())).contains("no puede combinarse");
        });
    }

    @Test
    @DisplayName("SEC-01: prod arranca con el filtro de origen en report por defecto, sin cortar al gateway")
    void trustedGatewayDefaultsToReport() {
        runner.withPropertyValues(SETTINGS).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(ProductionProperties.class).trustedGatewayMode())
                    .isEqualTo(TrustedGatewayMode.REPORT);
        });
    }

    @Test
    @DisplayName("SEC-01: enforce se acepta en prod cuando el log ya confirmo la IP del gateway")
    void trustedGatewayEnforceIsAccepted() {
        runner.withPropertyValues(SETTINGS).withPropertyValues("APP_TRUSTED_GATEWAY_MODE=enforce").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(ProductionProperties.class).trustedGatewayMode())
                    .isEqualTo(TrustedGatewayMode.ENFORCE);
        });
    }

    @Test
    @DisplayName("SEC-01: prod no arranca con el filtro de origen apagado")
    void trustedGatewayOffStopsStartup() {
        runner.withPropertyValues(SETTINGS).withPropertyValues("APP_TRUSTED_GATEWAY_MODE=off").run(context -> {
            assertThat(context).hasFailed();
            assertThat(messages(context.getStartupFailure())).contains("APP_TRUSTED_GATEWAY_MODE");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"MANAGEMENT_PORT=8088", "management.server.port="})
    @DisplayName("SEC-04: prod no arranca con actuator en el puerto de trafico")
    void actuatorOnTrafficPortStopsStartup(final String setting) {
        runner.withPropertyValues(SETTINGS).withPropertyValues(setting).run(context -> {
            assertThat(context).hasFailed();
            assertThat(messages(context.getStartupFailure())).contains("MANAGEMENT_PORT");
        });
    }

    @Test
    @DisplayName("SEC-04: los dos puertos en 0 son libres y distintos, y se aceptan")
    void randomPortsAreAccepted() {
        runner.withPropertyValues(SETTINGS).withPropertyValues("server.port=0", "management.server.port=0")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    @DisplayName("Issue #94: lista de brokers admite multiples hosts e IPv6 explicitos")
    void acceptsMultipleBrokers() {
        runner.withPropertyValues(SETTINGS).withPropertyValues("KAFKA_SERVERS=one.example:9092,[::1]:9093")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    @DisplayName("Issue #94: configtree entrega secretos sin variables de entorno ni defaults")
    void readsSecretsFromMountedFiles() throws IOException {
        Files.writeString(secrets.resolve("db-password"), "mounted-db-secret");
        Files.writeString(secrets.resolve("app-client-secret"), "mounted-client-secret");
        final String[] settings = Arrays.stream(SETTINGS)
                .filter(setting -> !setting.startsWith("DB_PASSWORD=") && !setting.startsWith("APP_CLIENT_SECRET="))
                .toArray(String[]::new);
        runner.withPropertyValues(settings)
                .withPropertyValues("spring.config.import=configtree:" + secrets.toString().replace('\\', '/') + "/")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    final ProductionProperties config = context.getBean(ProductionProperties.class);
                    assertThat(config.databasePassword()).isEqualTo("mounted-db-secret");
                    assertThat(config.migrationPassword()).isEqualTo("mounted-db-secret");
                    assertThat(config.clientSecret()).isEqualTo("mounted-client-secret");
                });
    }

    @Test
    @DisplayName("Issue #94: el archivo app.env de Vault mantiene los nombres de la plataforma")
    void readsPlatformVaultProperties() throws IOException {
        final Path file = secrets.resolve("app.env");
        Files.writeString(file, "DB_PASSWORD=platform-db-secret\nAPP_CLIENT_SECRET=platform-client-secret\n");
        final String[] settings = Arrays.stream(SETTINGS)
                .filter(setting -> !setting.startsWith("DB_PASSWORD=") && !setting.startsWith("APP_CLIENT_SECRET="))
                .toArray(String[]::new);
        runner.withPropertyValues(settings)
                .withPropertyValues("spring.config.import=" + file.toUri() + "[.properties]")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    final ProductionProperties config = context.getBean(ProductionProperties.class);
                    assertThat(config.databasePassword()).isEqualTo("platform-db-secret");
                    assertThat(config.clientSecret()).isEqualTo("platform-client-secret");
                });
    }

    private static String messages(final Throwable failure) {
        final StringBuilder result = new StringBuilder();
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            result.append(cause.getMessage()).append('\n');
        }
        return result.toString();
    }
}
