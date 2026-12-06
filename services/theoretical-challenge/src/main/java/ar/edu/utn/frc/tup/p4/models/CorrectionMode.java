package ar.edu.utn.frc.tup.p4.models;

import java.util.Collection;
import java.util.Objects;

/**
 * CI-73 - Como se corrige un contenido teorico, y por lo tanto que le muestra el
 * G09 al alumno despues de entregar.
 *
 * <p>{@link #IMMEDIATE}: el resultado llega en segundos. {@link #DEFERRED}: hay
 * preguntas que espera un profesor, y corresponde mostrar "en correccion".</p>
 *
 * <p>El modo <strong>se calcula</strong> de las preguntas incluidas y nunca lo
 * elige el cliente (HU14, CA3): alcanza con una sola pregunta que necesite a un
 * profesor para que todo el contenido sea diferido. Es el mismo valor que viaja
 * en la ficha al componer y en la respuesta al despacho del cierre, y un
 * contenido publicado como IMMEDIATE nunca pasa a DEFERRED.</p>
 */
public enum CorrectionMode {

    /** Todas las preguntas las corrige el servicio. */
    IMMEDIATE,

    /** Al menos una pregunta la tiene que corregir un profesor. */
    DEFERRED;

    /**
     * El modo que exigen las preguntas de un contenido.
     *
     * @param items las preguntas del contenido, en cualquier orden
     * @return {@link #DEFERRED} si alguna necesita a un profesor, {@link #IMMEDIATE} si no
     * @throws IllegalArgumentException si no hay preguntas: un contenido vacio no
     *         tiene modo de correccion, y devolver IMMEDIATE taparia el error
     */
    public static CorrectionMode requiredBy(Collection<? extends Gradable> items) {
        Objects.requireNonNull(items, "items");
        if (items.isEmpty()) {
            throw new IllegalArgumentException("Un contenido sin preguntas no tiene modo de correccion");
        }
        return items.stream().anyMatch(Gradable::needsTeacherReview) ? DEFERRED : IMMEDIATE;
    }
}
