package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.models.ReviewReason;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.time.ZoneId;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU96 - Los valores del plazo del profesor se validan al arrancar, nombrando la property.
 */
class CorrectionHandoffSettingsTest {

    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Buenos_Aires");

    private static final Set<ReviewReason> REASONS = Set.of(ReviewReason.FULL_COVERAGE);

    /** Solo el binding de la property, sin el resto del contexto. */
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(CorrectionHandoffSettings.class)
    static class Binding {
    }

    /** Carga el application.properties real. */
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Binding.class)
            .withInitializer(new ConfigDataApplicationContextInitializer());

    @Test
    @DisplayName("HU96 - los avisos vienen apagados hasta que Notificaciones confirme la V62 (tpi-notifications#324)")
    void noticesAreOffByDefault() {
        runner.run(context -> assertThat(context.getBean(CorrectionHandoffSettings.class).notificationsEnabled())
                .isFalse());
    }

    @Test
    @DisplayName("HU96 - la variable de entorno enciende los avisos")
    void environmentTurnsNoticesOn() {
        runner.withPropertyValues("APP_CORRECTION_HANDOFF_NOTIFICATIONS_ENABLED=true")
                .run(context -> assertThat(context.getBean(CorrectionHandoffSettings.class).notificationsEnabled())
                        .isTrue());
    }

    @Test
    @DisplayName("HU96 - acepta los valores por defecto")
    void acceptsDefaults() {
        final CorrectionHandoffSettings settings = settings(Duration.ofHours(23), Duration.ofHours(24),
                Duration.ofMinutes(10), 50, 200, REASONS);

        assertThat(settings.autoPromoteReasons()).containsExactly(ReviewReason.FULL_COVERAGE);
        assertThat(settings.notificationsEnabled()).isFalse();
    }

    @Test
    @DisplayName("HU96 - el plazo y el preaviso tienen que ser positivos")
    void rejectsNonPositiveWindows() {
        assertThatThrownBy(() -> settings(Duration.ZERO, Duration.ofHours(24), Duration.ZERO, 50, 200, REASONS))
                .hasMessageContaining("review-window");
        assertThatThrownBy(() -> settings(Duration.ofHours(23), Duration.ofHours(-1), Duration.ZERO, 50, 200, REASONS))
                .hasMessageContaining("pre-notice");
    }

    @Test
    @DisplayName("HU96 - el adelanto del cierre no puede ser negativo, pero puede ser cero")
    void finalizeLeadCanBeZero() {
        assertThat(settings(Duration.ofHours(23), Duration.ofHours(24), Duration.ZERO, 50, 200, REASONS).finalizeLead())
                .isZero();
        assertThatThrownBy(() -> settings(Duration.ofHours(23), Duration.ofHours(24), Duration.ofMinutes(-1), 50, 200,
                REASONS)).hasMessageContaining("finalize-lead");
    }

    @Test
    @DisplayName("HU96 - los tamanos de tanda y de lote tienen que ser positivos")
    void rejectsNonPositiveSizes() {
        assertThatThrownBy(() -> settings(Duration.ofHours(23), Duration.ofHours(24), Duration.ZERO, 0, 200, REASONS))
                .hasMessageContaining("group-size");
        assertThatThrownBy(() -> settings(Duration.ofHours(23), Duration.ofHours(24), Duration.ZERO, 50, 0, REASONS))
                .hasMessageContaining("batch-size");
    }

    @Test
    @DisplayName("HU96 - la lista de motivos promovibles no puede estar vacia ni incluir REVIEW")
    void rejectsUnknownReasons() {
        assertThatThrownBy(() -> settings(Duration.ofHours(23), Duration.ofHours(24), Duration.ZERO, 50, 200, Set.of()))
                .hasMessageContaining("auto-promote-reasons");
        assertThatThrownBy(() -> settings(Duration.ofHours(23), Duration.ofHours(24), Duration.ZERO, 50, 200,
                Set.of(ReviewReason.REVIEW))).hasMessageContaining("auto-promote-reasons");
    }

    @Test
    @DisplayName("HU96 - el topico y la ruta del front son obligatorios")
    void rejectsBlankTopicAndUrl() {
        assertThatThrownBy(() -> new CorrectionHandoffSettings(Duration.ofHours(23), Duration.ofHours(24), Duration.ZERO,
                50, 200, false, " ", ZONE, "/x", REASONS)).hasMessageContaining("notifications-topic");
        assertThatThrownBy(() -> new CorrectionHandoffSettings(Duration.ofHours(23), Duration.ofHours(24), Duration.ZERO,
                50, 200, false, "notifications.events", ZONE, "", REASONS)).hasMessageContaining("target-url");
    }

    private static CorrectionHandoffSettings settings(final Duration window, final Duration preNotice,
                                                      final Duration lead, final int group, final int batch,
                                                      final Set<ReviewReason> reasons) {
        return new CorrectionHandoffSettings(window, preNotice, lead, group, batch, false, "notifications.events", ZONE,
                "/challenges/theoretical/corrections", reasons);
    }
}
