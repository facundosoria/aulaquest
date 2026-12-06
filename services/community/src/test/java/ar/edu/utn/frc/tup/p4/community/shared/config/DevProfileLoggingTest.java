package ar.edu.utn.frc.tup.p4.community.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.logging.LoggingApplicationListener;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggerConfiguration;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.support.ResourcePropertySource;

/** The dev profile must not flood the log: service logs at INFO and a missing broker stays quiet. */
class DevProfileLoggingTest {

    private static final String APP_LEVEL = "logging.level.ar.edu.utn.frc.tup.p4";

    private static final String KAFKA_NETWORK_LEVEL = "logging.level.org.apache.kafka.clients.NetworkClient";

    @Test
    void devLogsTheServiceAtInfoSoRequestLogFilterStillEmits() throws IOException {
        assertThat(environment("dev").getProperty(APP_LEVEL)).isEqualTo("INFO");
    }

    @Test
    void devSilencesKafkaReconnectWarningsWhenThereIsNoBroker() throws IOException {
        assertThat(environment("dev").getProperty(KAFKA_NETWORK_LEVEL)).isEqualTo("ERROR");
    }

    @Test
    void prodKeepsKafkaConnectionWarnings() throws IOException {
        assertThat(environment("prod").getProperty(KAFKA_NETWORK_LEVEL)).isNull();
        assertThat(environment("prod").getProperty(APP_LEVEL)).isEqualTo("INFO");
    }

    @Test
    void devAppliesLogLevelsToLoggingSystem() throws IOException {
        final StandardEnvironment env = environment("dev");
        final LoggingSystem system = LoggingSystem.get(getClass().getClassLoader());
        new TestLoggingListener().configure(system, env);

        final LoggerConfiguration kafkaConfig = system.getLoggerConfiguration("org.apache.kafka.clients.NetworkClient");
        assertThat(kafkaConfig).isNotNull();
        assertThat(kafkaConfig.getEffectiveLevel()).isEqualTo(LogLevel.ERROR);

        final LoggerConfiguration appConfig = system.getLoggerConfiguration("ar.edu.utn.frc.tup.p4");
        assertThat(appConfig).isNotNull();
        assertThat(appConfig.getEffectiveLevel()).isEqualTo(LogLevel.INFO);
    }

    private static StandardEnvironment environment(final String profile) throws IOException {
        final StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(
                new ResourcePropertySource("classpath:application-" + profile + ".properties"));
        env.getPropertySources().addLast(new ResourcePropertySource("classpath:application.properties"));
        return env;
    }

    private static final class TestLoggingListener extends LoggingApplicationListener {
        void configure(final LoggingSystem system, final ConfigurableEnvironment env) {
            setLogLevels(system, env);
        }
    }
}
