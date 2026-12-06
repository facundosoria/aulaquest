package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.UnlockRuleOperandEntity;
import com.utn.tpi.roadmap.rules.RuleElementType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Operandos hoja vigentes de las reglas de desbloqueo (HU-58 y HU-59).
 */
public interface UnlockRuleOperandRepository extends JpaRepository<UnlockRuleOperandEntity, UUID> {

    /**
     * Operandos vigentes de varios grupos en una consulta.
     * @param groupIds grupos de una o más reglas
     * @return los operandos, sin orden garantizado
     */
    List<UnlockRuleOperandEntity> findByGroupIdIn(Collection<UUID> groupIds);

    /**
     * Indica si un nodo o sección sigue siendo hoja de alguna regla vigente.
     * @param elementId nodo o sección exigida
     * @param elementType tipo del elemento exigido
     * @return true si alguna regla lo exige
     */
    boolean existsByElementIdAndElementType(UUID elementId, RuleElementType elementType);
}
