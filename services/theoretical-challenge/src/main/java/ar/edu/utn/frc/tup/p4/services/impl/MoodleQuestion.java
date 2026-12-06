package ar.edu.utn.frc.tup.p4.services.impl;

import java.math.BigDecimal;
import java.util.List;

/**
 * HU109 - Una pregunta de Moodle tal como la leyo su formato (Moodle XML o GIFT), antes de llevarla al banco.
 *
 * <p>Los dos lectores arman esto y {@link MoodleQuestionMapper} decide, en un solo lugar, si el banco la puede
 * representar igual. Asi una pregunta de GIFT y la misma de Moodle XML siguen las mismas reglas.</p>
 *
 * @param position      la posicion de la pregunta en el archivo, desde 1, sin contar las categorias
 * @param name          el nombre de Moodle, o el principio del enunciado si el formato no lo trae
 * @param kind          el tipo de Moodle ({@code multichoice}, {@code truefalse}...)
 * @param statement     el enunciado, ya en texto
 * @param single        en una opcion multiple, si admite una sola respuesta correcta
 * @param answers       las respuestas, en el orden del archivo
 * @param graderInfo    la informacion para quien corrige un ensayo, ya en texto, o {@code null}
 * @param caseSensitive en una respuesta corta, si distingue mayusculas y minusculas
 * @param embedsFile    si el enunciado o una respuesta trae una imagen o un archivo
 * @param problem       la regla por la que el formato no pudo leer la pregunta, o {@code null}
 * @param pairs         en un emparejar, los pares en el orden del archivo; uno sin izquierda es un distractor
 */
record MoodleQuestion(long position, String name, String kind, String statement, boolean single,
                      List<MoodleAnswer> answers, String graderInfo, boolean caseSensitive, boolean embedsFile,
                      String problem, List<MatchingAndOrdering.Pair> pairs) {

    /** Opcion multiple. */
    static final String MULTICHOICE = "multichoice";

    /** Verdadero o falso. */
    static final String TRUEFALSE = "truefalse";

    /** Respuesta corta. */
    static final String SHORTANSWER = "shortanswer";

    /** Numerica. */
    static final String NUMERICAL = "numerical";

    /** Ensayo. */
    static final String ESSAY = "essay";

    /** Emparejar. */
    static final String MATCHING = "matching";

    /** Ordenar (qtype_ordering): las respuestas ya vienen en el orden correcto. */
    static final String ORDERING = "ordering";

    /** Lo que vale una respuesta correcta en Moodle, en porcentaje. */
    static final BigDecimal FULL_CREDIT = BigDecimal.valueOf(100);

    /**
     * Una pregunta que el formato no pudo leer: no llega al mapeo.
     *
     * @param position la posicion de la pregunta en el archivo
     * @param name     su nombre, si se pudo leer
     * @param rule     por que no se pudo leer
     * @return la pregunta con su problema
     */
    static MoodleQuestion unreadable(final long position, final String name, final String rule) {
        return new MoodleQuestion(position, name, "", "", false, List.of(), null, false, false, rule, List.of());
    }

    /**
     * Una respuesta de una pregunta de Moodle.
     *
     * @param text      el texto de la respuesta, ya en texto
     * @param fraction  cuanto vale, en porcentaje: 100 es la correcta, 0 una incorrecta
     * @param tolerance en una numerica, la tolerancia como esta escrita, o vacio
     */
    record MoodleAnswer(String text, BigDecimal fraction, String tolerance) {
    }
}
