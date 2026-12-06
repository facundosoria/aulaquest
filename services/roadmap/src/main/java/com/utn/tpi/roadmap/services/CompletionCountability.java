package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;

/** Reglas compartidas para los totales de avance y la completitud de unidad. */
final class CompletionCountability {

    private CompletionCountability() {
    }

    /**
     * Una recuperación es una vía de regreso cuando faltan vidas, no una
     * meta académica obligatoria.
     * @param node nodo del roadmap
     * @return si el nodo es un requisito para completar su unidad
     */
    static boolean isUnitCompletionRequirement(NodeEntity node) {
        return node.isMandatory() && node.getLivesPolicy() != LivesPolicy.RECOVERY;
    }

    // Progreso y salud usan esta misma regla, para mostrar el mismo total.
    /**
     * START/END no cuentan; una recuperación, solo con recuperación pendiente.
     * @param node nodo del roadmap
     * @param recoveryPending si la inscripción necesita hoy una recuperación
     * @return si el nodo integra el avance visible del alumno
     */
    static boolean isCountable(NodeEntity node, boolean recoveryPending) {
        return !node.getType().isBoundary()
                && (node.getLivesPolicy() != LivesPolicy.RECOVERY || recoveryPending);
    }
}
