package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPurchaseLimitDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRarityWeightsDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestWarningDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.models.ChestCoinPrizeName;
import ar.edu.utn.frc.tup.p4.models.ChestXpPrizeName;
import ar.edu.utn.frc.tup.p4.models.chests.ChestEvaluation;
import ar.edu.utn.frc.tup.p4.services.impl.ChestRules;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Maps a chest, its non-deleted prizes and their evaluation to the
 * management response of the professor (US-12002 T05). The suggested rarity
 * is recomputed with the current chest price; warnings list first the ones of
 * the offer copy and then the ones of the evaluation.
 */
@Component
@RequiredArgsConstructor
public class ChestMapper {

    /** Rules that suggest the rarity of a prize. */
    private final ChestRules chestRules;

    /**
     * Builds the management response.
     *
     * @param chest saved chest
     * @param prizes non-deleted prizes, ordered by position
     * @param evaluation probabilities aligned with the prizes, and warnings
     * @param resolutionWarnings warnings of the offer copy, may be empty
     * @return the response
     */
    public ChestResponseDto toDto(ChestEntity chest, List<ChestRewardEntity> prizes, ChestEvaluation evaluation,
                                  List<ChestWarningDto> resolutionWarnings) {
        List<ChestPrizeResponseDto> prizeDtos = new ArrayList<>(prizes.size());
        for (int index = 0; index < prizes.size(); index++) {
            prizeDtos.add(toPrize(chest, prizes.get(index), evaluation.probabilities().get(index)));
        }
        List<ChestWarningDto> warnings = new ArrayList<>(resolutionWarnings);
        warnings.addAll(evaluation.warnings());
        ChestPurchaseLimitDto limit = chest.getMaxPerStudent() == null ? null
                : new ChestPurchaseLimitDto(chest.getMaxPerStudent(), chest.getLimitPeriod());
        return ChestResponseDto.builder()
                .chestId(chest.getId())
                .courseId(chest.getCourseId())
                .name(chest.getName())
                .description(chest.getDescription())
                .coinPrice(chest.getCoinPrice())
                .status(chest.getStatus())
                .showProbabilities(chest.getShowProbabilities())
                .rarityWeights(new ChestRarityWeightsDto(chest.getWeightCommon(), chest.getWeightRare(),
                        chest.getWeightEpic(), chest.getWeightLegendary()))
                .purchaseLimit(limit)
                .iconShape(chest.getIconShape())
                .iconVariant(chest.getIconVariant())
                .prizes(prizeDtos)
                .warnings(warnings)
                .createdAt(chest.getCreatedAt())
                .updatedAt(chest.getUpdatedAt())
                .version(chest.getVersion())
                .build();
    }

    /**
     * Builds one prize of the response; a coins or XP prize has no item
     * fields, and an XP prize has no value nor suggested rarity (DEC-031).
     *
     * @param chest chest that holds the prize
     * @param prize stored prize
     * @param probability probability of the prize, in percent
     * @return the prize response
     */
    private ChestPrizeResponseDto toPrize(ChestEntity chest, ChestRewardEntity prize, BigDecimal probability) {
        ChestPrizeResponseDto.ChestPrizeResponseDtoBuilder dto = ChestPrizeResponseDto.builder()
                .prizeId(prize.getId())
                .rewardKind(prize.getRewardKind())
                .position(prize.getPosition())
                .rarity(prize.getRarity())
                .suggestedRarity(prize.getItemValue() == null ? null
                        : chestRules.suggestRarity(prize.getItemValue(), chest.getCoinPrice()))
                .probability(probability)
                .sourceOfferId(prize.getSourceOfferId())
                .itemValue(prize.getItemValue())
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
                .charges(copy.getCharges())
                .applicableChallenges(copy.getApplicableChallenges())
                .usableInExams(copy.getUsableInExams())
                .multiplier(copy.getMultiplier())
                .boostMode(copy.getBoostMode())
                .durationMinutes(copy.getDurationMinutes())
                .attempts(copy.getAttempts())
                .consumptionRule(copy.getConsumptionRule())
                .livesGranted(copy.getLivesGranted())
                .creditsQuantity(copy.getCreditsQuantity())
                .iconShape(copy.getIconShape())
                .iconVariant(copy.getIconVariant())
                .build();
    }
}
