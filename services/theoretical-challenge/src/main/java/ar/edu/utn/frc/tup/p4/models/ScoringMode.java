package ar.edu.utn.frc.tup.p4.models;

/**
 * Como se corrige una pregunta de opcion multiple: el {@code criterion.scoring.mode}.
 *
 * <p>En todos los modos una pregunta sin responder vale 0, y lo peor que puede
 * sacar el alumno es el piso de la pregunta ({@code scoring.floor}): 0 por
 * defecto, o -100 % si el profesor quiere que el error reste lo que vale.</p>
 */
public enum ScoringMode {

    /** Una sola correcta ({@code correct_index}): elegirla da 100 %, cualquier otra da el piso. */
    SINGLE,

    /**
     * Pesos por opcion ({@code weights}): se suman los pesos de las opciones
     * marcadas. Las correctas suman +100 %; las incorrectas restan lo que diga
     * su peso, aunque entre todas pasen de -100 %. El resultado queda entre el
     * piso y 100 %.
     */
    WEIGHTED,

    /**
     * Todo o nada ({@code correct_indexes}): 100 % solo si marca exactamente las
     * correctas. Si le falta alguna, 0; si marca una incorrecta, el piso.
     */
    ALL_OR_NOTHING,

    /**
     * Parcial, pero una incorrecta anula ({@code correct_indexes}): cada correcta
     * marcada suma su parte; si marca alguna incorrecta, el piso.
     */
    PARTIAL_WRONG_CANCELS
}
