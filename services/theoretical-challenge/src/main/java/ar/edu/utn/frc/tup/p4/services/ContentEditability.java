package ar.edu.utn.frc.tup.p4.services;

import java.util.Collection;
import java.util.UUID;

/**
 * Lo que la edicion del cuestionario necesita saber de sus intentos.
 *
 * <p>Editar no se bloquea por los intentos: crea una version nueva que reciben los intentos que se abran
 * despues, y los abiertos y entregados siguen con la suya. Lo que cambia es si el contenido anterior se da
 * de baja (solo sin intentos) y el aviso que ve el profesor.</p>
 */
public interface ContentEditability {

    /**
     * Si algun contenido del desafio ya tiene un intento, abierto o entregado.
     *
     * @param challengeId el desafio del motor
     * @return {@code true} si hay al menos un borrador o una entrega vigente
     */
    boolean hasAttempts(UUID challengeId);

    /**
     * HU112: whether the caller organization's active contents for a challenge have any attempts.
     * @param organizationId caller organization
     * @param challengeId engine challenge
     * @return whether the scoped contents have active attempts
     */
    boolean hasAttempts(UUID organizationId, UUID challengeId);

    /**
     * D23 (D-B): si alguno de los contenidos tiene un intento abierto o una entrega vigente.
     *
     * @param contentIds los contenidos, ya filtrados por organizacion y vigencia
     * @return {@code true} si hay al menos un borrador o una entrega vigente; {@code false} si no hay contenidos
     */
    boolean hasAttemptsIn(Collection<UUID> contentIds);

    /**
     * Cuantos intentos tiene el cuestionario del desafio, en todas sus versiones.
     *
     * @param challengeId el desafio del motor
     * @return los intentos abiertos y las entregas
     */
    AttemptCounts attempts(UUID challengeId);

    /**
     * HU112: attempt counts for a challenge's active contents in the caller organization.
     * @param organizationId caller organization
     * @param challengeId engine challenge
     * @return active and submitted attempts
     */
    AttemptCounts attempts(UUID organizationId, UUID challengeId);

    /**
     * Los intentos de un cuestionario, para avisarle al profesor que siguen con su version.
     *
     * @param open      los intentos que un alumno todavia esta respondiendo
     * @param submitted las entregas
     */
    record AttemptCounts(long open, long submitted) {
    }
}
