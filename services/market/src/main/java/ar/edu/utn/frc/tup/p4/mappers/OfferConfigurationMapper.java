package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.storefront.OfferConfigurationDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.BoostEligibility;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;


/**
 * Mapper for building OfferConfigurationDto with formatted summaries.
 */
@Component
@NoArgsConstructor
public class OfferConfigurationMapper {


    /**
     * Maps an entity to its configuration DTO including formatted effect summary.
     *
     * @param entity the catalog offer entity
     * @return configuration DTO
     */
    public OfferConfigurationDto toDto(CourseCatalogOfferEntity entity) {
        if (entity == null) {
            return null;
        }

        ItemType itemType = entity.getItemType();
        return withSummary(itemType, OfferConfigurationDto.builder()
                .charges(entity.getCharges())
                .applicableChallenges(entity.getApplicableChallenges())
                .usableInExams(usableInExamsOf(itemType, entity.isUsableInExams()))
                .multiplier(entity.getMultiplier())
                .boostMode(entity.getBoostMode())
                .durationMinutes(entity.getDurationMinutes())
                .attempts(entity.getAttempts())
                .consumptionRule(entity.getConsumptionRule())
                .livesGranted(entity.getLivesGranted())
                .creditsQuantity(entity.getCreditsQuantity())
                .build());
    }

    /**
     * Maps the frozen item copy of a chest prize to its configuration DTO,
     * with the same effect summary the store shows for an offer with those
     * values (US-12003 T02).
     *
     * @param item the copied item
     * @return configuration DTO, {@code null} without a copy
     */
    public OfferConfigurationDto toDto(AuctionItemSnapshot item) {
        if (item == null) {
            return null;
        }

        ItemType itemType = item.getItemType();
        return withSummary(itemType, OfferConfigurationDto.builder()
                .charges(item.getCharges())
                .applicableChallenges(item.getApplicableChallenges())
                .usableInExams(usableInExamsOf(itemType, item.getUsableInExams()))
                .multiplier(item.getMultiplier())
                .boostMode(item.getBoostMode())
                .durationMinutes(item.getDurationMinutes())
                .attempts(item.getAttempts())
                .consumptionRule(item.getConsumptionRule())
                .livesGranted(item.getLivesGranted())
                .creditsQuantity(item.getCreditsQuantity())
                .build());
    }

    /**
     * Exam eligibility shown for an item, as stored: only shields and boosts
     * carry one.
     *
     * @param itemType type of the item
     * @param stored stored flag, maybe {@code null}
     * @return the stored flag, {@code null} for the other item types
     */
    private static Boolean usableInExamsOf(ItemType itemType, Boolean stored) {
        boolean carriesFlag = itemType == ItemType.SHIELD
                || itemType == ItemType.BOOST_XP || itemType == ItemType.BOOST_COINS;
        return carriesFlag ? stored : null;
    }

    /**
     * Adds the effect summary to a configuration.
     *
     * @param itemType type of the item
     * @param configuration configuration without summary
     * @return the same configuration with its summary
     */
    private OfferConfigurationDto withSummary(ItemType itemType, OfferConfigurationDto configuration) {
        configuration.setEffectSummary(OfferEffectSummary.format(itemType, configuration));
        return configuration;
    }

    /**
     * Copies the type-owned columns from a validated request configuration onto the
     * entity, using {@code entity.getItemType()} to decide which columns that type
     * owns (D2 map). Fields irrelevant to the type are simply never copied, so a
     * stray value for a foreign type is dropped rather than persisted.
     *
     * @param entity target entity, already carrying its {@code itemType}
     * @param configuration validated request configuration to copy from
     */
    public void applyConfiguration(CourseCatalogOfferEntity entity, OfferConfigurationRequestDto configuration) {
        if (entity == null || configuration == null || entity.getItemType() == null) {
            return;
        }
        switch (entity.getItemType()) {
            case SHIELD -> applyShieldConfiguration(entity, configuration);
            case BOOST_XP, BOOST_COINS -> applyBoostConfiguration(entity, configuration);
            case LIFE -> applyLifeConfiguration(entity, configuration);
            case AI_CREDITS -> applyAiCreditsConfiguration(entity, configuration);
            case ROBOT_SKIN -> { }
            default -> throw new IllegalStateException("Tipo de ítem no soportado: " + entity.getItemType());
        }
    }

    /**
     * Copies SHIELD-owned columns.
     *
     * @param entity target entity
     * @param configuration source configuration
     */
    private void applyShieldConfiguration(CourseCatalogOfferEntity entity, OfferConfigurationRequestDto configuration) {
        entity.setCharges(configuration.getCharges());
        entity.setApplicableChallenges(configuration.getApplicableChallenges());
        entity.setUsableInExams(Boolean.TRUE.equals(configuration.getUsableInExams()));
    }

    /**
     * Copies BOOST_XP/BOOST_COINS-owned columns, including the
     * TTL/PER_EXAM-specific ones, and the scope and exam eligibility, which
     * default to every challenge and usable in exams when absent.
     *
     * @param entity target entity
     * @param configuration source configuration
     */
    private void applyBoostConfiguration(CourseCatalogOfferEntity entity, OfferConfigurationRequestDto configuration) {
        entity.setMultiplier(configuration.getMultiplier());
        entity.setBoostMode(configuration.getBoostMode());
        entity.setApplicableChallenges(BoostEligibility.scopeOrDefault(configuration.getApplicableChallenges()));
        entity.setUsableInExams(BoostEligibility.usableInExamsOrDefault(configuration.getUsableInExams()));
        if (configuration.getBoostMode() == BoostMode.TTL) {
            entity.setDurationMinutes(configuration.getDurationMinutes());
        } else if (configuration.getBoostMode() == BoostMode.PER_EXAM) {
            entity.setAttempts(configuration.getAttempts());
            entity.setConsumptionRule(configuration.getConsumptionRule());
        }
    }

    /**
     * Copies LIFE-owned columns.
     *
     * @param entity target entity
     * @param configuration source configuration
     */
    private void applyLifeConfiguration(CourseCatalogOfferEntity entity, OfferConfigurationRequestDto configuration) {
        entity.setLivesGranted(configuration.getLivesGranted());
    }

    /**
     * Copies AI_CREDITS-owned columns.
     *
     * @param entity target entity
     * @param configuration source configuration
     */
    private void applyAiCreditsConfiguration(CourseCatalogOfferEntity entity,
                                             OfferConfigurationRequestDto configuration) {
        entity.setCreditsQuantity(configuration.getCreditsQuantity());
    }

}
