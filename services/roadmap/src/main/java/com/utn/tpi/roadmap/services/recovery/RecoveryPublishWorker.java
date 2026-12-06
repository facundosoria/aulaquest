package com.utn.tpi.roadmap.services.recovery;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;

/**
 * Reintenta las publicaciones de recuperación que quedaron pendientes por una
 * caída del Motor. La generación con IA no se reintenta acá: depende de la
 * sesión del docente y la maneja el front.
 */
@Slf4j
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidCatchingGenericException"})
public class RecoveryPublishWorker {

    /** Acciones y estados del job. */
    private final RecoveryGenerationJobService jobs;

    /** Organizaciones con publicaciones pendientes. */
    private final RecoveryOrganizations organizations;

    /** Parámetros. */
    private final RecoveryProperties properties;

    /** Reloj. */
    private final Clock clock;

    /**
     * Crea el worker.
     * @param jobService acciones del job
     * @param pendingOrganizations organizaciones con trabajo
     * @param recoveryProperties parámetros
     * @param applicationClock reloj de la aplicación
     */
    public RecoveryPublishWorker(RecoveryGenerationJobService jobService,
                                 RecoveryOrganizations pendingOrganizations,
                                 RecoveryProperties recoveryProperties,
                                 Clock applicationClock) {
        this.jobs = jobService;
        this.organizations = pendingOrganizations;
        this.properties = recoveryProperties;
        this.clock = applicationClock;
    }

    /** Despacha las publicaciones vencidas de cada organización. */
    @Scheduled(fixedDelayString = "${app.recovery.poll-ms:15000}",
            initialDelayString = "${app.recovery.initial-delay-ms:10000}")
    public void dispatch() {
        if (!properties.enabled()) {
            return;
        }
        for (UUID organizationId : organizations.withPendingPublishes(clock.instant())) {
            try {
                OrganizationContext.withOrganization(organizationId, jobs::retryPending);
            } catch (RuntimeException failure) {
                log.warn("No se pudo reintentar la recuperación de {}: {}", organizationId,
                        failure.getMessage());
            }
        }
    }
}
