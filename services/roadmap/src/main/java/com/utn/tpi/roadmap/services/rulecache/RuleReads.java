package com.utn.tpi.roadmap.services.rulecache;

import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleOwnerType;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Lecturas de estructura que necesita el gate para evaluar las reglas
 * (HT-18, T-18.4). Lo del alumno (qué completó, su XP) no pasa por acá.
 */
public interface RuleReads {

    /**
     * Árbol guardado de un nodo o una unidad.
     * @param ownerId nodo o unidad
     * @param type si es nodo o unidad
     * @return el árbol, o vacío si usa la lista plana
     */
    Optional<RuleGroup> tree(UUID ownerId, RuleOwnerType type);

    /**
     * Modo AND u OR de la lista plana del nodo.
     * @param nodeId nodo
     * @return el modo; AND si el nodo no existe o no tiene
     */
    PrerequisiteMode nodeMode(UUID nodeId);

    /**
     * Prerrequisitos planos vigentes del nodo.
     * @param nodeId nodo
     * @return nodos que exige, en el orden guardado
     */
    List<UUID> nodeRequirements(UUID nodeId);

    /**
     * Cuáles de estos nodos siguen vigentes.
     * @param nodeIds hojas de un árbol
     * @return los vigentes
     */
    Set<UUID> activeNodes(Collection<UUID> nodeIds);

    /**
     * Modo AND u OR de los requisitos planos de la unidad.
     * @param sectionId unidad
     * @return el modo; AND si la unidad no existe o no tiene
     */
    PrerequisiteMode sectionMode(UUID sectionId);

    /**
     * Requisitos planos vigentes de la unidad.
     * @param sectionId unidad
     * @return unidades que exige, en el orden guardado
     */
    List<UUID> sectionRequirements(UUID sectionId);

    /**
     * Si una unidad exigida pesa en la regla: vigente y visible, y si es una
     * zona, también su unidad (T-58.2).
     * @param sectionId unidad exigida
     * @return false si está dada de baja u oculta
     */
    boolean countsAsRequirement(UUID sectionId);

    /**
     * Unidad que contiene a una subsección (T-58.2).
     * @param sectionId unidad consultada
     * @return el padre, o vacío si es raíz o no está vigente
     */
    Optional<UUID> parentOf(UUID sectionId);
}
