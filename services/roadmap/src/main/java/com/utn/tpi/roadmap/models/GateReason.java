package com.utn.tpi.roadmap.models;

import com.fasterxml.jackson.annotation.JsonValue;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Vocabulario de motivos del gate de HU-15 (acta del gate v1.4).
 * {@code GROUP_RESTRICTED} y {@code DATE_RESTRICTED} se evalúan siempre;
 * {@code ORIGIN_UNAVAILABLE} reemplaza al 503.
 */
@Schema(description = "Motivo funcional por el que el alumno no está habilitado")
public enum GateReason {

    /** El alumno no tiene una matrícula activa en el curso. */
    NOT_ENROLLED("not_enrolled"),

    /** El curso o roadmap está archivado. */
    COURSE_ARCHIVED("course_archived"),

    /** Motivo histórico, conservado por compatibilidad; ya no bloquea desafíos. */
    @Deprecated(since = "1.6")
    CONTENT_NOT_READ("content_not_read"),

    /** Falta un nodo prerrequisito por superar (HU-02). */
    PREREQUISITE_PENDING("prerequisite_pending"),

    /** Falta completar una unidad requisito (todos sus nodos obligatorios). */
    UNIT_PREREQUISITE_PENDING("unit_prerequisite_pending"),

    /** No quedan vidas para iniciar un desafío común. */
    NO_LIVES("no_lives"),

    /** La recuperación exige cero vidas actuales (#443). */
    LIVES_AVAILABLE("lives_available"),

    /** La unidad es de comisiones a las que el alumno no pertenece (HU-44, T-44.3). */
    GROUP_RESTRICTED("group_restricted"),

    /** La unidad está fuera de la ventana de una condición DATE. */
    DATE_RESTRICTED("date_restricted"),

    /**
     * Accounting o Courses no respondieron y no hay dato vigente (HT-31, T-31.1), o el
     * Motor no dijo si el próximo intento arriesga una vida (#438).
     * Fail-closed (DEC-003): nunca habilita ni se convierte en otro motivo.
     */
    ORIGIN_UNAVAILABLE("origin_unavailable"),

    /** El Motor dio de baja el desafío del nodo (T-32.1, HU-01 CA8; acta v1.5). */
    CHALLENGE_UNAVAILABLE("challenge_unavailable"),

    /** Nodo encendido con el desafío en borrador; el gate lo responde con 403. */
    CHALLENGE_NOT_PUBLISHED("challenge_not_published");

    /** Valor estable publicado en el contrato JSON. */
    private final String wireValue;

    GateReason(String serializedValue) {
        wireValue = serializedValue;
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
