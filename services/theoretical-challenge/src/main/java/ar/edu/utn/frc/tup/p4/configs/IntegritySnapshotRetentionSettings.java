package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * HU118: cuanto se conservan las fotos del texto ({@code ANSWER_SNAPSHOT}) de un intento ya resuelto y
 * cuantos intentos vacia el barrido por vuelta.
 *
 * <p>El margen cubre un reclamo sobre la nota despues de cerrar o de resolver la ultima alerta. Como D13 en
 * HU19, es una regla de privacidad y no una constante del dominio: va en
 * {@code app.retention.integrity-snapshot-days} para que cambiarla no exija desplegar codigo. Comparte el
 * prefijo con {@link RetentionSettings} pero va en su propio record, para no cambiar la anonimizacion.</p>
 *
 * <p>Los valores se validan al arrancar: uno invalido frena el servicio nombrando la property (CA3).</p>
 *
 * @param integritySnapshotDays      dias que se conservan las fotos desde el cierre o la ultima resolucion
 * @param integritySnapshotBatchSize cuantos intentos vacia el barrido como maximo por vuelta
 */
@ConfigurationProperties(prefix = "app.retention")
public record IntegritySnapshotRetentionSettings(int integritySnapshotDays, int integritySnapshotBatchSize) {

    /**
     * Valida el margen y el lote.
     *
     * @param integritySnapshotDays      dias de retencion de las fotos
     * @param integritySnapshotBatchSize tope de intentos por vuelta
     * @throws IllegalArgumentException si alguno no es positivo
     */
    public IntegritySnapshotRetentionSettings {
        if (integritySnapshotDays <= 0) {
            throw new IllegalArgumentException("app.retention.integrity-snapshot-days tiene que ser positivo");
        }
        if (integritySnapshotBatchSize <= 0) {
            throw new IllegalArgumentException("app.retention.integrity-snapshot-batch-size tiene que ser positivo");
        }
    }
}
