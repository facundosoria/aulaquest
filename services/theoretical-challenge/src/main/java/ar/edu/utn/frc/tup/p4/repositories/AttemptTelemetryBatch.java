package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttemptTelemetryEventEntity;

import java.util.List;

/** HU113 CA2: insercion idempotente en un solo lote, dentro de la transaccion del intento. */
public interface AttemptTelemetryBatch {
    /**
     * Inserta hechos validados bajo el bloqueo del intento; una secuencia existente conserva su valor.
     * @param fresh eventos del lote; no se actualizan hechos existentes ni se reviven bajas logicas
     * @return cantidad de filas realmente insertadas; las secuencias ya guardadas no cuentan (H-07)
     */
    int insertBatch(List<AttemptTelemetryEventEntity> fresh);
}
