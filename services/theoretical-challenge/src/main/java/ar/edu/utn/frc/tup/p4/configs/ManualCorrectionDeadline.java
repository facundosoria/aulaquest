package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.time.Instant;

/**
 * HU82: hasta cuando el profesor puede corregir una entrega que espera nota manual.
 *
 * <p>El dueño del plazo es Engine: al abrir el intento persiste {@code correction_deadline_hours}, que es la única
 * fuente para calcular el vencimiento. Esta configuración conserva solo el margen operativo y los parámetros de los
 * barridos.</p>
 *
 * <p>El vencimiento se adelanta {@link #margin()} para que la nota cargada sobre el limite llegue al
 * motor antes de su barrido. Cuando el motor consulte la nota antes de vencer (pedido 3 de la
 * solicitud al G09), el margen pasa a cero sin tocar el codigo.</p>
 *
 * <p>Los valores se validan al arrancar: uno invalido frena el servicio nombrando la property,
 * igual que {@link RetentionSettings}.</p>
 *
 * @param margin         cuanto antes del plazo del motor deja de aceptar puntajes
 * @param dueSoon        con cuanta anticipacion se le avisa al profesor que una correccion vence
 * @param sweepBatchSize cuantas evaluaciones vence el barrido como maximo por vuelta
 */
@ConfigurationProperties(prefix = "app.correction.manual-deadline")
public record ManualCorrectionDeadline(Duration margin, Duration dueSoon, int sweepBatchSize) {

    /** Horas con las que Engine vencia un intento que se abrio sin mandar su plazo; solo para filas anteriores. */
    public static final int LEGACY_HOURS = 72;

    /** El plazo mas corto que acepta la apertura del motor. */
    public static final int MIN_HOURS = 1;

    /** El plazo mas largo que acepta la apertura del motor: 30 dias. */
    public static final int MAX_HOURS = 720;

    /**
     * Valida el margen, el aviso y el lote.
     *
     * @param margin         adelanto del vencimiento
     * @param dueSoon        anticipacion del aviso al profesor
     * @param sweepBatchSize tope del barrido por vuelta
     * @throws IllegalArgumentException si algun valor esta fuera de rango
     */
    public ManualCorrectionDeadline {
        if (margin == null || margin.isNegative()) {
            throw new IllegalArgumentException("app.correction.manual-deadline.margin no puede ser negativo");
        }
        if (dueSoon == null || dueSoon.isNegative() || dueSoon.isZero()) {
            throw new IllegalArgumentException("app.correction.manual-deadline.due-soon tiene que ser positivo");
        }
        if (sweepBatchSize <= 0) {
            throw new IllegalArgumentException("app.correction.manual-deadline.sweep-batch-size tiene que ser positivo");
        }
    }

    /**
     * Hasta cuando se aceptan puntajes para una entrega. Un margen que no entra en el plazo no
     * se descuenta: venceria en el mismo momento de la entrega.
     *
     * @param deliveredAt el instante de la entrega, el mismo que recibe el motor como {@code submittedAt}
     * @param engineHours el plazo obligatorio que Engine persistio al abrir el intento
     * @return el vencimiento de la correccion
     * @throws IllegalArgumentException si no se recibió el plazo de Engine
     */
    public Instant dueAt(final Instant deliveredAt, final Integer engineHours) {
        if (engineHours == null || engineHours < MIN_HOURS || engineHours > MAX_HOURS) {
            throw new IllegalArgumentException("correction_deadline_hours debe venir de Engine y estar entre "
                    + MIN_HOURS + " y " + MAX_HOURS);
        }
        final Duration window = Duration.ofHours(engineHours);
        return deliveredAt.plus(margin.compareTo(window) < 0 ? window.minus(margin) : window);
    }

    /**
     * Si una correccion vence dentro del aviso al profesor.
     *
     * @param dueAt el vencimiento, o {@code null} si la entrega no lo tiene
     * @param now   el instante de la consulta
     * @return {@code true} si vence antes de {@code now + dueSoon}
     */
    public boolean isDueSoon(final Instant dueAt, final Instant now) {
        return dueAt != null && dueAt.isBefore(now.plus(dueSoon));
    }
}
