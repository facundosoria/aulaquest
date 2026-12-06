package com.utn.tpi.roadmap.rules;

import java.util.Set;
import java.util.UUID;

/**
 * Elemento del árbol de una regla de desbloqueo (HU-59, T-59.1): una hoja que
 * apunta a un nodo o a una sección, o un grupo AND/OR que combina operandos.
 * El árbol es de dominio puro: no sabe de bases de datos, así que sirve igual
 * con Postgres que con Neo4j (T-16.4, «Reglas de desbloqueo»).
 */
public sealed interface RuleNode permits RuleGroup, RuleLeaf {

    /**
     * Elementos (nodos o secciones) que aparecen como hoja en cualquier nivel.
     * Es lo que se dibuja como aristas {@code REQUIRES} (HU-65).
     * @return identificadores sin repetir, en el orden en que aparecen
     */
    Set<UUID> leaves();

    /**
     * Niveles de grupos anidados. Una hoja vale 0 y un grupo sin grupos hijos vale 1.
     * @return profundidad del árbol
     */
    int depth();
}
