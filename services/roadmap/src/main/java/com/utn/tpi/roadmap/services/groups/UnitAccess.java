package com.utn.tpi.roadmap.services.groups;

/**
 * Acceso de un alumno a una unidad según las restricciones de su sección o
 * actividad de Courses (HU-44, T-44.3; acta T-10.1 §3.4 y §3.6).
 */
public enum UnitAccess {

    /** La unidad es general o cumple las condiciones que exige. */
    ALLOWED,

    /** La unidad está limitada a comisiones a las que el alumno no pertenece. */
    GROUP_RESTRICTED,

    /** La unidad está fuera de la ventana de fechas de una condición {@code DATE}. */
    DATE_RESTRICTED,

    /**
     * La unidad tiene una sección de Courses asociada que Courses no encuentra.
     * No se puede saber si estaba restringida: no se concede acceso.
     */
    UNRESOLVED
}
