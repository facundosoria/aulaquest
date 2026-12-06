package ar.edu.utn.frc.tup.p4.models;

/** HU53, CI-70: estados tecnicos; no son revisiones academicas de HU54. */
public final class RevisionStatus {
    /** Trabajo durable pendiente. */
    public static final String PENDING = "PENDING";
    /** Detalle preparado sin alterar lo vigente. */
    public static final String PREPARING = "PREPARING";
    /** Trabajo aplicado, aun si la nota consolidada no cambio. */
    public static final String CONFIRMED = "CONFIRMED";
    /** Preparacion obsoleta; se conserva para auditoria. */
    public static final String DISCARDED = "DISCARDED";
    /** Puntaje manual mayor al maximo nuevo; requiere al docente. */
    public static final String INCOMPATIBLE = "INCOMPATIBLE";
    /** O-6: motivo de incompatibilidad de la nota total manual, separado de las preguntas. */
    public static final String TOTAL_ADJUSTMENT_CONFLICT = "TOTAL_ADJUSTMENT";

    private RevisionStatus() {
    }
}

