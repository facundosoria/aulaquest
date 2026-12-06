package ar.edu.utn.frc.tup.p4.models;

import tools.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Proyeccion interna de las versiones fijas de la composicion HU14.
 * Nunca se devuelve directamente al alumno porque incluye la clave.
 *
 * @param contentId identificador del contenido
 * @param teacherId profesor dueno
 * @param gradeScale HU71: la escala en la que se muestra el contenido, 10 o 100
 * @param quizMode HU78: si es un cuestionario comun o del mago
 * @param questions preguntas resueltas por el adaptador del modelo acordado
 * @param presentationMode HU74: como lo ve el alumno
 * @param navigation HU74: si el alumno puede volver sobre sus respuestas
 * @param levelKind HU74: la forma del nivel del arcade
 * @param challengeId HU74: el desafio del motor al que pertenece el contenido, o null si no lo tiene
 * @param shuffleQuestions HU100: si cada intento sortea su orden de preguntas
 * @param showCorrection si el alumno ve la correccion de cada pregunta al terminar el intento
 * @param drawRules bolsa de preguntas: las reglas de sorteo, vacia si todas son fijas
 */
public record ReadableContent(UUID contentId, String teacherId, int gradeScale, QuizMode quizMode,
                              List<Question> questions, PresentationMode presentationMode,
                              NavigationMode navigation, LevelKind levelKind, UUID challengeId,
                              boolean shuffleQuestions, boolean showCorrection, List<DrawRule> drawRules) {

    /**
     * Un contenido sin los modos de HU74 ni desafio: clasico, libre y pasarela.
     *
     * @param content  identificador del contenido
     * @param teacher  profesor dueno
     * @param scale    HU71: la escala en la que se muestra el contenido, 10 o 100
     * @param quiz     HU78: si es un cuestionario comun o del mago
     * @param resolved preguntas resueltas
     */
    public ReadableContent(final UUID content, final String teacher, final int scale,
                           final QuizMode quiz, final List<Question> resolved) {
        this(content, teacher, scale, quiz, resolved,
                PresentationMode.CLASSIC, NavigationMode.FREE, LevelKind.WALKWAY, null, false, true, List.of());
    }

    /**
     * CI-53: la version corresponde exactamente al contenido mostrado.
     * @param itemVersionId version presentada
     * @param statement enunciado
     * @param type tipo de pregunta
     * @param points puntaje asignado
     * @param payload datos visibles
     * @param criterion clave exclusiva del profesor
     * @param drawRule bolsa de preguntas: la regla a la que pertenece, o null si es fija
     */
    public record Question(Long itemVersionId, String statement, String type, BigDecimal points,
                           JsonNode payload, JsonNode criterion, Integer drawRule) {

        /**
         * Una pregunta fija.
         *
         * @param version   version presentada
         * @param text      enunciado
         * @param kind      tipo de pregunta
         * @param score     puntaje asignado
         * @param data      datos visibles
         * @param answerKey clave exclusiva del profesor
         */
        public Question(final Long version, final String text, final String kind, final BigDecimal score,
                        final JsonNode data, final JsonNode answerKey) {
            this(version, text, kind, score, data, answerKey, null);
        }
    }

    /**
     * Bolsa de preguntas: una regla de sorteo.
     *
     * @param rule             el numero de la regla
     * @param drawCount        cuantas preguntas sortea
     * @param distributionMode reparto equitativo: al azar o las menos recibidas
     */
    public record DrawRule(Integer rule, Integer drawCount, DistributionMode distributionMode) {

        /**
         * Una regla al azar.
         *
         * @param number el numero de la regla
         * @param count  cuantas preguntas sortea
         */
        public DrawRule(final Integer number, final Integer count) {
            this(number, count, DistributionMode.RANDOM);
        }
    }
}
