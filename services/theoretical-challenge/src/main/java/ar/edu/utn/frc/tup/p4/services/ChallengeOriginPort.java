package ar.edu.utn.frc.tup.p4.services;

import java.util.UUID;

/**
 * Confirma con el Motor ({@code engine-challenge-service}) quien puede componer el primer cuestionario de un
 * desafio teorico y en que curso queda.
 *
 * <p>El {@code challenge_id} lo crea el Motor, que guarda su organizacion, su autor y su curso. Sin esta consulta
 * el primer reclamo le creia al pedido del docente: cualquiera que conociera el UUID ataba el desafio a su curso.</p>
 */
public interface ChallengeOriginPort {

    /**
     * La cohorte a la que queda atado el primer contenido del desafio, segun el Motor.
     *
     * @param organizationId  la organizacion de quien compone, del contexto del gateway
     * @param challengeId     el desafio del Motor
     * @param teacherId       el profesor que compone
     * @param requestedCohort la cohorte que mando el front, o {@code null}
     * @return la cohorte del desafio en el Motor, o {@code null} si el desafio no tiene curso
     * @throws org.springframework.web.server.ResponseStatusException 404 si el Motor no lo conoce, es de otra
     *         organizacion o esta archivado, o si no tiene curso y quien compone no es su autor; 409 si se pidio
     *         otra cohorte; 503 si el Motor no responde o responde algo que no se puede usar
     */
    UUID confirmFirstClaim(UUID organizationId, UUID challengeId, String teacherId, UUID requestedCohort);

    /**
     * Exige que el desafio este en borrador en el Motor, para un pedido que viene de un agente.
     *
     * @param organizationId la organizacion de quien compone, del contexto del gateway
     * @param challengeId    el desafio del Motor
     * @throws org.springframework.web.server.ResponseStatusException 409 si el desafio no esta en DRAFT; 404 si el
     *         Motor no lo conoce, es de otra organizacion o esta archivado; 503 si el Motor no responde o responde
     *         algo que no se puede usar (nunca se asume DRAFT)
     */
    void requireDraft(UUID organizationId, UUID challengeId);
}
