package com.utn.tpi.roadmap.models;

import com.fasterxml.jackson.annotation.JsonValue;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Motivo por el que un nodo no está habilitado en el progreso general
 * (HU-14, T-14.1). Todos menos el último son los del gate ({@link GateReason}) y
 * se derivan de él; {@code NODE_UNAVAILABLE} es solo de progreso, porque el
 * gate lo expresa con un 403 que aquí rompería la lista entera.
 * Es un enum aparte para no ampliar el vocabulario v3 que consume el Motor.
 */
@Schema(description = "Motivo por el que el nodo no está habilitado para el alumno")
public enum NodeBlockReason {

    /** El alumno no tiene una matrícula activa en el curso. */
    NOT_ENROLLED("not_enrolled"),

    /** El curso o roadmap está archivado. */
    COURSE_ARCHIVED("course_archived"),

    /** Motivo histórico, conservado por compatibilidad; ya no bloquea otros nodos. */
    @Deprecated(since = "1.6")
    CONTENT_NOT_READ("content_not_read"),

    /** Falta un nodo prerrequisito por superar. */
    PREREQUISITE_PENDING("prerequisite_pending"),

    /** Falta completar una unidad requisito (todos sus nodos obligatorios). */
    UNIT_PREREQUISITE_PENDING("unit_prerequisite_pending"),

    /** No quedan vidas para iniciar un desafío común. */
    NO_LIVES("no_lives"),

    /** La recuperación exige cero vidas actuales (#443). */
    LIVES_AVAILABLE("lives_available"),

    /** La unidad es de comisiones a las que el alumno no pertenece (HU-44, T-44.3). */
    GROUP_RESTRICTED("group_restricted"),

    /** La unidad está fuera de la ventana de fechas de una condición {@code DATE}. */
    DATE_RESTRICTED("date_restricted"),

    /** Accounting, Courses o el Motor (#438) no respondieron sin dato vigente (T-31.1). */
    ORIGIN_UNAVAILABLE("origin_unavailable"),

    /** El Motor dio de baja el desafío del nodo (T-32.1, HU-01 CA8). */
    CHALLENGE_UNAVAILABLE("challenge_unavailable"),

    /** El nodo está encendido pero su desafío sigue en borrador en el Motor. */
    CHALLENGE_NOT_PUBLISHED("challenge_not_published"),

    /** El profesor apagó la disponibilidad del nodo (T-01.4). */
    NODE_UNAVAILABLE("node_unavailable");


    /** Valor estable publicado en el contrato JSON. */
    private final String wireValue;

    NodeBlockReason(String serializedValue) {
        wireValue = serializedValue;
    }

    /**
     * Traduce un motivo del gate. El switch es exhaustivo: un valor nuevo en
     * {@link GateReason} no compila hasta mapearlo aquí.
     * @param reason motivo del gate
     * @return el mismo motivo en el vocabulario de progreso
     */
    public static NodeBlockReason from(GateReason reason) {
        return switch (reason) {
            case NOT_ENROLLED -> NOT_ENROLLED;
            case COURSE_ARCHIVED -> COURSE_ARCHIVED;
            case CONTENT_NOT_READ -> CONTENT_NOT_READ;
            case PREREQUISITE_PENDING -> PREREQUISITE_PENDING;
            case UNIT_PREREQUISITE_PENDING -> UNIT_PREREQUISITE_PENDING;
            case NO_LIVES -> NO_LIVES;
            case LIVES_AVAILABLE -> LIVES_AVAILABLE;
            case GROUP_RESTRICTED -> GROUP_RESTRICTED;
            case DATE_RESTRICTED -> DATE_RESTRICTED;
            case ORIGIN_UNAVAILABLE -> ORIGIN_UNAVAILABLE;
            case CHALLENGE_UNAVAILABLE -> CHALLENGE_UNAVAILABLE;
            case CHALLENGE_NOT_PUBLISHED -> CHALLENGE_NOT_PUBLISHED;
        };
    }

    /**
     * Valor versionado del motivo.
     * @return nombre en snake_case
     */
    @JsonValue
    public String value() {
        return wireValue;
    }
}
