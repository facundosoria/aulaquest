package ar.edu.utn.frc.tup.p4.services;

/**
 * HU79 - Los rechazos del intento del cuestionario del mago, con el campo y la clave i18n que
 * traduce el front ({@code campo: clave}, en snake_case como el resto de los codigos).
 *
 * <p>Se definen una vez y los usan la lectura de la pregunta actual, la confirmacion y los
 * caminos del cuestionario comun que el mago cierra.</p>
 */
public final class WizardAttemptErrors {

    /** El intento es de un cuestionario comun: no tiene pregunta actual ni confirmacion. */
    public static final String NOT_WIZARD = "quiz_mode: attempt.wizard.not_wizard";

    /** La pregunta confirmada no es la actual: no se puede saltear ni volver atras. */
    public static final String NOT_CURRENT_QUESTION = "item_version_id: attempt.wizard.not_current_question";

    /** La pregunta ya estaba confirmada con otra respuesta: queda bloqueada. */
    public static final String ANSWER_LOCKED = "item_version_id: attempt.wizard.answer_locked";

    /**
     * El intento es del mago y se resuelve solo de a una pregunta: la vista con todas las preguntas,
     * el borrador libre y la entrega del cuestionario comun quedan cerrados (CA6).
     */
    public static final String SEQUENTIAL_ONLY = "quiz_mode: attempt.wizard.sequential_only";

    private WizardAttemptErrors() {
    }
}
