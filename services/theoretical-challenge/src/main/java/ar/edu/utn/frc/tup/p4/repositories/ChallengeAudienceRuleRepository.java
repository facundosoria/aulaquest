package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ChallengeAudienceRuleEntity;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Etapa 1 de la audiencia: las reglas de cada desafio.
 */
public interface ChallengeAudienceRuleRepository extends NoDeleteRepository<ChallengeAudienceRuleEntity, UUID> {

    /**
     * Las reglas activas del desafio. Vacia significa que el desafio es para todos.
     *
     * @param challengeId el desafio del motor
     * @return las reglas que no estan dadas de baja
     */
    List<ChallengeAudienceRuleEntity> findByChallengeIdAndDeletedAtIsNull(UUID challengeId);

    /**
     * Las reglas activas de varios desafios en una sola consulta (elegibilidad en lote).
     *
     * @param challengeIds los desafios del motor
     * @return las reglas que no estan dadas de baja, de todos esos desafios
     */
    List<ChallengeAudienceRuleEntity> findByChallengeIdInAndDeletedAtIsNull(Collection<UUID> challengeIds);
}
