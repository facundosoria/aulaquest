package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.RecalculationSettings;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.RecalculationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** HU53, CI-70/CI-71: lotes acotados; cada fase confirma su propia transaccion por evaluacion. */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.recalculation.enabled", havingValue = "true")
public class RecalculationWorker {

    /** Cola durable: un reinicio no pierde el punto de trabajo. */
    private final EvaluationRevisionRepository preparations;
    /** Transacciones por evaluacion, fuera del bean del scheduler. */
    private final RecalculationProcessor processor;
    /** Limite configurable. */
    private final RecalculationSettings settings;

    /** Estado resumido del pedido, reconstruible desde los trabajos. */
    private final RecalculationRepository recalculations;

    /** The organizations whose durable work is processed separately. */
    private final TenantJobOrganizations organizations;

    /** Evita que un primer lote con datos rotos oculte indefinidamente el resto de la cola. */
    private final Map<UUID, Integer> nextPageByOrganization = new HashMap<>();

    /** Reanuda preparaciones antes de aplicar; una falla no revierte el resto del lote. */
    @Scheduled(fixedDelayString = "${app.recalculation.fixed-delay:PT1S}")
    public void runBatch() {
        final List<UUID> organizationIds = organizations.findAll();
        final Set<UUID> activeOrganizations = new HashSet<>(organizationIds);
        nextPageByOrganization.keySet().retainAll(activeOrganizations);
        for (final UUID organizationId : organizationIds) {
            final int nextPage = nextPageByOrganization.getOrDefault(organizationId, 0);
            final List<UUID> pending = preparations.findPending(organizationId,
                    PageRequest.of(nextPage, settings.batchSize()));
            if (pending.isEmpty()) {
                nextPageByOrganization.put(organizationId, 0);
                continue;
            }
            boolean failed = false;
            for (final UUID id : pending) {
                try {
                    // Two REQUIRES_NEW proxy calls persist PREPARING, then confirm the revision.
                    processor.process(id);
                    processor.process(id);
                } catch (RuntimeException failure) {
                    failed = true;
                    log.error("HU53: trabajo {} pendiente para reintento", id, failure);
                }
            }
            nextPageByOrganization.put(organizationId, failed ? nextPage + 1 : 0);
        }
        recalculations.refreshProgress();
    }
}
