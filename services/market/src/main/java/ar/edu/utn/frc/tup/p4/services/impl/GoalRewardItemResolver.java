package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalRewardItemDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.RewardItemTypeNotAllowedException;
import ar.edu.utn.frc.tup.p4.models.BoostEligibility;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.goals.GoalRewardItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.goals.GoalRewardRules;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.validation.ValidOfferConfigurationValidator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Resolves and validates reward items for collective goals (D27, D28, US-9465).
 *
 * <p>Supports copying from an existing catalog offer without discounting stock,
 * or curating from an active base template with mechanical validation.
 * Restricts permitted types to SHIELD and PER_EXAM boosts.</p>
 */
@Component
@SuppressWarnings("PMD.GodClass")
public class GoalRewardItemResolver {

    /** Field name prefix for reward item errors. */
    public static final String FIELD_REWARD_ITEM = "reward_item";

    /** Error message when both source_offer_id and template_id are given. */
    public static final String MSG_MUTUALLY_EXCLUSIVE =
            "No se puede especificar source_offer_id y template_id simultáneamente; elija una oferta o una plantilla.";

    /** Error message when neither source_offer_id nor template_id is given. */
    public static final String MSG_SOURCE_OR_TEMPLATE_REQUIRED =
            "Debe especificarse source_offer_id o template_id para el ítem de recompensa.";

    /** Error message when a reward item DTO is missing. */
    public static final String MSG_REWARD_ITEM_REQUIRED =
            "El ítem de recompensa es obligatorio.";

    /** Repository for looking up course catalog offers. */
    private final CourseCatalogOfferRepository offerRepository;

    /** Repository for looking up platform base templates. */
    private final BaseTemplateRepository templateRepository;

    /** JSON mapper configured for non-null attribute inclusion. */
    private final ObjectMapper jsonMapper;

    /**
     * Constructs the resolver with repositories and object mapper.
     *
     * @param catalogOfferRepository repository for course catalog offers
     * @param baseTemplateRepository repository for base templates
     * @param objectMapper general object mapper to copy configuration from
     */
    public GoalRewardItemResolver(CourseCatalogOfferRepository catalogOfferRepository,
                                  BaseTemplateRepository baseTemplateRepository,
                                  ObjectMapper objectMapper) {
        this.offerRepository = catalogOfferRepository;
        this.templateRepository = baseTemplateRepository;
        this.jsonMapper = objectMapper.copy()
                .setSerializationInclusion(JsonInclude.Include.NON_NULL);
    }

    /**
     * Resolves the reward item specification into an immutable snapshot.
     *
     * @param organizationId organization owning the goal
     * @param courseId course cohort identifier owning the goal
     * @param dto reward item request specification
     * @return immutable snapshot of the copied reward item
     * @throws IllegalArgumentException if courseId is blank
     * @throws GoalInvalidParametersException if parameters are invalid
     * @throws CatalogOfferNotFoundException if offer does not exist
     * @throws RewardItemTypeNotAllowedException if item type is forbidden
     */
    public GoalRewardItemSnapshot resolve(UUID organizationId, String courseId, GoalRewardItemDto dto) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException("El identificador del curso no puede ser nulo o vacío.");
        }
        if (dto == null) {
            throw new GoalInvalidParametersException(FIELD_REWARD_ITEM, MSG_REWARD_ITEM_REQUIRED);
        }

        boolean hasSourceOffer = dto.sourceOfferId() != null;
        boolean hasTemplate = dto.templateId() != null && !dto.templateId().isBlank();

        if (hasSourceOffer && hasTemplate) {
            throw new GoalInvalidParametersException(FIELD_REWARD_ITEM, MSG_MUTUALLY_EXCLUSIVE);
        }
        if (hasSourceOffer) {
            return resolveFromOffer(organizationId, courseId, dto.sourceOfferId());
        }
        if (hasTemplate) {
            return resolveFromTemplate(dto);
        }

        throw new GoalInvalidParametersException(FIELD_REWARD_ITEM, MSG_SOURCE_OR_TEMPLATE_REQUIRED);
    }

    /**
     * Resolves an item copied from an existing course catalog offer (D27).
     * Does NOT reserve or decrement offer stock.
     *
     * @param organizationId organization owning the goal
     * @param courseId course cohort identifier
     * @param sourceOfferId source offer identifier
     * @return immutable reward item snapshot
     */
    private GoalRewardItemSnapshot resolveFromOffer(UUID organizationId, String courseId, Long sourceOfferId) {
        CourseCatalogOfferEntity offer = offerRepository
                .findIncludingLegacyByIdAndCourseId(organizationId, sourceOfferId, courseId)
                .filter(o -> !Boolean.TRUE.equals(o.getDeleted()))
                .orElseThrow(() -> new CatalogOfferNotFoundException(
                        String.format("La oferta con id '%s' no existe en el curso '%s'.", sourceOfferId, courseId)));

        validateRewardItemTypeAndMode(offer.getItemType(), offer.getBoostMode(), FIELD_REWARD_ITEM);

        OfferConfigurationRequestDto config = buildConfigurationFromOffer(offer);
        String configJson = serializeConfiguration(config);

        return GoalRewardItemSnapshot.builder()
                .sourceOfferId(offer.getId())
                .templateId(offer.getTemplateId())
                .itemType(offer.getItemType())
                .itemName(offer.getCustomName())
                .itemDescription(offer.getCustomDescription())
                .itemConfiguration(configJson)
                .iconShape(offer.getIconShape())
                .iconVariant(offer.getIconVariant())
                .build();
    }

    /**
     * Resolves a reward item curated from an active base template (D27).
     *
     * @param dto reward item request specification
     * @return immutable reward item snapshot
     */
    private GoalRewardItemSnapshot resolveFromTemplate(GoalRewardItemDto dto) {
        BaseTemplateEntity template = templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse(dto.templateId())
                .orElseThrow(() -> new GoalInvalidParametersException(FIELD_REWARD_ITEM + ".template_id",
                        "La plantilla base especificada no existe o no está activa."));

        ItemType itemType = dto.itemType() != null ? dto.itemType() : template.getItemType();
        if (dto.itemType() != null && dto.itemType() != template.getItemType()) {
            throw new GoalInvalidParametersException(FIELD_REWARD_ITEM + ".item_type",
                    "El tipo de ítem debe coincidir con la plantilla base seleccionada.");
        }

        BoostMode boostMode = dto.configuration() != null ? dto.configuration().getBoostMode() : null;
        validateRewardItemTypeAndMode(itemType, boostMode, FIELD_REWARD_ITEM);

        if (dto.configuration() == null) {
            throw new GoalInvalidParametersException(FIELD_REWARD_ITEM + ".configuration",
                    "La configuración del ítem de recompensa es obligatoria.");
        }

        List<String> missingFields = ValidOfferConfigurationValidator.resolveMissingFields(
                itemType, dto.configuration());
        if (!missingFields.isEmpty()) {
            List<FieldErrorApi> errors = missingFields.stream()
                    .map(field -> new FieldErrorApi(FIELD_REWARD_ITEM + ".configuration." + toWireFieldName(field),
                            "Este campo es requerido para el tipo de ítem seleccionado"))
                    .toList();
            throw new GoalInvalidParametersException("La configuración del ítem de recompensa es incompleta.", errors);
        }

        String itemName = (dto.customName() != null && !dto.customName().isBlank())
                ? dto.customName()
                : template.getName();
        String itemDescription = dto.customDescription() != null
                ? dto.customDescription()
                : template.getDescription();

        List<FieldErrorApi> iconErrors = ItemIconRules.violations(FIELD_REWARD_ITEM + ".",
                ItemIcon.maxShape(itemType), dto.iconShape(), dto.iconVariant());
        if (!iconErrors.isEmpty()) {
            throw new GoalInvalidParametersException("El ícono del ítem de recompensa no es válido.", iconErrors);
        }

        OfferConfigurationRequestDto sanitized = sanitizeConfiguration(itemType, dto.configuration());
        String configJson = serializeConfiguration(sanitized);

        return GoalRewardItemSnapshot.builder()
                .sourceOfferId(null)
                .templateId(template.getTemplateId())
                .itemType(itemType)
                .itemName(itemName)
                .itemDescription(itemDescription)
                .itemConfiguration(configJson)
                .iconShape(dto.iconShape() != null ? dto.iconShape()
                        : ItemIcon.derivedShape(itemType, sanitized.getCharges(), sanitized.getLivesGranted(),
                                sanitized.getMultiplier()))
                .iconVariant(dto.iconVariant() != null ? dto.iconVariant() : ItemIcon.DEFAULT_VARIANT)
                .build();
    }

    /**
     * Converts Java property names returned by the shared validator to their
     * explicit HTTP wire names.
     *
     * @param field Java property name
     * @return snake_case wire field name
     */
    private String toWireFieldName(String field) {
        return switch (field) {
            case "applicableChallenges" -> "applicable_challenges";
            case "usableInExams" -> "usable_in_exams";
            case "boostMode" -> "boost_mode";
            case "durationMinutes" -> "duration_minutes";
            case "consumptionRule" -> "consumption_rule";
            case "livesGranted" -> "lives_granted";
            default -> field;
        };
    }

    /**
     * Enforces permitted item types and boost modes for goals (D28), as
     * {@link GoalRewardRules} defines them, reporting why an item is not.
     *
     * @param itemType category of item
     * @param boostMode boost modality if applicable
     * @param fieldPrefix field prefix for error reporting
     */
    private void validateRewardItemTypeAndMode(ItemType itemType, BoostMode boostMode, String fieldPrefix) {
        if (itemType == null) {
            throw new RewardItemTypeNotAllowedException(fieldPrefix,
                    "El tipo de ítem de recompensa es obligatorio.");
        }
        if (GoalRewardRules.accepts(itemType, boostMode)) {
            return;
        }
        if (itemType == ItemType.LIFE) {
            throw new RewardItemTypeNotAllowedException(fieldPrefix + ".item_type",
                    "No se permiten recompensas de tipo LIFE en metas colectivas (D28).");
        }
        if (GoalRewardRules.BOOST_TYPES.contains(itemType)) {
            throw new RewardItemTypeNotAllowedException(fieldPrefix + ".boost_mode",
                    "Solo se permiten boosts en modalidad PER_EXAM en metas colectivas (D28).");
        }
        throw new RewardItemTypeNotAllowedException(fieldPrefix + ".item_type",
                "Tipo de ítem no permitido para metas colectivas: " + itemType);
    }

    /**
     * Extracts configuration fields from a course catalog offer entity.
     *
     * @param offer offer entity to read configuration from
     * @return configuration DTO
     */
    private OfferConfigurationRequestDto buildConfigurationFromOffer(CourseCatalogOfferEntity offer) {
        if (offer.getItemType() == ItemType.SHIELD) {
            return OfferConfigurationRequestDto.builder()
                    .charges(offer.getCharges())
                    .applicableChallenges(offer.getApplicableChallenges())
                    .usableInExams(offer.isUsableInExams())
                    .build();
        }
        if (offer.getItemType() == ItemType.BOOST_XP || offer.getItemType() == ItemType.BOOST_COINS) {
            return OfferConfigurationRequestDto.builder()
                    .multiplier(offer.getMultiplier())
                    .boostMode(offer.getBoostMode())
                    .attempts(offer.getAttempts())
                    .consumptionRule(offer.getConsumptionRule())
                    .applicableChallenges(BoostEligibility.scopeOrDefault(offer.getApplicableChallenges()))
                    .usableInExams(offer.isUsableInExams())
                    .build();
        }
        return null;
    }

    /**
     * Sanitizes configuration by keeping only fields owned by the item type.
     *
     * @param itemType category of item
     * @param configuration input configuration
     * @return clean configuration DTO
     */
    private OfferConfigurationRequestDto sanitizeConfiguration(ItemType itemType,
                                                                OfferConfigurationRequestDto configuration) {
        if (configuration == null) {
            return null;
        }
        if (itemType == ItemType.SHIELD) {
            return OfferConfigurationRequestDto.builder()
                    .charges(configuration.getCharges())
                    .applicableChallenges(configuration.getApplicableChallenges())
                    .usableInExams(configuration.getUsableInExams())
                    .build();
        }
        if (itemType == ItemType.BOOST_XP || itemType == ItemType.BOOST_COINS) {
            return OfferConfigurationRequestDto.builder()
                    .multiplier(configuration.getMultiplier())
                    .boostMode(configuration.getBoostMode())
                    .attempts(configuration.getAttempts())
                    .consumptionRule(configuration.getConsumptionRule())
                    .applicableChallenges(BoostEligibility.scopeOrDefault(configuration.getApplicableChallenges()))
                    .usableInExams(BoostEligibility.usableInExamsOrDefault(configuration.getUsableInExams()))
                    .build();
        }
        return configuration;
    }

    /**
     * Serializes mechanical configuration into a compact JSON string.
     *
     * @param configuration configuration to serialize
     * @return JSON string or null
     */
    private String serializeConfiguration(OfferConfigurationRequestDto configuration) {
        if (configuration == null) {
            return null;
        }
        try {
            return jsonMapper.writeValueAsString(configuration);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize item configuration to JSON: " + ex.getMessage(), ex);
        }
    }
}
