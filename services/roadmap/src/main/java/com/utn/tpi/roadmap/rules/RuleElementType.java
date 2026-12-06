package com.utn.tpi.roadmap.rules;

/**
 * Qué clase de elemento referencia una hoja de una regla de desbloqueo. Hasta
 * ahora el tipo se deducía del dueño de la regla; el operando lo guarda explícito
 * para no depender del grupo que lo contiene.
 */
public enum RuleElementType {

    /** La hoja apunta a un nodo. */
    NODE,

    /** La hoja apunta a una sección. */
    SECTION
}
