package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestStudentLimitDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestStudentPrizeDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestStudentViewDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.models.ChestCoinPrizeName;
import ar.edu.utn.frc.tup.p4.models.ChestXpPrizeName;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds the student's chest view (US-12003 T02 / Task #12013). Prizes come
 * from their frozen item copy, never from the source offer (DEC-032).
 */
@Component
@RequiredArgsConstructor
public class ChestStudentMapper {

    /** Store configuration with its effect summary. */
    private final OfferConfigurationMapper configurationMapper;

    /**
     * Builds the view of a chest.
     *
     * @param chest published chest
     * @param prizes non-deleted prizes in display order
     * @param probabilities probabilities aligned with {@code prizes}; dropped
     *                      when the chest hides them. A prize at 0.00 can
     *                      never be drawn and is left out, switch on or off
     * @param remainingInPeriod purchases left to the student in the period,
     *                          {@code null} when the chest has no limit
     * @return the student view
     */
    public ChestStudentViewDto toView(ChestEntity chest, List<ChestRewardEntity> prizes,
                                      List<BigDecimal> probabilities, Integer remainingInPeriod) {
        boolean shown = Boolean.TRUE.equals(chest.getShowProbabilities());
        List<ChestStudentPrizeDto> prizeDtos = new ArrayList<>(prizes.size());
        for (int index = 0; index < prizes.size(); index++) {
            BigDecimal probability = probabilities.get(index);
            if (probability.signum() > 0) {
                prizeDtos.add(toPrize(prizes.get(index), shown ? probability : null));
            }
        }
        ChestStudentLimitDto limit = chest.getMaxPerStudent() == null ? null
                : new ChestStudentLimitDto(chest.getMaxPerStudent(), chest.getLimitPeriod(), remainingInPeriod);
        return ChestStudentViewDto.builder()
                .chestId(chest.getId())
                .courseId(chest.getCourseId())
                .name(chest.getName())
                .description(chest.getDescription())
                .coinPrice(chest.getCoinPrice())
                .showProbabilities(shown)
                .purchaseLimit(limit)
                .iconShape(chest.getIconShape())
                .iconVariant(chest.getIconVariant())
                .prizes(prizeDtos)
                .build();
    }

    /**
     * Builds one prize of the view; a coins or XP prize has no item
     * configuration.
     *
     * @param prize stored prize
     * @param probability its probability in percent, or {@code null} when
     *                    hidden
     * @return the prize view
     */
    private ChestStudentPrizeDto toPrize(ChestRewardEntity prize, BigDecimal probability) {
        ChestStudentPrizeDto.ChestStudentPrizeDtoBuilder dto = ChestStudentPrizeDto.builder()
                .prizeId(prize.getId())
                .rewardKind(prize.getRewardKind())
                .rarity(prize.getRarity())
                .probability(probability)
                .coinAmount(prize.getCoinAmount())
                .xpAmount(prize.getXpAmount());
        if (prize.isCoins()) {
            return dto.name(ChestCoinPrizeName.of(prize.getCoinAmount())).build();
        }
        if (prize.isXp()) {
            return dto.name(ChestXpPrizeName.of(prize.getXpAmount())).build();
        }
        AuctionItemSnapshot copy = prize.getItemSnapshot();
        return dto
                .itemType(copy.getItemType())
                .name(copy.getItemName())
                .description(copy.getItemDescription())
                .configuration(configurationMapper.toDto(copy))
                .iconShape(copy.getIconShape())
                .iconVariant(copy.getIconVariant())
                .build();
    }
}
