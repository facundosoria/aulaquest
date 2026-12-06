package ar.edu.utn.frc.tup.p4.models;

import java.util.Arrays;
import java.util.Optional;

/**
 * Los tipos de pregunta diferidos (HU13, D-09): los nombra la historia pero no se
 * pueden usar todavia, y el servicio los rechaza con un error explicito en vez del
 * 400 generico de un tipo desconocido (CA2).
 *
 * <p>No son valores de {@link ItemType} a proposito: una conversacion (varios
 * turnos) o un debate (con terceros) rompen el modelo sincronico de "responder N
 * preguntas y entregar", y no tienen definicion de producto. Si estuvieran en el
 * enum habria que darles un validador, un lugar en {@code item_types} y una
 * respuesta para la composicion; asi no llegan a ninguno de los tres.</p>
 *
 * <p>Se reconocen por el nombre del contrato en mayusculas con coincidencia exacta
 * (HU7289). Las variantes en minusculas, con espacios o en espanol se rechazan como
 * tipo desconocido con 400.</p>
 */
public enum DeferredItemType {

    /** Una conversacion de varios turnos con el alumno. */
    CONVERSATION,

    /** Un debate estructurado en el que participan terceros. */
    STRUCTURED_DEBATE;

    /**
     * El tipo diferido que nombra un valor recibido, si nombra alguno.
     *
     * @param raw el valor del campo {@code type} tal como llego, o {@code null}
     * @return el tipo diferido, o vacio si el valor no es ninguno de ellos
     */
    public static Optional<DeferredItemType> named(final String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(type -> type.name().equals(raw))
                .findFirst();
    }
}
