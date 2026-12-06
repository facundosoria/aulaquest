package ar.edu.utn.frc.tup.p4.models.chests;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestWarningDto;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;

import java.util.List;

/**
 * Prizes copied from the course offers and the warnings found while copying
 * them (US-12002 T04). The management service adds these warnings before the
 * ones of the chest evaluation.
 *
 * @param prizes unsaved prizes, in request order
 * @param warnings warnings about the copied offers, in prize order
 */
public record ChestPrizeResolution(List<ChestRewardEntity> prizes, List<ChestWarningDto> warnings) {

    /**
     * Copies both lists so the resolution is immutable.
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public ChestPrizeResolution {
        prizes = List.copyOf(prizes);
        warnings = List.copyOf(warnings);
    }
}
