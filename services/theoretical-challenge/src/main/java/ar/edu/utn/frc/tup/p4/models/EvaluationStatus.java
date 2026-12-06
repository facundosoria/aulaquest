package ar.edu.utn.frc.tup.p4.models;

/** CI-40/HU33: estados persistidos compartidos por la evaluacion y su detalle. */
public final class EvaluationStatus {

    /** Correccion finalizada o acuse de cierre con respuestas (CI-40). */
    public static final String FINAL = "FINAL";

    /** Estado interno: quedan preguntas por corregir, sin nota consolidada. */
    public static final String PENDING = "PENDING";

    /** Cierre sin respuestas; en entrega o vencimiento se informa cero al motor. */
    public static final String NO_ANSWERS = "NO_ANSWERS";

    /**
     * HU82: vencio el plazo de correccion manual sin que el profesor terminara. No acepta mas
     * puntajes ni publica nota: el motor ya cerro el intento sin veredicto.
     */
    public static final String EXPIRED = "EXPIRED";

    private EvaluationStatus() {
    }
}
