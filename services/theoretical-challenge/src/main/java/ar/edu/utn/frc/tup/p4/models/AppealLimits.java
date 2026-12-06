package ar.edu.utn.frc.tup.p4.models;

import java.time.Duration;

/**
 * HU122 - Los limites de una apelacion, en un solo lugar para el DTO, el servicio y la migracion.
 */
public final class AppealLimits {

    /** Hasta cuantos puntos de codigo Unicode puede tener el motivo del alumno. */
    public static final int REASON_MAX_CODE_POINTS = 1000;

    /** Hasta cuantos puntos de codigo Unicode puede tener la respuesta del docente. */
    public static final int RESPONSE_MAX_CODE_POINTS = 2000;

    /** Cuantos caracteres pide como minimo la respuesta del docente: es el motivo de la recorreccion (HU34-CA2). */
    public static final int RESPONSE_MIN_LENGTH = 5;

    /** Cuantos dias tiene el alumno para apelar desde que se completo la nota de la entrega. */
    public static final Duration WINDOW = Duration.ofDays(7);

    private AppealLimits() {
    }
}
