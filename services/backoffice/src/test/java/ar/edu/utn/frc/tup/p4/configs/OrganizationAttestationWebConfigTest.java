package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.reporting.services.OrganizationAttestationService;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Binding tests of the attestation switch: the interceptor is registered unless
 * {@code reporting.organization-attestation.enabled=false}, and startup warns when it is on
 * while the Gateway shared secret is empty.
 */
@Tag("unit")
@DisplayName("Unit tests for OrganizationAttestationWebConfig")
class OrganizationAttestationWebConfigTest {

    private static final String DISABLED = "reporting.organization-attestation.enabled=false";
    private static final String ENABLED = "reporting.organization-attestation.enabled=true";
    private static final String SECRET = "app.security.gateway.shared-secret=s3cr3t";
    private static final String BLANK_SECRET = "app.security.gateway.shared-secret=  ";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(OrganizationAttestationService.class, () -> Mockito.mock(OrganizationAttestationService.class))
            .withUserConfiguration(OrganizationAttestationInterceptor.class, OrganizationAttestationWebConfig.class);

    private Logger configLogger;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void captureLogs() {
        configLogger = (Logger) LoggerFactory.getLogger(OrganizationAttestationWebConfig.class);
        logs = new ListAppender<>();
        logs.start();
        configLogger.addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        configLogger.detachAppender(logs);
        logs.stop();
    }

    private long warnings() {
        return logs.list.stream().filter(event -> event.getLevel() == Level.WARN).count();
    }

    @Test
    @DisplayName("Without the property the attestation is registered")
    void context_propertyMissing_registersAttestation() {
        // GIVEN / WHEN
        runner.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(OrganizationAttestationWebConfig.class);
        });
    }

    @Test
    @DisplayName("With the property set to false the attestation is not registered and nothing is warned")
    void context_propertyFalse_skipsAttestation() {
        // GIVEN
        ApplicationContextRunner disabled = runner.withPropertyValues(DISABLED);

        // WHEN
        disabled.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(OrganizationAttestationWebConfig.class);
            assertThat(warnings()).isZero();
        });
    }

    @Test
    @DisplayName("Enabled without a Gateway secret, startup warns that trust rests on the network")
    void context_enabledWithoutSecret_warnsOnce() {
        // GIVEN
        ApplicationContextRunner enabled = runner.withPropertyValues(ENABLED);

        // WHEN
        enabled.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(warnings()).isEqualTo(1);
            assertThat(logs.list.get(0).getFormattedMessage())
                    .contains("reporting.organization-attestation.enabled")
                    .contains("app.security.gateway.shared-secret");
        });
    }

    @Test
    @DisplayName("Enabled with a blank Gateway secret, startup warns too")
    void context_enabledWithBlankSecret_warns() {
        // GIVEN
        ApplicationContextRunner enabled = runner.withPropertyValues(ENABLED, BLANK_SECRET);

        // WHEN
        enabled.run(context -> {
            // THEN
            assertThat(warnings()).isEqualTo(1);
        });
    }

    @Test
    @DisplayName("Enabled with a Gateway secret, startup does not warn")
    void context_enabledWithSecret_doesNotWarn() {
        // GIVEN
        ApplicationContextRunner enabled = runner.withPropertyValues(ENABLED, SECRET);

        // WHEN
        enabled.run(context -> {
            // THEN
            assertThat(context).hasSingleBean(OrganizationAttestationWebConfig.class);
            assertThat(warnings()).isZero();
        });
    }
}
