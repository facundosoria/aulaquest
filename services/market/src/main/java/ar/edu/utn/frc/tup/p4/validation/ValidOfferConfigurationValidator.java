package ar.edu.utn.frc.tup.p4.validation;

import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * Validates a {@link CatalogOfferPublishDto}'s nested configuration for
 * completeness against its item type, using the entity's own required
 * columns per type (D2), not the {@code buildEffectSummary} rendering switch.
 */
@NoArgsConstructor
@SuppressWarnings({"PMD.GodClass", "PMD.CognitiveComplexity", "PMD.CommentSize"})
public class ValidOfferConfigurationValidator
        implements ConstraintValidator<ValidOfferConfiguration, CatalogOfferPublishDto> {

    /**
     * Property node name for the nested configuration object.
     */
    private static final String CONFIGURATION_NODE = "configuration";

    /**
     * Per-field violation message.
     */
    private static final String REQUIRED_MSG = "Este campo es requerido para el tipo de ítem seleccionado";

    /**
     * Quantity multiple required for AI credits.
     */
    private static final int CREDITS_STEP = 10;


    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isValid(CatalogOfferPublishDto dto, ConstraintValidatorContext context) {
        if (dto == null || dto.getItemType() == null || dto.getConfiguration() == null) {
            return true;
        }

        List<String> missingFields = resolveMissingFields(dto.getItemType(), dto.getConfiguration());
        List<String> foreignFields = resolveForeignFields(dto.getItemType(), dto.getConfiguration());
        boolean invalidMultiple = hasInvalidCreditsMultiple(dto.getItemType(), dto.getConfiguration());

        if (missingFields.isEmpty() && foreignFields.isEmpty() && !invalidMultiple) {
            return true;
        }

        context.disableDefaultConstraintViolation();
        for (String field : missingFields) {
            context.buildConstraintViolationWithTemplate(REQUIRED_MSG)
                    .addPropertyNode(CONFIGURATION_NODE)
                    .addPropertyNode(field)
                    .addConstraintViolation();
        }
        for (String field : foreignFields) {
            context.buildConstraintViolationWithTemplate("Este campo no aplica para el tipo de ítem seleccionado")
                    .addPropertyNode(CONFIGURATION_NODE)
                    .addPropertyNode(field)
                    .addConstraintViolation();
        }
        if (invalidMultiple) {
            context.buildConstraintViolationWithTemplate("La cantidad de créditos debe ser un múltiplo de 10")
                    .addPropertyNode(CONFIGURATION_NODE)
                    .addPropertyNode("creditsQuantity")
                    .addConstraintViolation();
        }
        return false;
    }

    /**
     * Resolves the required-field names missing from the configuration for
     * the given item type.
     *
     * @param itemType the offer's item category
     * @param configuration the nested configuration to check
     * @return names of missing required fields, empty when complete
     */
    public static List<String> resolveMissingFields(ItemType itemType, OfferConfigurationRequestDto configuration) {
        if (itemType == null || configuration == null) {
            return List.of();
        }
        return switch (itemType) {
            case SHIELD -> missingShieldFields(configuration);
            case BOOST_XP, BOOST_COINS -> missingBoostFields(configuration);
            case LIFE -> missingLifeFields(configuration);
            case AI_CREDITS -> missingAiCreditsFields(configuration);
            case ROBOT_SKIN -> List.of();
        };
    }

    /**
     * Resolves missing required fields for a SHIELD configuration.
     *
     * @param configuration the nested configuration to check
     * @return names of missing required fields
     */
    private static List<String> missingShieldFields(OfferConfigurationRequestDto configuration) {
        List<String> missing = new ArrayList<>();
        if (configuration.getCharges() == null) {
            missing.add("charges");
        }
        if (configuration.getApplicableChallenges() == null) {
            missing.add("applicableChallenges");
        }
        if (configuration.getUsableInExams() == null) {
            missing.add("usableInExams");
        }
        return missing;
    }

    /**
     * Resolves missing required fields for a BOOST_XP/BOOST_COINS configuration.
     *
     * @param configuration the nested configuration to check
     * @return names of missing required fields
     */
    private static List<String> missingBoostFields(OfferConfigurationRequestDto configuration) {
        List<String> missing = new ArrayList<>();
        if (configuration.getMultiplier() == null) {
            missing.add("multiplier");
        }
        if (configuration.getBoostMode() == null) {
            missing.add("boostMode");
            return missing;
        }
        if (configuration.getBoostMode() == BoostMode.TTL && configuration.getDurationMinutes() == null) {
            missing.add("durationMinutes");
        }
        if (configuration.getBoostMode() == BoostMode.PER_EXAM) {
            missing.addAll(missingPerExamFields(configuration));
        }
        return missing;
    }

    /**
     * Resolves missing required fields specific to PER_EXAM boost mode.
     *
     * @param configuration the nested configuration to check
     * @return names of missing required fields
     */
    private static List<String> missingPerExamFields(OfferConfigurationRequestDto configuration) {
        List<String> missing = new ArrayList<>();
        if (configuration.getAttempts() == null) {
            missing.add("attempts");
        }
        if (configuration.getConsumptionRule() == null) {
            missing.add("consumptionRule");
        }
        return missing;
    }

    /**
     * Resolves missing required fields for a LIFE configuration.
     *
     * @param configuration the nested configuration to check
     * @return names of missing required fields
     */
    private static List<String> missingLifeFields(OfferConfigurationRequestDto configuration) {
        List<String> missing = new ArrayList<>();
        if (configuration.getLivesGranted() == null) {
            missing.add("livesGranted");
        }
        return missing;
    }

    /**
     * Resolves missing required fields for an AI_CREDITS configuration.
     *
     * @param configuration the nested configuration to check
     * @return names of missing required fields
     */
    private static List<String> missingAiCreditsFields(OfferConfigurationRequestDto configuration) {
        List<String> missing = new ArrayList<>();
        if (configuration.getCreditsQuantity() == null) {
            missing.add("creditsQuantity");
        }
        return missing;
    }

    /**
     * Resolves fields present in the configuration that do not
     * belong to the selected item type.
     *
     * @param itemType selected item category
     * @param configuration the nested configuration to check
     * @return names of foreign fields
     */
    private static List<String> resolveForeignFields(ItemType itemType, OfferConfigurationRequestDto configuration) {
        List<String> foreign = new ArrayList<>();
        if (itemType == ItemType.AI_CREDITS) {
            if (configuration.getCharges() != null) {
                foreign.add("charges");
            }
            if (configuration.getApplicableChallenges() != null) {
                foreign.add("applicableChallenges");
            }
            if (configuration.getMultiplier() != null) {
                foreign.add("multiplier");
            }
            if (configuration.getBoostMode() != null) {
                foreign.add("boostMode");
            }
            if (configuration.getDurationMinutes() != null) {
                foreign.add("durationMinutes");
            }
            if (configuration.getAttempts() != null) {
                foreign.add("attempts");
            }
            if (configuration.getConsumptionRule() != null) {
                foreign.add("consumptionRule");
            }
            if (configuration.getLivesGranted() != null) {
                foreign.add("livesGranted");
            }
        } else {
            if (configuration.getCreditsQuantity() != null) {
                foreign.add("creditsQuantity");
            }
        }
        return foreign;
    }

    /**
     * Checks if AI credits quantity is not a multiple of 10.
     *
     * @param itemType selected item category
     * @param configuration the nested configuration to check
     * @return true if creditsQuantity is present and not a multiple of 10
     */
    private static boolean hasInvalidCreditsMultiple(ItemType itemType, OfferConfigurationRequestDto configuration) {
        if (itemType == ItemType.AI_CREDITS && configuration.getCreditsQuantity() != null) {
            return configuration.getCreditsQuantity() % CREDITS_STEP != 0;
        }
        return false;
    }
}
