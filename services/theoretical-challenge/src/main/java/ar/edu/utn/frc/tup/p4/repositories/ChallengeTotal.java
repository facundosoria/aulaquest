package ar.edu.utn.frc.tup.p4.repositories;

import java.util.UUID;

/**
 * Un conteo agrupado por desafio, armado por la base para el resumen de entregas.
 *
 * @param challengeId el desafio del contenido; null si el contenido no esta asociado a un desafio
 * @param total       cuantas hay de ese desafio
 */
public record ChallengeTotal(UUID challengeId, long total) {
}
