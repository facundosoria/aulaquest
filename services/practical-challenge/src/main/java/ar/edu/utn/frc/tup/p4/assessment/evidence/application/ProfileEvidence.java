package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.CodeOriginBreakdown;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * La evidencia de un intento, ya leída y ordenada, de la que sale el perfil de uso de IA. Es el límite entre la
 * lectura (eventos y servicios existentes) y el cálculo, que es una función pura de este valor.
 *
 * @param attemptId el intento
 * @param policy la política de IA con la que abrió
 * @param startedAt cuándo empezó a correr, o null si no se sabe
 * @param prompts los pedidos del alumno, del más viejo al más nuevo
 * @param turns los turnos del agente que terminaron
 * @param policyDenials negativas de la política
 * @param guardActions respuestas que el filtro de llm recortó
 * @param work edición y ejecución propias del alumno, del más viejo al más nuevo
 * @param testRuns ejecuciones con resumen de tests, del más viejo al más nuevo
 * @param changes qué pasó con los cambios del agente
 * @param origin líneas por origen
 * @param similarity parte del código final que se parece a una respuesta de la IA, o null
 */
@SuppressWarnings("PMD.CommentSize")
record ProfileEvidence(String attemptId, String policy, Instant startedAt, List<Prompt> prompts, List<Turn> turns,
        long policyDenials, long guardActions, List<Work> work, List<TestRun> testRuns, AgentChanges changes,
        CodeOriginBreakdown origin, Double similarity) {

    // Copy the lists to keep the value immutable.
    ProfileEvidence {
        prompts = List.copyOf(prompts);
        turns = List.copyOf(turns);
        work = List.copyOf(work);
        testRuns = List.copyOf(testRuns);
    }

    /**
     * Un pedido del alumno.
     *
     * @param eventId el AI_REQUEST
     * @param at cuándo lo guardó el servidor
     * @param intent la intención efectiva (la de llm si vino, si no la del clasificador local)
     * @param message el texto
     * @param hasContext si adjuntó archivos de contexto
     * @param turnId el turno del agente al que pertenece, o null
     */
    record Prompt(UUID eventId, Instant at, String intent, String message, boolean hasContext, String turnId) {

        /**
         * Copia del pedido con el turno al que pertenece.
         * @param turn el turno
         * @return el pedido con su turno
         */
        Prompt inTurn(String turn) {
            return new Prompt(eventId, at, intent, message, hasContext, turn);
        }
    }

    /**
     * Un turno del agente que terminó.
     *
     * @param turnId el turno
     * @param start cuándo empezó
     * @param end cuándo terminó
     * @param steps pasos que dio
     * @param tokens tokens del prompt y de la respuesta
     * @param reason end, cap, cancelled o error
     */
    record Turn(String turnId, Instant start, Instant end, long steps, long tokens, String reason) {
    }

    /**
     * Una acción propia del alumno.
     *
     * @param at cuándo
     * @param edit true si fue una edición, false si fue una ejecución
     */
    record Work(Instant at, boolean edit) {
    }

    /**
     * Una ejecución con resumen de tests.
     *
     * @param at cuándo la observó el servidor
     * @param failed tests que fallaron
     */
    record TestRun(Instant at, long failed) {
    }

    /**
     * Qué pasó con los cambios del agente.
     *
     * @param proposed propuestos
     * @param accepted aceptados tal cual
     * @param modified aceptados con cambios
     * @param rejected rechazados
     * @param reverted deshechos
     * @param editedAfter aplicados y editados después
     * @param keptAt cuándo el agente escribió cada cambio que el alumno conservó (tal cual o editado)
     */
    record AgentChanges(long proposed, long accepted, long modified, long rejected, long reverted, long editedAfter,
            List<Instant> keptAt) {

        /** Sin cambios del agente. */
        static final AgentChanges NONE = new AgentChanges(0, 0, 0, 0, 0, 0, List.of());

        // Copy the list to keep the value immutable.
        AgentChanges {
            keptAt = List.copyOf(keptAt);
        }
    }
}
