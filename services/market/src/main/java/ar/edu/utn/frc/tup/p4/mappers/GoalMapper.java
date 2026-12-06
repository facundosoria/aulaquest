package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.goals.GoalExternalBenefitDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalRewardItemDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * Mapper transforming {@link GoalEntity} persistence models to
 * {@link GoalResponseDto} view models for professor and catalog responses.
 */
@Component
@RequiredArgsConstructor
public class GoalMapper {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalMapper.class);

    /** JSON mapper used to deserialize stored reward item configurations. */
    private final ObjectMapper objectMapper;

    /**
     * Maps a list entry without exposing contribution details.
     *
     * @param goal source goal
     * @param progress whole confirmed progress percentage
     * @param remaining seconds until closing for an open goal
     * @return summary for either audience
     */
    public GoalSummaryDto toSummary(GoalEntity goal, int progress, long remaining) {
        return GoalSummaryDto.builder()
                .goalId(goal.getId())
                .title(goal.getTitle())
                .status(goal.getStatus())
                .benefitType(goal.getBenefitType())
                .rewardItem(toRewardItem(goal))
                .externalBenefit(toExternalBenefit(goal))
                .contributionMode(goal.getContributionMode())
                .targetAmount(goal.getTargetAmount())
                .confirmedAmount(goal.getConfirmedAmount())
                .progressPercent(progress)
                .contributorsCount(goal.getContributorsCount())
                .closesAt(goal.getClosesAt())
                .remainingSeconds(remaining)
                .build();
    }

    /**
     * Maps a {@link GoalEntity} to its corresponding {@link GoalResponseDto}.
     *
     * @param entity the goal entity to map, may be {@code null}
     * @return the response DTO, or {@code null} if entity is {@code null}
     */
    public GoalResponseDto toDto(GoalEntity entity) {
        if (entity == null) {
            return null;
        }

        GoalRewardItemDto rewardItem = toRewardItem(entity);
        GoalExternalBenefitDto externalBenefit = toExternalBenefit(entity);

        boolean hasContributions = entity.getCommittedAmount() != null
                && entity.getCommittedAmount().compareTo(BigDecimal.ZERO) > 0;

        return GoalResponseDto.builder()
                .goalId(entity.getId())
                .title(entity.getTitle())
                .description(entity.getDescription())
                .benefitType(entity.getBenefitType())
                .rewardItem(rewardItem)
                .externalBenefit(externalBenefit)
                .targetAmount(entity.getTargetAmount())
                .contributionMode(entity.getContributionMode())
                .minContribution(entity.getMinContribution())
                .maxPerStudent(entity.getMaxPerStudent())
                .fixedAmount(entity.getFixedAmount())
                .closesAt(entity.getClosesAt())
                .pendingClosesAt(entity.getPendingClosesAt())
                .onFailure(entity.getOnFailure())
                .status(entity.getStatus())
                .committedAmount(entity.getCommittedAmount())
                .confirmedAmount(entity.getConfirmedAmount())
                .contributorsCount(entity.getContributorsCount())
                .publishedAt(entity.getPublishedAt())
                .hasContributions(hasContributions)
                .build();
    }

    /**
     * Maps the reward item copy of an ITEM goal.
     *
     * @param entity the goal entity to read, never {@code null}
     * @return the reward item, or {@code null} when the goal is not an ITEM goal
     */
    public GoalRewardItemDto toRewardItem(GoalEntity entity) {
        if (entity.getBenefitType() != GoalBenefitType.ITEM) {
            return null;
        }
        return GoalRewardItemDto.builder()
                .sourceOfferId(entity.getSourceOfferId())
                .templateId(entity.getTemplateId())
                .itemType(entity.getItemType())
                .customName(entity.getItemName())
                .customDescription(entity.getItemDescription())
                .configuration(parseConfiguration(entity.getItemConfiguration(), entity.getId()))
                .iconShape(entity.getIconShape())
                .iconVariant(entity.getIconVariant())
                .build();
    }

    /**
     * Maps the external benefit of an EXTERNAL goal.
     *
     * @param entity the goal entity to read, never {@code null}
     * @return the external benefit, or {@code null} for a non EXTERNAL goal
     */
    public GoalExternalBenefitDto toExternalBenefit(GoalEntity entity) {
        if (entity.getBenefitType() != GoalBenefitType.EXTERNAL) {
            return null;
        }
        return GoalExternalBenefitDto.builder()
                .title(entity.getExternalBenefitTitle())
                .description(entity.getExternalBenefitDescription())
                .icon(entity.getExternalBenefitIcon())
                .build();
    }

    /**
     * Parses the JSON item configuration snapshot into an
     * {@link OfferConfigurationRequestDto}.
     *
     * @param json serialized configuration string
     * @param goalId goal identifier for diagnostics logging
     * @return deserialized configuration, or {@code null} if blank or invalid
     */
    private OfferConfigurationRequestDto parseConfiguration(String json, Long goalId) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, OfferConfigurationRequestDto.class);
        } catch (JsonProcessingException ex) {
            LOGGER.warn("Failed to parse stored item_configuration for goal id {}: {}", goalId, ex.getMessage());
            return null;
        }
    }
}
