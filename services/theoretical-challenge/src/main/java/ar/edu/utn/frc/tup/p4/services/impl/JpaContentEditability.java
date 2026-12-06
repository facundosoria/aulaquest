package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.services.ContentEditability;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Lee de la base los intentos del cuestionario de un desafio.
 *
 * <p>Mira todas las composiciones vigentes del desafio y no solo la ultima: una recomposicion (HU64)
 * deja vigentes las anteriores, y sus entregas tampoco se pueden dejar huerfanas. Las dadas de baja
 * no hace falta mirarlas: la edicion da de baja el contenido anterior solo cuando no tiene intentos
 * (con intentos lo deja vivo para ellos), y los borradores y las entregas nunca se dan de baja.</p>
 */
@Service
@RequiredArgsConstructor
public class JpaContentEditability implements ContentEditability {

    /** Los borradores: la apertura de un intento crea el suyo (HU65). */
    private final DraftAttemptRepository drafts;

    /** Las entregas. */
    private final EvaluationRepository evaluations;

    /** De donde salen las composiciones del desafio. */
    private final ContentRepository contents;

    /**
     * Si algun contenido del desafio ya tiene un intento, abierto o entregado.
     *
     * @param challengeId el desafio del motor
     * @return {@code true} si hay al menos un borrador o una entrega vigente
     */
    @Override
    @Transactional(readOnly = true)
    public boolean hasAttempts(final UUID challengeId) {
        final List<UUID> contentIds = contents.findActiveIdsByChallengeId(challengeId);
        if (contentIds.isEmpty()) {
            return false;
        }
        return drafts.existsByContentIdInAndDeletedAtIsNull(contentIds)
                || evaluations.existsByContentIdInAndDeletedAtIsNull(contentIds);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public boolean hasAttempts(final UUID organizationId, final UUID challengeId) {
        return hasAttemptsIn(contents.findActiveIdsByChallengeIdAndOrganizationId(challengeId, organizationId));
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public boolean hasAttemptsIn(final Collection<UUID> contentIds) {
        return !contentIds.isEmpty() && (drafts.existsByContentIdInAndDeletedAtIsNull(contentIds)
                || evaluations.existsByContentIdInAndDeletedAtIsNull(contentIds));
    }

    /**
     * Cuantos intentos tiene el cuestionario del desafio, en todas sus versiones vigentes.
     *
     * @param challengeId el desafio del motor
     * @return los intentos abiertos y las entregas
     */
    @Override
    @Transactional(readOnly = true)
    public AttemptCounts attempts(final UUID challengeId) {
        final List<UUID> contentIds = contents.findActiveIdsByChallengeId(challengeId);
        if (contentIds.isEmpty()) {
            return new AttemptCounts(0, 0);
        }
        return new AttemptCounts(drafts.countByContentIdInAndClosedFalseAndDeletedAtIsNull(contentIds),
                evaluations.countByContentIdInAndDeletedAtIsNull(contentIds));
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public AttemptCounts attempts(final UUID organizationId, final UUID challengeId) {
        final List<UUID> contentIds = contents.findActiveIdsByChallengeIdAndOrganizationId(challengeId, organizationId);
        if (contentIds.isEmpty()) {
            return new AttemptCounts(0, 0);
        }
        return new AttemptCounts(drafts.countByContentIdInAndClosedFalseAndDeletedAtIsNull(contentIds),
                evaluations.countByContentIdInAndDeletedAtIsNull(contentIds));
    }
}
