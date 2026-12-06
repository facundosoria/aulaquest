package ar.edu.utn.frc.tup.p4.models.chests;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestWarningDto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Result of evaluating a chest (US-12002 CA4): the probability of each prize,
 * aligned with the evaluated prize list, and the warnings that never block.
 *
 * <p>The probabilities are rounded for display. The draw (US-12004) picks
 * with the exact fraction weight / sum of the weights of the rarities with
 * prizes / prizes of the rarity, never with these values: the 0.01 floor
 * shows a tiny prize above its real chance.</p>
 *
 * @param probabilities percentage of each prize, 2 decimals, in prize order
 * @param warnings warnings in contract order
 */
public record ChestEvaluation(List<BigDecimal> probabilities, List<ChestWarningDto> warnings) {

    /**
     * Copies both lists so the evaluation is immutable.
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public ChestEvaluation {
        probabilities = List.copyOf(probabilities);
        warnings = List.copyOf(warnings);
    }
}
