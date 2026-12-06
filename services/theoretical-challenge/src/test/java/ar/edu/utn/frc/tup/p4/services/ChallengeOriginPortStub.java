package ar.edu.utn.frc.tup.p4.services;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Stub del Motor para los tests con contexto de Spring: el Motor confirma siempre lo que pidio el docente.
 *
 * <p>Las reglas del primer reclamo se prueban en {@code EngineChallengeClientTest}, contra respuestas reales del
 * Motor; los tests que solo necesitan componer no dependen de un Motor levantado.</p>
 */
@Component
@Profile("test")
public final class ChallengeOriginPortStub implements ChallengeOriginPort {

    @Override
    public UUID confirmFirstClaim(final UUID organizationId, final UUID challengeId, final String teacherId,
                                  final UUID requestedCohort) {
        return requestedCohort;
    }

    @Override
    public void requireDraft(final UUID organizationId, final UUID challengeId) {
        // El Motor de prueba siempre tiene el desafio en borrador.
    }
}
