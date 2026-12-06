package com.utn.tpi.roadmap.services.chest;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Reintenta los premios sin confirmar: un timeout, una caída de Accounting o el scope
 * todavía sin habilitar no deben hacer perder monedas ya ganadas. Una fila solo sale de
 * acá con la confirmación o un rechazo definitivo de Accounting.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
@Slf4j
public class ChestRewardRetryJob {

    /** Transacciones del intento. */
    private final ChestAttemptStore store;

    /** Crédito del premio. */
    private final ChestRewardSettlement settlement;

    /** Monto y reintentos. */
    private final ChestGameProperties properties;

    /** Enumerates organizations without opening an unscoped Hibernate session. */
    private final JdbcTemplate jdbc;

    /** Reloj de la plataforma. */
    private final Clock clock;

    /**
     * Crea el job.
     * @param attemptStore transacciones del intento
     * @param rewardSettlement crédito del premio
     * @param gameProperties configuración de los reintentos
     * @param organizationJdbc lectura de las organizaciones con premios pendientes
     * @param platformClock reloj de la plataforma
     */
    public ChestRewardRetryJob(ChestAttemptStore attemptStore, ChestRewardSettlement rewardSettlement,
                               ChestGameProperties gameProperties, JdbcTemplate organizationJdbc,
                               Clock platformClock) {
        this.store = attemptStore;
        this.settlement = rewardSettlement;
        this.properties = gameProperties;
        this.jdbc = organizationJdbc;
        this.clock = platformClock;
    }

    /** Recorre cada organización con su propio contexto: el job no tiene un pedido detrás. */
    @Scheduled(scheduler = ChestGameSchedulingConfig.SCHEDULER,
            initialDelayString = "${app.features.chest-game.retry.initial-delay:60000}",
            fixedDelayString = "${app.features.chest-game.retry.delay:60000}")
    public void retryPending() {
        for (UUID organizationId : organizationsWithPendingRewards()) {
            try {
                OrganizationContext.withOrganization(organizationId, this::retryCurrentOrganization);
            } catch (RuntimeException exception) {
                log.error("Chest reward retry failed for organization {}", organizationId, exception);
            }
        }
    }

    private void retryCurrentOrganization() {
        Instant cutoff = Instant.now(clock).minus(properties.retry().minAge());
        store.pending(cutoff, properties.retry().batchSize()).forEach(settlement::settle);
    }

    private List<UUID> organizationsWithPendingRewards() {
        return jdbc.query("SELECT DISTINCT organization_id FROM chest_attempt "
                        + "WHERE reward_status = 'PENDING' AND deleted_at IS NULL ORDER BY organization_id",
                (resultSet, rowNumber) -> UUID.fromString(resultSet.getString(1)));
    }
}
