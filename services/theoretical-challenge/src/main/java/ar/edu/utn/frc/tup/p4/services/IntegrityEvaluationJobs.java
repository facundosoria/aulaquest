package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.IntegrityEvaluationSettings;
import ar.edu.utn.frc.tup.p4.entities.IntegrityEvaluationJobEntity;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityEvaluationJobRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * ITG-03 / TRX-02: reintenta calculos fuera del commit; alertas y finalizacion son atomicas.
 *
 * <p>El estado de los reintentos vive en la tabla ({@code attempts}, {@code next_attempt_at}), no en
 * memoria: todas las replicas ven lo mismo y un reinicio no lo pierde.</p>
 */
@Service
@Slf4j
public class IntegrityEvaluationJobs {
    /** Cola persistida. */
    private final IntegrityEvaluationJobRepository jobs;
    /** Reglas humanas de integridad. */
    private final IntegrityFlagEvaluator evaluator;
    /** Organizaciones persistidas. */
    private final TenantJobOrganizations organizations;
    /** Tamano acotado del lote. */
    private final IntegrityEvaluationSettings settings;
    /** Reloj UTC. */
    private final Clock clock;
    /** Una transaccion por tarea, con rollback ante error tecnico. */
    private final TransactionTemplate transaction;
    /** Techo de la espera entre reintentos. */
    private static final Duration MAX_BACKOFF = Duration.ofHours(1);
    /** Duplicaciones a partir de las cuales la espera ya supera el techo con cualquier base razonable. */
    private static final int MAX_DOUBLINGS = 20;

    /**
     * Arma el barrido con una transaccion independiente por tarea.
     * @param repository cola
     * @param flagEvaluator calculo de alertas
     * @param tenants organizaciones
     * @param configuredSettings limite del lote
     * @param appClock reloj
     * @param manager administrador transaccional
     */
    public IntegrityEvaluationJobs(final IntegrityEvaluationJobRepository repository,
                                    final IntegrityFlagEvaluator flagEvaluator, final TenantJobOrganizations tenants,
                                    final IntegrityEvaluationSettings configuredSettings, final Clock appClock,
                                    final PlatformTransactionManager manager) {
        jobs = repository;
        evaluator = flagEvaluator;
        organizations = tenants;
        settings = configuredSettings;
        clock = appClock;
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Persiste el pendiente en la misma transaccion que la entrega, nunca en un callback del commit.
     * @param attemptId intento cerrado
     * @param evaluationId evaluacion
     * @param organizationId organizacion del contenido
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(final UUID attemptId, final UUID evaluationId, final UUID organizationId) {
        final IntegrityEvaluationJobEntity job = new IntegrityEvaluationJobEntity();
        job.setEvaluationId(evaluationId);
        job.setAttemptId(attemptId);
        job.setOrganizationId(organizationId);
        job.setCreatedAt(clock.instant());
        job.setNextAttemptAt(job.getCreatedAt());
        jobs.save(job);
    }

    /**
     * Procesa, por organizacion, un lote de las tareas a las que ya les toca. Una que falla registra
     * el intento y espera cada vez el doble antes de reintentarse; al agotar los intentos queda
     * pendiente para revision manual. Las tomadas por otra replica se saltean sin esperar.
     */
    public void runBatch() {
        final Instant now = clock.instant();
        for (final UUID organizationId : organizations.findAll()) {
            for (final UUID id : jobs.findDue(organizationId, now, settings.maxAttempts(),
                    PageRequest.of(0, settings.batchSize()))) {
                try {
                    transaction.executeWithoutResult(status -> process(id, organizationId));
                } catch (RuntimeException failure) {
                    recordFailure(id, organizationId, failure);
                }
            }
        }
    }

    private void process(final UUID id, final UUID organizationId) {
        jobs.lockJob(id, organizationId)
                .filter(job -> job.getCompletedAt() == null && job.getAttempts() < settings.maxAttempts())
                .ifPresent(job -> {
                    evaluator.evaluate(job.getAttemptId(), id);
                    job.setCompletedAt(clock.instant());
                });
    }

    /**
     * Anota el fallo en una transaccion propia: la del calculo ya se revirtio.
     * @param id evaluacion
     * @param organizationId organizacion
     * @param failure causa del fallo
     */
    private void recordFailure(final UUID id, final UUID organizationId, final RuntimeException failure) {
        try {
            final Integer attempts = transaction.execute(status -> jobs.findActive(id, organizationId).map(job -> {
                job.setAttempts(job.getAttempts() + 1);
                job.setNextAttemptAt(clock.instant().plus(backoff(job.getAttempts())));
                return job.getAttempts();
            }).orElse(0));
            if (attempts != null && attempts >= settings.maxAttempts()) {
                log.error("ITG-03: se agotaron los {} intentos del calculo de integridad; queda para revision manual "
                        + "| evaluationId={}", attempts, id, failure);
            } else if (attempts != null && attempts == 1) {
                log.error("ITG-03: fallo el calculo de integridad, se reintenta | evaluationId={}", id, failure);
            } else {
                log.warn("ITG-03: fallo otra vez el calculo de integridad | evaluationId={} intento={} causa={}",
                        id, attempts, failure.toString());
            }
        } catch (RuntimeException bookkeeping) {
            // Sin anotar el intento la tarea vuelve en la proxima vuelta: se pierde el conteo, no la tarea.
            log.error("ITG-03: no se pudo registrar el fallo del calculo de integridad | evaluationId={}", id, bookkeeping);
        }
    }

    /**
     * Espera antes del proximo intento: la base, duplicada por cada fallo anterior, hasta una hora.
     * @param attempts intentos fallidos, contando el ultimo
     * @return espera hasta el proximo intento
     */
    private Duration backoff(final int attempts) {
        final Duration delay = settings.retryBackoff().multipliedBy(1L << Math.min(attempts - 1, MAX_DOUBLINGS));
        return delay.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : delay;
    }
}
