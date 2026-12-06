package com.utn.tpi.roadmap.rules;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Dónde se guardan los árboles de reglas. Hoy lo implementa Postgres; cuando la
 * estructura pase a Neo4j (HT-18, T-18.6) se cambia la implementación sin tocar
 * a quien guarda y evalúa reglas.
 */
public interface RuleTreeStore {

    /**
     * Regla guardada de un dueño.
     * @param ownerId nodo o sección dueño
     * @param type tipo de dueño
     * @return el grupo raíz, o vacío si el dueño no tiene un árbol guardado
     */
    Optional<RuleGroup> find(UUID ownerId, RuleOwnerType type);

    /**
     * Reglas guardadas de varios dueños en una pasada.
     * @param ownerIds nodos o secciones dueños
     * @param type tipo de dueño
     * @return el grupo raíz por dueño; falta la clave si no tiene un árbol guardado
     */
    Map<UUID, RuleGroup> findAll(Collection<UUID> ownerIds, RuleOwnerType type);

    /**
     * Dueños de un curso cuya regla exige XP mínimo en algún grupo.
     * @param courseCohortId cohorte del curso
     * @param type tipo de dueño
     * @return los nodos o secciones con una regla de XP
     */
    List<UUID> findOwnerIdsWithMinXp(UUID courseCohortId, RuleOwnerType type);

    /**
     * Reemplaza la regla del dueño: da de baja el árbol anterior y guarda el nuevo.
     * @param ownerId nodo o sección dueño
     * @param type tipo de dueño
     * @param courseCohortId cohorte del curso del dueño (RF-NFR-01)
     * @param tree nuevo grupo raíz
     */
    void replace(UUID ownerId, RuleOwnerType type, UUID courseCohortId, RuleGroup tree);

    /**
     * Quita la regla del dueño: queda sin un árbol guardado.
     * @param ownerId nodo o sección dueño
     * @param type tipo de dueño
     */
    void clear(UUID ownerId, RuleOwnerType type);

    /**
     * Indica si un nodo o sección sigue siendo hoja de alguna regla vigente.
     * @param elementId nodo o sección exigida
     * @param elementType tipo del elemento exigido
     * @return true si alguna regla lo exige
     */
    boolean isLeafReferenced(UUID elementId, RuleElementType elementType);
}
