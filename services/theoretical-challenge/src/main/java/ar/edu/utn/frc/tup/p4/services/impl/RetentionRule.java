package ar.edu.utn.frc.tup.p4.services.impl;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * La regla de D13 para decidir si un lote se puede anonimizar (HU19).
 *
 * <p>Un alumno se puede anonimizar cuando paso el plazo de retencion desde su ultima actividad y no
 * tiene un intento en curso. Es la lectura "A" que eligio el grupo: el 409 aparece mientras el plazo
 * <em>todavia no</em> se cumplio. La task de Taiga lo redactaba como "actividad dentro del plazo",
 * que se podia leer al reves; esta es la intencion de la HU, que anonimiza a quien ya cumplio los
 * cinco anos.</p>
 *
 * <p>La ultima actividad es la mas reciente entre el ultimo guardado de sus borradores
 * ({@code draft_attempt.updated_at}) y el ultimo cierre de sus entregas
 * ({@code evaluation.closed_at}). Un alumno sin ninguna actividad no bloquea: no tiene nada que
 * anonimizar, y la ejecucion lo cuenta como pedido sin cambios.</p>
 *
 * <p>Es una funcion pura, sin Spring ni base, para poder probar los bordes del plazo con instantes
 * fijos. Las consultas que la alimentan estan en {@code DraftAttemptRepository}.</p>
 */
public final class RetentionRule {

    private RetentionRule() {
    }

    /**
     * El instante desde el cual una actividad cae dentro del periodo de retencion.
     *
     * <p>Se resta en anos calendario y en UTC (CI-76), no en dias: cinco anos no son
     * {@code 5 * 365} dias cuando en el medio hay un 29 de febrero.</p>
     *
     * @param now   el instante actual
     * @param years el plazo de retencion, en anos
     * @return el corte: una actividad posterior a este instante todavia esta dentro del plazo
     */
    public static Instant cutoff(final Instant now, final int years) {
        return now.atOffset(ZoneOffset.UTC).minusYears(years).toInstant();
    }

    /**
     * Clasifica a los alumnos de un lote.
     *
     * <p>Un alumno con actividad justo en el corte ya cumplio el plazo: el limite se cuenta a favor
     * de la anonimizacion, porque "se cumplen cinco anos" el mismo dia del aniversario.</p>
     *
     * @param requested       los alumnos pedidos, sin repetir
     * @param lastActivity    la ultima actividad de cada alumno que tiene alguna
     * @param withOpenAttempt los alumnos con un intento que todavia puede estar vigente
     * @param cutoff          el corte calculado con {@link #cutoff(Instant, int)}
     * @return cuantos alumnos bloquean el lote y por que motivo
     */
    public static Verdict evaluate(final Set<String> requested, final Map<String, Instant> lastActivity,
                                   final Set<String> withOpenAttempt, final Instant cutoff) {
        final Set<String> open = new HashSet<>();
        final Set<String> recent = new HashSet<>();
        for (final String student : requested) {
            if (withOpenAttempt.contains(student)) {
                open.add(student);
            }
            final Instant last = lastActivity.get(student);
            if (last != null && last.isAfter(cutoff)) {
                recent.add(student);
            }
        }
        final Set<String> blocked = new HashSet<>(open);
        blocked.addAll(recent);
        return new Verdict(open.size(), recent.size(), blocked.size());
    }

    /**
     * El resultado de aplicar la regla a un lote. Solo lleva conteos: ni el rechazo ni su log nombran
     * a ningun alumno (D12).
     *
     * @param withOpenAttempt alumnos con un intento que todavia puede estar vigente
     * @param withRecentActivity alumnos cuya ultima actividad esta dentro del plazo de retencion
     * @param blockedStudents alumnos distintos que bloquean por al menos uno de los dos motivos
     */
    public record Verdict(int withOpenAttempt, int withRecentActivity, int blockedStudents) {

        /**
         * Si el lote se tiene que rechazar entero.
         *
         * @return {@code true} si al menos un alumno no cumple la regla
         */
        public boolean blocked() {
            return blockedStudents > 0;
        }
    }
}
