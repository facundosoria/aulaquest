package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.services.ChestDrawRandomSource;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.IntUnaryOperator;

/**
 * Chests, prizes and random sources shared by the chest draw tests
 * (US-12004 T02 / Task #12017).
 */
final class ChestDrawFixtures {

    private ChestDrawFixtures() {
    }

    static ChestEntity chest(int common, int rare, int epic, int legendary) {
        return ChestEntity.builder().id(7L).courseId("cohort-a").createdBy("professor-a").name("Cofre").coinPrice(100)
                .weightCommon(common).weightRare(rare).weightEpic(epic).weightLegendary(legendary).build();
    }

    static ChestRewardEntity prize(long id, int position, ChestRarity rarity) {
        return ChestRewardEntity.builder().id(id).chestId(7L).position(position).rarity(rarity)
                .sourceOfferId(100L + id).itemValue(10 + position)
                .itemSnapshot(AuctionItemSnapshot.builder().itemType(ItemType.SHIELD).itemName("Escudo " + id)
                        .charges(1).build())
                .build();
    }

    /** One prize per rarity, ids 1 to 4, in rarity order. */
    static List<ChestRewardEntity> onePerRarity() {
        return List.of(prize(1L, 0, ChestRarity.COMMON), prize(2L, 1, ChestRarity.RARE),
                prize(3L, 2, ChestRarity.EPIC), prize(4L, 3, ChestRarity.LEGENDARY));
    }

    /**
     * Source that answers with an operator over the bound and records every
     * bound it was asked for.
     */
    static final class ScriptedSource implements ChestDrawRandomSource {

        private final IntUnaryOperator answer;
        private final List<Integer> bounds = new ArrayList<>();

        ScriptedSource(IntUnaryOperator answer) {
            this.answer = answer;
        }

        /** Answers the given rolls in order, whatever the bound. */
        static ScriptedSource rolls(int... values) {
            Deque<Integer> queue = new ArrayDeque<>();
            for (int value : values) {
                queue.add(value);
            }
            return new ScriptedSource(bound -> queue.remove());
        }

        @Override
        public int nextInt(int bound) {
            bounds.add(bound);
            return answer.applyAsInt(bound);
        }

        List<Integer> bounds() {
            return bounds;
        }
    }
}
