package ar.edu.utn.frc.tup.p4.models;

/**
 * Lo unico que la composicion necesita saber de una pregunta para decidir su
 * modo de correccion: si la corrige el servicio o la tiene que corregir un
 * profesor.
 *
 * <p>Es una interfaz y no el tipo de item en si porque los tipos son de HU12 (el
 * frente del banco). Cuando ese enum exista, lo implementa; hasta entonces la
 * regla de {@link CorrectionMode} se puede escribir y probar sin esperarlo.</p>
 */
public interface Gradable {

    /**
     * Si la respuesta la tiene que mirar un profesor.
     *
     * @return {@code true} para una pregunta como la abierta (HU13); {@code false}
     *         para los cuatro tipos autocorregibles del sprint
     */
    boolean needsTeacherReview();
}
