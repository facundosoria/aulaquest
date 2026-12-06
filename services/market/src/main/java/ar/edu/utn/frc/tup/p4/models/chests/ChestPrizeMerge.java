package ar.edu.utn.frc.tup.p4.models.chests;

import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Result of matching the requested prizes of a draft against its stored
 * prizes (US-12002 T05, DEC-032).
 *
 * @param kept one entry per requested prize: the stored prize that keeps its
 *             copy, or {@code null} where the offer has to be copied
 * @param toResolve request indexes whose offer has to be copied
 * @param removed stored prizes left without a match, already marked deleted
 */
public record ChestPrizeMerge(List<ChestRewardEntity> kept, List<Integer> toResolve,
                              List<ChestRewardEntity> removed) {

    /**
     * Freezes the lists; {@code kept} admits {@code null} entries.
     *
     * @param kept stored prizes aligned with the request
     * @param toResolve request indexes to copy
     * @param removed stored prizes to mark deleted
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public ChestPrizeMerge {
        kept = Collections.unmodifiableList(new ArrayList<>(kept));
        toResolve = List.copyOf(toResolve);
        removed = List.copyOf(removed);
    }
}
