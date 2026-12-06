package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Issue #169 (T04 del Backoffice): la ventana de {@code due_soon} del resumen de Teoricos por cohorte.
 *
 * <p>Una respuesta pendiente vence pronto si su {@code correction_due_at} (HU82) cae dentro de esta ventana.
 * Backoffice confirmo 48 h configurables. No es el aviso de la bandeja del profesor, que usa otra ventana: los dos
 * numeros se configuran por separado a proposito.</p>
 *
 * <p>Se valida al arrancar, como {@link CorrectionHandoffSettings}: un valor invalido frena el servicio nombrando
 * la property.</p>
 *
 * @param dueSoonWindow cuanto antes del vencimiento una respuesta pendiente cuenta como {@code due_soon}
 */
@ConfigurationProperties(prefix = "app.cohort-summary")
public record CohortSummarySettings(Duration dueSoonWindow) {

    /**
     * Valida la ventana.
     *
     * @param dueSoonWindow la ventana de {@code due_soon}
     * @throws IllegalArgumentException si falta o no es positiva
     */
    public CohortSummarySettings {
        if (dueSoonWindow == null || dueSoonWindow.isZero() || dueSoonWindow.isNegative()) {
            throw new IllegalArgumentException("app.cohort-summary.due-soon-window tiene que ser positivo");
        }
    }
}
