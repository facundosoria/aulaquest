package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.models.ReviewReason;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.time.ZoneId;
import java.util.Set;

/**
 * HU96: el plazo propio del profesor, sus avisos y el paso de las respuestas abiertas a la sugerencia de la IA.
 *
 * <p>Los plazos se cuentan por evaluacion desde el vencimiento de la HU82 ({@code correction_due_at}):
 * el profesor corrige hasta {@code correction_due_at - reviewWindow}; desde ahi las respuestas con una
 * sugerencia usable quedan en manos de la IA y el profesor todavia puede cambiarlas hasta
 * {@code correction_due_at - finalizeLead}, cuando el sistema las asienta y publica la nota.</p>
 *
 * <p>Los avisos van a {@code notifications.events} con los tipos que acordamos con Social y
 * Notificaciones (Tema 11), registrados en su migracion V62. Un tipo que ellos no tienen desplegado se
 * descarta en silencio y la marca del aviso impide reenviarlo, por eso la publicacion viene apagada
 * ({@code notificationsEnabled}) y se enciende en cada entorno cuando confirman esa migracion.</p>
 *
 * <p>Los valores se validan al arrancar, como {@link ManualCorrectionDeadline}: uno invalido frena el
 * servicio nombrando la property.</p>
 *
 * @param reviewWindow         cuanto antes del vencimiento de la HU82 termina el plazo del profesor
 * @param preNotice            con cuanta anticipacion al plazo del profesor se lo avisa
 * @param finalizeLead         cuanto antes del vencimiento de la HU82 se asientan las sugerencias
 * @param groupSize            cuantas respuestas entran como maximo en un aviso
 * @param batchSize            cuantas respuestas o evaluaciones mira cada fase del barrido por vuelta
 * @param notificationsEnabled si se escriben los avisos en el outbox
 * @param notificationsTopic   el topico de Notificaciones
 * @param labelZone            la zona horaria de las fechas legibles de los avisos
 * @param targetUrl            la ruta relativa del front a la que lleva el aviso
 * @param autoPromoteReasons   los motivos de la sugerencia que el sistema puede asentar sin el profesor
 */
@ConfigurationProperties(prefix = "app.correction.handoff")
public record CorrectionHandoffSettings(Duration reviewWindow, Duration preNotice, Duration finalizeLead,
                                        int groupSize, int batchSize, boolean notificationsEnabled,
                                        String notificationsTopic, ZoneId labelZone, String targetUrl,
                                        Set<ReviewReason> autoPromoteReasons) {

    /** El prefijo de las properties, para nombrarlas en los errores. */
    private static final String PREFIX = "app.correction.handoff.";

    /**
     * Valida cada valor.
     *
     * @param reviewWindow         cuanto antes del vencimiento termina el plazo del profesor
     * @param preNotice            la anticipacion del preaviso
     * @param finalizeLead         cuanto antes del vencimiento se asientan las sugerencias
     * @param groupSize            el tope de respuestas por aviso
     * @param batchSize            el tope de la vuelta por fase
     * @param notificationsEnabled si se escriben los avisos
     * @param notificationsTopic   el topico de Notificaciones
     * @param labelZone            la zona de las fechas legibles
     * @param targetUrl            la ruta del front
     * @param autoPromoteReasons   los motivos promovibles
     * @throws IllegalArgumentException si alguno esta fuera de rango
     */
    public CorrectionHandoffSettings {
        requirePositive(reviewWindow, "review-window");
        requirePositive(preNotice, "pre-notice");
        if (finalizeLead == null || finalizeLead.isNegative()) {
            throw new IllegalArgumentException(PREFIX + "finalize-lead no puede ser negativo");
        }
        if (groupSize <= 0) {
            throw new IllegalArgumentException(PREFIX + "group-size tiene que ser positivo");
        }
        if (batchSize <= 0) {
            throw new IllegalArgumentException(PREFIX + "batch-size tiene que ser positivo");
        }
        if (notificationsTopic == null || notificationsTopic.isBlank()) {
            throw new IllegalArgumentException(PREFIX + "notifications-topic es obligatorio");
        }
        if (labelZone == null) {
            throw new IllegalArgumentException(PREFIX + "label-zone es obligatorio");
        }
        if (targetUrl == null || targetUrl.isBlank()) {
            throw new IllegalArgumentException(PREFIX + "target-url es obligatorio");
        }
        // REVIEW es como se muestra un motivo desconocido: promoverlo seria aceptar algo que nadie reviso.
        if (autoPromoteReasons == null || autoPromoteReasons.isEmpty() || autoPromoteReasons.contains(ReviewReason.REVIEW)) {
            throw new IllegalArgumentException(PREFIX + "auto-promote-reasons tiene que listar motivos conocidos");
        }
        autoPromoteReasons = Set.copyOf(autoPromoteReasons);
    }

    private static void requirePositive(final Duration value, final String property) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException(PREFIX + property + " tiene que ser positivo");
        }
    }
}
