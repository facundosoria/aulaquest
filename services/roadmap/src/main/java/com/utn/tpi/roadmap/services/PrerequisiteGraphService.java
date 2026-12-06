package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Único lugar que decide si una arista de prerrequisito cierra un ciclo (P-01).
 * Lo usan el alta de una arista (HU-01, T-01.3) y el guardado de las reglas de
 * un nodo (HU-13, T-13.1): ninguno debe recorrer el grafo por su cuenta.
 * Una arista {@code nodo -> prerrequisito} cierra un ciclo si el prerrequisito
 * ya exige, directa o indirectamente, al nodo; el autociclo es el caso más corto.
 * Las aristas dadas de baja no cuentan.
 */
@Service
@RequiredArgsConstructor
public class PrerequisiteGraphService {

    /** Grafo mezclado de nodos y secciones: la única decisión de ciclos. */
    private final DependencyGraphService dependencies;

    /**
     * Indica si hacer que el nodo exija el prerrequisito cerraría un ciclo.
     * @param nodeId nodo que pasaría a exigir el prerrequisito
     * @param prerequisiteNodeId nodo que pasaría a ser su prerrequisito
     * @return true si la arista cierra un ciclo, incluido el autociclo
     */
    @Transactional(readOnly = true)
    public boolean closesCycle(UUID nodeId, UUID prerequisiteNodeId) {
        return dependencies.closesCycle(nodeId, prerequisiteNodeId);
    }

    /**
     * Rechaza la lista de prerrequisitos si alguno cierra un ciclo.
     * Sirve tanto para una arista sola como para reemplazar todas las de un nodo:
     * las aristas actuales del propio nodo no producen falsos positivos.
     * @param nodeId nodo que exigiría los prerrequisitos
     * @param prerequisiteNodeIds prerrequisitos propuestos
     * @throws ApiException con 409 si alguna arista cierra un ciclo
     */
    @Transactional(readOnly = true)
    public void assertNoCycle(UUID nodeId, Collection<UUID> prerequisiteNodeIds) {
        prerequisiteNodeIds.stream()
                .filter(prerequisiteNodeId -> closesCycle(nodeId, prerequisiteNodeId))
                .findFirst()
                .ifPresent(prerequisiteNodeId -> {
                    throw new ApiException(HttpStatus.CONFLICT, "node.prerequisite-cycle",
                            nodeId, prerequisiteNodeId);
                });
    }

    /**
     * Cierre transitivo de los prerrequisitos de una lista: cada raíz y todos
     * los prerrequisitos que exige, directa o indirectamente. Lo usa la regla
     * (c) para validar el alcance de visibilidad de toda la cadena, no solo de
     * las aristas directas. Las aristas dadas de baja no cuentan.
     * @param roots prerrequisitos de partida
     * @return las raíces y su cierre transitivo, sin repetir
     */
    @Transactional(readOnly = true)
    public Set<UUID> transitivePrerequisites(Collection<UUID> roots) {
        return dependencies.transitiveNodePrerequisites(new HashSet<>(roots));
    }
}
