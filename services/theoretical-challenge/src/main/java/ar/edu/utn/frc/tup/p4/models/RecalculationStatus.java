package ar.edu.utn.frc.tup.p4.models;

/** HU53, CI-71: resumen de un pedido; distinto del estado de cada preparacion. */
public final class RecalculationStatus {
    /** El pedido todavia tiene trabajo procesable. */
    public static final String PENDING = RevisionStatus.PENDING;
    /** Todas las entregas del pedido se resolvieron. */
    public static final String COMPLETED = "COMPLETED";
    /** Queda al menos un puntaje que requiere una decision docente. */
    public static final String INCOMPATIBLE = RevisionStatus.INCOMPATIBLE;

    private RecalculationStatus() {
    }
}
