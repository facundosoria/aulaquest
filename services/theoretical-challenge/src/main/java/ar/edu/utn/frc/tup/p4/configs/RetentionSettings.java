package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * El plazo de retencion y el tamano de lote de la anonimizacion del registro academico (HU19).
 *
 * <p>El plazo sale de la property {@code app.retention.anonymization-years}, como pide D13: la
 * normativa habla de cinco anos, pero es una regla legal y no una constante del dominio, asi que
 * cambiarla no tiene que exigir un despliegue de codigo. El lote tiene un tope porque la HU
 * permite ejecutar por lotes fuera de horario, no anonimizar la base entera en un solo pedido.</p>
 *
 * <p>Los valores se validan al arrancar: uno invalido frena el servicio nombrando la property,
 * igual que {@link DraftLimits}.</p>
 *
 * @param anonymizationYears    anos sin actividad que tiene que cumplir un alumno para anonimizarlo
 * @param anonymizationMaxBatch cuantos alumnos distintos se aceptan como maximo en un mismo pedido
 */
@ConfigurationProperties(prefix = "app.retention")
public record RetentionSettings(int anonymizationYears, int anonymizationMaxBatch) {

    /**
     * Valida el plazo y el lote.
     *
     * @param anonymizationYears    anos de retencion
     * @param anonymizationMaxBatch tope de alumnos por pedido
     * @throws IllegalArgumentException si alguno no es positivo
     */
    public RetentionSettings {
        if (anonymizationYears <= 0) {
            throw new IllegalArgumentException("app.retention.anonymization-years tiene que ser positivo");
        }
        if (anonymizationMaxBatch <= 0) {
            throw new IllegalArgumentException("app.retention.anonymization-max-batch tiene que ser positivo");
        }
    }
}
