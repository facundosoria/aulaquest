package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeRequestDto;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.models.chests.ChestPrizeMerge;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Matches the requested prizes of a draft against its stored prizes so that
 * unchanged prizes keep their frozen copy of the offer (US-12002 T05,
 * DEC-032). Each requested prize takes the first unused stored prize of the
 * same offer, whatever its position; the stored copy and value are kept and
 * only the position and the requested rarity change.
 *
 * <p>A coins or XP prize has no offer nor copy to keep (DEC-035 H6): the
 * stored ones are always marked deleted and the requested ones always built
 * again. Only item prizes are matched by offer.</p>
 */
@Component
@NoArgsConstructor
public class ChestPrizeMerger {

    /**
     * Matches the requested prizes against the stored ones.
     *
     * @param requested complete list of requested prizes, in order
     * @param stored non-deleted stored prizes, ordered by position and id
     * @return kept prizes aligned with the request, indexes to copy and
     *         stored prizes marked deleted
     */
    public ChestPrizeMerge merge(List<ChestPrizeRequestDto> requested, List<ChestRewardEntity> stored) {
        Map<Long, Deque<ChestRewardEntity>> byOffer = stored.stream().filter(ChestPrizeMerger::isItem)
                .collect(Collectors.groupingBy(ChestRewardEntity::getSourceOfferId, HashMap::new,
                        Collectors.toCollection(ArrayDeque::new)));
        List<ChestRewardEntity> kept = new ArrayList<>(requested.size());
        List<Integer> toResolve = new ArrayList<>();
        for (int index = 0; index < requested.size(); index++) {
            ChestPrizeRequestDto prize = requested.get(index);
            Deque<ChestRewardEntity> candidates = prize.rewardKind() != ChestRewardKind.ITEM ? null
                    : byOffer.get(prize.sourceOfferId());
            ChestRewardEntity match = candidates == null ? null : candidates.poll();
            if (match == null) {
                toResolve.add(index);
            } else {
                match.setPosition(index);
                match.setRarity(prize.rarity());
            }
            kept.add(match);
        }
        List<ChestRewardEntity> removed = new ArrayList<>();
        for (ChestRewardEntity prize : stored) {
            if (!isItem(prize) || byOffer.get(prize.getSourceOfferId()).remove(prize)) {
                prize.setDeleted(Boolean.TRUE);
                removed.add(prize);
            }
        }
        return new ChestPrizeMerge(kept, toResolve, removed);
    }

    /**
     * Tells whether a stored prize is an item, the only kind with a source
     * offer to match.
     *
     * @param prize stored prize
     * @return {@code true} for an {@link ChestRewardKind#ITEM} prize
     */
    private static boolean isItem(ChestRewardEntity prize) {
        return prize.getRewardKind() == ChestRewardKind.ITEM;
    }
}
