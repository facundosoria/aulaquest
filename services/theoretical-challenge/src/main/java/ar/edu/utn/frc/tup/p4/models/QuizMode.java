package ar.edu.utn.frc.tup.p4.models;

/**
 * HU78 - Como se resuelve un contenido teorico: el {@code quiz_mode} que elige el
 * profesor al componer.
 *
 * <p>Los valores son los de la tabla de referencia {@code teoricos.quiz_modes}:
 * sumar uno aca obliga a sumarlo con un {@code INSERT} en una migracion nueva.</p>
 */
public enum QuizMode {

    /** Un cuestionario comun, como todos los compuestos antes de HU78. */
    STANDARD,

    /**
     * El cuestionario del mago: solo opcion multiple con una correcta, que se
     * resuelve pregunta por pregunta con un hechizo sorteado para cada pregunta siguiente.
     */
    WIZARD
}
