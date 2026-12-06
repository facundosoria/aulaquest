package com.utn.tpi.roadmap.rules;

/**
 * Qué clase de elemento es dueño de una regla de desbloqueo. Los operandos de
 * la regla de un nodo son nodos y los de la regla de una sección son secciones.
 */
public enum RuleOwnerType {

    /** La regla desbloquea un nodo (HU-59). */
    NODE,

    /** La regla desbloquea una sección o subsección (HU-58). */
    SECTION
}
