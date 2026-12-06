package com.utn.tpi.roadmap.services.groups;

/**
 * Acceso de un alumno a una unidad según sus comisiones (HU-44, T-44.3).
 */
public enum UnitGroupAccess {

    /** La unidad es general o es de alguna de las comisiones del alumno. */
    ALLOWED,

    /** La unidad está limitada a comisiones a las que el alumno no pertenece. */
    RESTRICTED,

    /**
     * La unidad tiene una sección de Courses asociada que Courses no encuentra.
     * No se puede saber si estaba restringida: no se concede acceso.
     */
    UNRESOLVED
}
