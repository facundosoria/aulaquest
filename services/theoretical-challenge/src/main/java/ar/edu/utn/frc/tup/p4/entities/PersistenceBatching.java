package ar.edu.utn.frc.tup.p4.entities;

/**
 * HU50 (CI-72), issue #102: reserva de ids que permite insertar las copias por lotes.
 *
 * <p>En PostgreSQL es parte del esquema, no un ajuste de rendimiento por entorno: debe coincidir
 * con el incremento de las secuencias definido por Flyway. El tamano del lote JDBC
 * se configura por separado y no cambia la reserva de identificadores.</p>
 */
public final class PersistenceBatching {

    /** Cantidad de identificadores de cada reserva, igual al incremento de las cuatro secuencias. */
    public static final int ID_ALLOCATION_SIZE = 50;

    /** Evita instanciar el contrato de reserva de identificadores. */
    private PersistenceBatching() {
    }
}
