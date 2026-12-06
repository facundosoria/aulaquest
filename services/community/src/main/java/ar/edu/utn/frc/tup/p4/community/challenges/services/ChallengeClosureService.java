package ar.edu.utn.frc.tup.p4.community.challenges.services;

import ar.edu.utn.frc.tup.p4.community.challenges.repositories.ChallengeClosureJpaRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Servicio encargado de gestionar los cierres de desafíos.
 */
@Service
@Transactional
@SuppressWarnings("PMD.CommentSize")
public class ChallengeClosureService {

    /** Logger del servicio. */
    private static final Logger LOG = LoggerFactory.getLogger(ChallengeClosureService.class);

    /** Repositorio JPA de cierres de desafíos. */
    private final ChallengeClosureJpaRepository repository;

    /** Repositorio de deduplicación de eventos procesados. */
    private final ProcessedEventRepository processedEventRepository;

    /** Liberación de resoluciones, cuya caché se invalida cuando un cierre cambia sus intentos abiertos. */
    private final ChallengeReleaseService releaseService;

    /**
     * Constructor con inyección de dependencias.
     *
     * @param pRepository repositorio de cierres JPA
     * @param pProcessedEventRepository repositorio de deduplicación
     * @param pReleaseService servicio de liberación de resoluciones
     */
    public ChallengeClosureService(
            final ChallengeClosureJpaRepository pRepository,
            final ProcessedEventRepository pProcessedEventRepository,
            final ChallengeReleaseService pReleaseService) {
        this.repository = pRepository;
        this.processedEventRepository = pProcessedEventRepository;
        this.releaseService = pReleaseService;
    }

    /**
     * Procesa un cierre de desafío marcando el evento como procesado e insertando el cierre
     * de forma atómica en la misma transacción.
     *
     * @param eventId identificador del evento para deduplicación
     * @param topic tópico de origen
     * @param closure datos de cierre, incluida la organización propietaria de la cohorte
     * @return true si se procesó un nuevo evento, false si ya había sido procesado
     */
    public boolean processClosure(
            final UUID eventId,
            final String topic,
            final ChallengeClosureCommand closure) {
        final boolean newlyMarked = processedEventRepository.markProcessed(
                eventId, topic, closure.organizationId());
        if (!newlyMarked) {
            LOG.info("Ignoring duplicate event_id={} on {}", eventId, topic);
            return false;
        }

        final int inserted = repository.insertIfAbsent(
                closure.userId(), closure.challengeId(), closure.cohortId(), closure.organizationId(),
                closure.closedAt(), closure.sourceEventType());
        if (inserted > 0) {
            LOG.info("Challenge closure recorded: user={}, challenge={}, cohort={}, type={}, closedAt={}",
                    closure.userId(), closure.challengeId(), closure.cohortId(),
                    closure.sourceEventType(), closure.closedAt());
        } else {
            LOG.info("Challenge closure already exists, ignored conflict: user={}, challenge={}, cohort={}",
                    closure.userId(), closure.challengeId(), closure.cohortId());
        }
        releaseService.invalidateEvaluation(closure.cohortId(), closure.challengeId());
        return true;
    }

    /**
     * Invalida la caché de evaluación de liberación del par (cohorte, desafío) sin registrar un
     * cierre en {@code challenge_closures}. Se usa para expiraciones y abortos: cambian los
     * intentos abiertos del desafío en el Engine, pero no habilitan publicar.
     *
     * @param cohortId identificador de la cohorte
     * @param challengeId identificador del desafío
     */
    public void invalidateEvaluation(final UUID cohortId, final UUID challengeId) {
        releaseService.invalidateEvaluation(cohortId, challengeId);
    }
}
