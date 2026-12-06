package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.models.chests.ChestDrawResult;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.services.impl.ChestDrawFixtures.ScriptedSource;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

import static ar.edu.utn.frc.tup.p4.services.impl.ChestDrawFixtures.chest;
import static ar.edu.utn.frc.tup.p4.services.impl.ChestDrawFixtures.onePerRarity;
import static ar.edu.utn.frc.tup.p4.services.impl.ChestDrawFixtures.prize;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@DisplayName("ChestDrawer: rarity by weight, then a prize in equal parts (US-12004 T02)")
class ChestDrawerTest {

    @ParameterizedTest(name = "roll {0} draws {1}")
    @CsvSource({"0, COMMON", "59, COMMON", "60, RARE", "84, RARE", "85, EPIC", "96, EPIC", "97, LEGENDARY",
            "99, LEGENDARY"})
    void defaultWeights_should_drawTheRarityOfEachIntervalBorder(int roll, ChestRarity expected) {
        ScriptedSource source = ScriptedSource.rolls(roll, 0);

        ChestDrawResult result = new ChestDrawer(source).draw(chest(60, 25, 12, 3), onePerRarity());

        assertThat(result.rarity()).isEqualTo(expected);
        assertThat(result.prize().getRarity()).isEqualTo(expected);
        assertThat(source.bounds()).containsExactly(100, 1);
    }

    @ParameterizedTest(name = "roll {0} draws {1}")
    @CsvSource({"0, COMMON", "59, COMMON", "60, RARE", "84, RARE", "85, LEGENDARY", "87, LEGENDARY"})
    void rarityWithWeightAndNoPrizes_should_takeNoPartInTheDraw(int roll, ChestRarity expected) {
        ScriptedSource source = ScriptedSource.rolls(roll, 0);
        List<ChestRewardEntity> prizes = List.of(prize(1L, 0, ChestRarity.COMMON), prize(2L, 1, ChestRarity.RARE),
                prize(4L, 2, ChestRarity.LEGENDARY));

        ChestDrawResult result = new ChestDrawer(source).draw(chest(60, 25, 12, 3), prizes);

        assertThat(result.rarity()).isEqualTo(expected);
        assertThat(source.bounds()).containsExactly(88, 1);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 24})
    void rarityWithPrizesAndWeightZero_should_neverBeDrawn(int roll) {
        ScriptedSource source = ScriptedSource.rolls(roll, 0);
        List<ChestRewardEntity> prizes = List.of(prize(1L, 0, ChestRarity.COMMON), prize(2L, 1, ChestRarity.RARE));

        ChestDrawResult result = new ChestDrawer(source).draw(chest(0, 25, 12, 3), prizes);

        assertThat(result.rarity()).isEqualTo(ChestRarity.RARE);
        assertThat(source.bounds()).containsExactly(25, 1);
    }

    @Test
    void sourceAlwaysZero_should_drawTheFirstCommonPrize() {
        ChestDrawResult result = new ChestDrawer(new ScriptedSource(bound -> 0))
                .draw(chest(60, 25, 12, 3), onePerRarity());

        assertThat(result.prize().getId()).isEqualTo(1L);
    }

    @Test
    void sourceAlwaysBoundMinusOne_should_drawTheLastLegendaryPrize() {
        List<ChestRewardEntity> prizes = new ArrayList<>(onePerRarity());
        prizes.add(prize(5L, 4, ChestRarity.LEGENDARY));

        ChestDrawResult result = new ChestDrawer(new ScriptedSource(bound -> bound - 1))
                .draw(chest(60, 25, 12, 3), prizes);

        assertThat(result.prize().getId()).isEqualTo(5L);
    }

    @Test
    void prizeRoll_should_pickByIndexWithinTheRarity_inTheOrderReceived() {
        ScriptedSource source = ScriptedSource.rolls(10, 2);
        List<ChestRewardEntity> prizes = List.of(prize(1L, 0, ChestRarity.COMMON), prize(2L, 1, ChestRarity.RARE),
                prize(3L, 2, ChestRarity.COMMON), prize(4L, 4, ChestRarity.COMMON));

        ChestDrawResult result = new ChestDrawer(source).draw(chest(60, 25, 12, 3), prizes);

        assertThat(result.prize().getPosition()).isEqualTo(4);
        assertThat(source.bounds()).containsExactly(85, 3);
    }

    @Test
    void singlePrizeInTheRarity_should_rollWithBoundOne() {
        ScriptedSource source = ScriptedSource.rolls(70, 0);

        ChestDrawResult result = new ChestDrawer(source).draw(chest(60, 25, 12, 3), onePerRarity());

        assertThat(result.prize().getId()).isEqualTo(2L);
        assertThat(source.bounds()).containsExactly(100, 1);
    }

    @Test
    void result_should_carryWhatTheOrderStores_and_leaveTheInputUnchanged() {
        ChestEntity chest = chest(60, 25, 12, 3);
        List<ChestRewardEntity> prizes = onePerRarity();
        ChestRewardEntity epic = prizes.get(2);
        Object snapshot = epic.getItemSnapshot();

        ChestDrawResult result = new ChestDrawer(ScriptedSource.rolls(90, 0)).draw(chest, prizes);

        assertThat(result.prize()).isSameAs(epic);
        assertThat(result.rarity()).isEqualTo(ChestRarity.EPIC);
        assertThat(result.prize()).extracting(ChestRewardEntity::getId, ChestRewardEntity::getItemValue)
                .containsExactly(3L, 12);
        assertThat(epic.getItemSnapshot()).isSameAs(snapshot);
        assertThat(epic.getItemSnapshot().getItemName()).isEqualTo("Escudo 3");
        assertThat(chest).extracting(ChestEntity::getWeightCommon, ChestEntity::getWeightRare,
                ChestEntity::getWeightEpic, ChestEntity::getWeightLegendary).containsExactly(60, 25, 12, 3);
        assertThat(prizes).hasSize(4);
    }

    @Test
    void emptyList_should_throwNothingToDraw_withoutRolling() {
        assertNothingToDraw(chest(60, 25, 12, 3), List.of());
    }

    @Test
    void onlyRaritiesWithWeightZero_should_throwNothingToDraw_withoutRolling() {
        assertNothingToDraw(chest(0, 25, 12, 3), List.of(prize(1L, 0, ChestRarity.COMMON)));
    }

    @Test
    void deletedPrize_should_beRejected_withoutRolling() {
        ScriptedSource source = new ScriptedSource(bound -> 0);
        List<ChestRewardEntity> prizes = onePerRarity();
        prizes.get(1).setDeleted(Boolean.TRUE);

        assertThatThrownBy(() -> new ChestDrawer(source).draw(chest(60, 25, 12, 3), prizes))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("position 1");
        assertThat(source.bounds()).isEmpty();
    }

    @Test
    void prizeWithoutRarity_should_throwIllegalState_withoutRolling() {
        ScriptedSource source = new ScriptedSource(bound -> 0);
        List<ChestRewardEntity> prizes = onePerRarity();
        prizes.get(3).setRarity(null);

        assertThatThrownBy(() -> new ChestDrawer(source).draw(chest(60, 25, 12, 3), prizes))
                .isInstanceOf(IllegalStateException.class);
        assertThat(source.bounds()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0})
    void rarityRollOutOfRange_should_throwIllegalState(int offset) {
        ChestDrawer drawer = new ChestDrawer(new ScriptedSource(bound -> offset < 0 ? -1 : bound));

        assertThatThrownBy(() -> drawer.draw(chest(60, 25, 12, 3), onePerRarity()))
                .isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 1})
    void prizeRollOutOfRange_should_throwIllegalState(int prizeRoll) {
        ChestDrawer drawer = new ChestDrawer(ScriptedSource.rolls(0, prizeRoll));

        assertThatThrownBy(() -> drawer.draw(chest(60, 25, 12, 3), onePerRarity()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void drawWeightAboveOneRoll_should_throwIllegalState_withoutRolling() {
        ScriptedSource source = new ScriptedSource(bound -> 0);
        List<ChestRewardEntity> prizes = List.of(prize(1L, 0, ChestRarity.COMMON), prize(2L, 1, ChestRarity.RARE));

        assertThatThrownBy(() -> new ChestDrawer(source).draw(chest(1_500_000_000, 1_000_000_000, 0, 0), prizes))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("2500000000");
        assertThat(source.bounds()).isEmpty();
    }

    @Test
    void drawWeightOfExactlyOneRoll_should_draw() {
        ScriptedSource source = new ScriptedSource(bound -> bound - 1);
        List<ChestRewardEntity> prizes = List.of(prize(1L, 0, ChestRarity.COMMON), prize(2L, 1, ChestRarity.RARE));

        ChestDrawResult result = new ChestDrawer(source).draw(chest(Integer.MAX_VALUE - 5, 5, 0, 0), prizes);

        assertThat(result.rarity()).isEqualTo(ChestRarity.RARE);
        assertThat(source.bounds()).containsExactly(Integer.MAX_VALUE, 1);
    }

    @Test
    void draw_should_logTheChestRarityAndPrize_atDebug() {
        Logger logger = (Logger) LoggerFactory.getLogger(ChestDrawer.class);
        Level previous = logger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.DEBUG);
        try {
            new ChestDrawer(ScriptedSource.rolls(98, 0)).draw(chest(60, 25, 12, 3), onePerRarity());
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previous);
        }

        assertThat(appender.list).extracting(ILoggingEvent::getLevel, ILoggingEvent::getFormattedMessage)
                .containsExactly(tuple(Level.DEBUG, "Chest 7 drew rarity LEGENDARY and prize 4"));
    }

    private static void assertNothingToDraw(ChestEntity chest, List<ChestRewardEntity> prizes) {
        ScriptedSource source = new ScriptedSource(bound -> 0);

        assertThatThrownBy(() -> new ChestDrawer(source).draw(chest, prizes))
                .isInstanceOf(ChestInvalidParametersException.class)
                .satisfies(error -> assertThat(((ChestInvalidParametersException) error).getErrors())
                        .extracting(FieldErrorApi::getField, FieldErrorApi::getMessage)
                        .containsExactly(tuple(ChestRules.FIELD_WEIGHTS, ChestRules.MSG_NOTHING_TO_DRAW)));
        assertThat(source.bounds()).isEmpty();
    }
}
