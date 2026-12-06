package ar.edu.utn.frc.tup.p4.dtos.audience;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Etapa 1 de la audiencia: la elegibilidad de cada desafio pedido en lote, en el mismo orden (sin repetidos).
 *
 * @param items una entrada por desafio pedido, con su {@link ChallengeEligibilityItem}
 */
@Schema(description = "Elegibilidad del alumno en cada desafio pedido")
public record ChallengeEligibilityBatchResponse(List<ChallengeEligibilityItem> items) {
}
