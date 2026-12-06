package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.UnlockRuleGroupEntity;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Grupos vigentes de las reglas de desbloqueo (HU-58 y HU-59).
 */
public interface UnlockRuleGroupRepository extends JpaRepository<UnlockRuleGroupEntity, UUID> {

    /**
     * Todos los grupos vigentes de la regla de un dueño, raíz e hijos.
     * @param ownerId nodo o sección dueño
     * @param ownerType tipo de dueño
     * @return los grupos, sin orden garantizado
     */
    List<UnlockRuleGroupEntity> findByOwnerIdAndOwnerType(UUID ownerId, RuleOwnerType ownerType);

    /**
     * Todos los grupos vigentes de las reglas de varios dueños en una consulta.
     * @param ownerIds nodos o secciones dueños
     * @param ownerType tipo de dueño
     * @return los grupos, sin orden garantizado
     */
    List<UnlockRuleGroupEntity> findByOwnerIdInAndOwnerType(Collection<UUID> ownerIds, RuleOwnerType ownerType);

    /**
     * Dueños de la cohorte con algún grupo que exige XP mínimo.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param ownerType tipo de dueño
     * @return los nodos o secciones con una regla de XP
     */
    @Query("SELECT DISTINCT g.ownerId FROM UnlockRuleGroupEntity g WHERE g.courseCohortId = :courseCohortId "
            + "AND g.ownerType = :ownerType AND g.minXp IS NOT NULL")
    List<UUID> findOwnerIdsWithMinXp(@Param("courseCohortId") UUID courseCohortId,
                                     @Param("ownerType") RuleOwnerType ownerType);
}
