package com.utn.tpi.roadmap.services.recovery;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Reintenta la recuperación de las secciones que quedaron sin decidir porque Courses no respondió la
 * política de IA. Solo toca las marcadas: no repone la recuperación de las demás secciones del curso.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
@Slf4j
public class RecoveryProvisionSweep {

    /** Secciones marcadas. */
    private final RecoveryProvisionPending pending;

    /** Decide la recuperación de una sección marcada. */
    private final RecoveryProvisioningService provisioning;

    /** Secciones que se reintentan por pasada. */
    private final int batchSize;

    /**
     * Crea el barrido.
     * @param pendingSections secciones marcadas
     * @param recoveryProvisioning servicio que decide la recuperación
     * @param sectionsPerPass secciones por pasada
     */
    public RecoveryProvisionSweep(RecoveryProvisionPending pendingSections,
                                  RecoveryProvisioningService recoveryProvisioning,
                                  @Value("${app.features.recovery-provision-sweep.batch-size:50}")
                                  int sectionsPerPass) {
        this.pending = pendingSections;
        this.provisioning = recoveryProvisioning;
        this.batchSize = Math.max(1, sectionsPerPass);
    }

    /** Una pasada. El {@code fixedDelay} espera a que termine la anterior. */
    @Scheduled(
            initialDelayString = "${app.features.recovery-provision-sweep.initial-delay:60000}",
            fixedDelayString = "${app.features.recovery-provision-sweep.delay:120000}")
    public void runScheduledSweep() {
        for (RecoveryProvisionPending.Entry entry : pending.oldest(batchSize)) {
            try {
                boolean decided = OrganizationContext.withOrganization(entry.organizationId(),
                        () -> provisioning.retryPending(entry.sectionId()));
                if (decided) {
                    log.info("Recuperación decidida en el reintento de la sección {}", entry.sectionId());
                }
            } catch (RuntimeException failure) {
                log.error("Recovery provision retry failed for section {}", entry.sectionId(), failure);
            }
        }
    }
}
