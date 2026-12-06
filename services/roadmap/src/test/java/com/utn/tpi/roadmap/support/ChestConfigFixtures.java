package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.entities.ChestConfigEntity;

import java.time.Instant;
import java.util.UUID;

/**
 * Configuración del cofre para los tests. Sin una fila guardada el cofre está
 * apagado, así que todo escenario que juegue tiene que prenderlo primero, como
 * lo haría el profesor.
 */
public final class ChestConfigFixtures {

    /** Momento fijo de la última edición, para que el dato no dependa del reloj. */
    private static final Instant UPDATED_AT = Instant.parse("2026-11-01T12:00:00Z");

    private ChestConfigFixtures() {
    }

    /**
     * Cofre prendido con los valores que propone la pantalla del profesor.
     * @param organizationId organización de la cohorte
     * @param courseCohortId cohorte
     * @return la configuración, lista para guardar
     */
    public static ChestConfigEntity enabledConfig(UUID organizationId, UUID courseCohortId) {
        return ChestConfigEntity.builder()
                .organizationId(organizationId)
                .courseCohortId(courseCohortId)
                .enabled(true)
                .rewardCoins(ChestConfigEntity.DEFAULT_REWARD_COINS)
                .cooldownHours(ChestConfigEntity.DEFAULT_COOLDOWN_HOURS)
                .jitterPercent(ChestConfigEntity.DEFAULT_JITTER_PERCENT)
                .updatedAt(UPDATED_AT)
                .build();
    }

    /**
     * Cofre prendido en la organización de los tests.
     * @param courseCohortId cohorte
     * @return la configuración, lista para guardar
     */
    public static ChestConfigEntity enabledConfig(UUID courseCohortId) {
        return enabledConfig(TestOrganization.ID, courseCohortId);
    }
}
