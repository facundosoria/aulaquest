package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionOfferTypeNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferInactiveException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.models.BoostEligibility;
import ar.edu.utn.frc.tup.p4.models.CatalogOfferLimits;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import tools.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Resolves a direct auction lot without consulting the commercial catalog. */
@Component
@SuppressWarnings("PMD.GodClass")
public class AuctionLaunchValidator {

    /** Error path of the lot. */
    private static final String LOT_PATH = "lot";
    /** Full configuration path for client field errors. */
    private static final String CONFIGURATION_PATH = LOT_PATH + ".configuration";
    /** Prefix of the error fields of the lot. */
    private static final String LOT_PREFIX = "lot.";
    /** Prefix for fields inside the configuration patch. */
    private static final String CONFIGURATION_FIELD_PATH = CONFIGURATION_PATH + ".";
    /** Wire key selecting TTL or per-exam delivery. */
    private static final String BOOST_MODE_FIELD = "boost_mode";
    /** Wire key for TTL duration. */
    private static final String DURATION_FIELD = "duration_minutes";
    /** Wire key for per-exam attempt count. */
    private static final String ATTEMPTS_FIELD = "attempts";
    /** Wire key for per-exam consumption policy. */
    private static final String CONSUMPTION_RULE_FIELD = "consumption_rule";
    /** Wire key for the boost factor. */
    private static final String MULTIPLIER_FIELD = "multiplier";
    /** Highest boost multiplier of a lot, as for an offer (tpi-market#450). */
    private static final BigDecimal MAX_MULTIPLIER = new BigDecimal(CatalogOfferLimits.MAX_MULTIPLIER);
    /** Wire key of the mechanics of a lot. */
    private static final String CONFIGURATION_KEY = "configuration";
    /** Wire key for the challenge scope of a shield or a boost. */
    private static final String SCOPE_FIELD = "applicable_challenges";
    /** Wire key for the exam eligibility of a shield or a boost. */
    private static final String EXAMS_FIELD = "usable_in_exams";
    /** Fields accepted for shield delivery. */
    private static final Set<String> SHIELD_FIELDS = Set.of("charges", SCOPE_FIELD, EXAMS_FIELD);
    /** Fields accepted for boost delivery before mode filtering. */
    private static final Set<String> BOOST_FIELDS = Set.of(MULTIPLIER_FIELD, BOOST_MODE_FIELD, DURATION_FIELD,
            ATTEMPTS_FIELD, CONSUMPTION_RULE_FIELD, SCOPE_FIELD, EXAMS_FIELD);
    /** Wire key for source catalog offer identifier. */
    private static final String SOURCE_OFFER_ID_FIELD = "source_offer_id";
    /** Wire key for template identifier. */
    private static final String TEMPLATE_ID_FIELD = "template_id";
    /** Wire key for custom name. */
    private static final String NAME_FIELD = "name";
    /** Wire key for custom description. */
    private static final String DESCRIPTION_FIELD = "description";
    /** Recognized lot payload fields. */
    private static final Set<String> LOT_FIELDS = Set.of(TEMPLATE_ID_FIELD, SOURCE_OFFER_ID_FIELD,
            NAME_FIELD, DESCRIPTION_FIELD, "configuration", ItemIconRules.FIELD_SHAPE, ItemIconRules.FIELD_VARIANT);

    /** Active base templates only. */
    private final BaseTemplateRepository templates;
    /** Gate for TTL boosts, shared with the storefront (tpi-market#254). */
    private final TtlBoostPolicy ttlBoostPolicy;
    /** Course catalog offer repository. */
    private final CourseCatalogOfferRepository offerRepository;
    /** Gate for AI credits. */
    private final AiCreditsPolicy aiCreditsPolicy;

    /**
     * Creates a template-backed resolver.
     * @param templateRepo template repository
     * @param boostPolicy gate for TTL boosts
     */
    public AuctionLaunchValidator(BaseTemplateRepository templateRepo, TtlBoostPolicy boostPolicy) {
        this(templateRepo, boostPolicy, null, null);
    }

    /**
     * Creates a full resolver supporting template and offer lots.
     * @param templateRepo template repository
     * @param boostPolicy gate for TTL boosts
     * @param offerRepo offer repository
     * @param creditsPolicy gate for AI credits
     */
    @Autowired
    public AuctionLaunchValidator(BaseTemplateRepository templateRepo, TtlBoostPolicy boostPolicy,
                                  CourseCatalogOfferRepository offerRepo, AiCreditsPolicy creditsPolicy) {
        this.templates = templateRepo;
        this.ttlBoostPolicy = boostPolicy;
        this.offerRepository = offerRepo;
        this.aiCreditsPolicy = creditsPolicy;
    }

    /**
     * Resolves a complete final snapshot from direct lot input.
     * @param lot client lot object
     * @return frozen-ready item values
     */
    public AuctionItemSnapshot resolve(JsonNode lot) {
        return resolve(null, null, lot);
    }

    /**
     * Resolves a complete final snapshot from direct lot input or source offer.
     * @param organizationId caller organization, nullable
     * @param courseId cohort identifier, nullable
     * @param lot client lot object
     * @return frozen-ready item values
     */
    public AuctionItemSnapshot resolve(UUID organizationId, String courseId, JsonNode lot) {
        return resolve(organizationId, courseId, lot, lot == null ? null : lot.get(CONFIGURATION_KEY));
    }

    /**
     * Resolves a lot whose configuration may mix stored and new values: the
     * mechanics limits (tpi-market#450) only apply to the fields the client
     * sent, so a stored lot above a limit can still be renamed.
     * @param organizationId caller organization, nullable
     * @param courseId cohort identifier, nullable
     * @param lot merged lot object
     * @param sent configuration the client sent in this request, or null
     * @return frozen-ready item values
     */
    public AuctionItemSnapshot resolve(UUID organizationId, String courseId, JsonNode lot, JsonNode sent) {
        if (lot == null || !lot.isObject()) {
            throw invalid(LOT_PATH, MarketErrorCode.VALIDATION_REQUIRED);
        }
        rejectUnknown(lot, LOT_FIELDS, LOT_PATH);
        if (lot.hasNonNull(SOURCE_OFFER_ID_FIELD)) {
            return resolveFromOffer(organizationId, courseId, lot);
        }
        return resolveFromTemplate(lot, sent);
    }

    private AuctionItemSnapshot resolveFromTemplate(JsonNode lot, JsonNode sent) {
        String templateId = string(lot, TEMPLATE_ID_FIELD, null, true);
        BaseTemplateEntity template = templates.findByTemplateIdAndActiveTrueAndDeletedFalse(templateId)
                .orElseThrow(() -> invalid("lot.template_id", MarketErrorCode.MARKET_TEMPLATE_NOT_FOUND));
        if (template.getItemType() == ItemType.AI_CREDITS) {
            throw new AuctionOfferTypeNotAllowedException(
                    String.format("La plantilla %s es de créditos de IA y no puede subastarse.", templateId));
        }
        if (template.getItemType() == ItemType.ROBOT_SKIN) {
            throw new AuctionOfferTypeNotAllowedException(
                    String.format("La plantilla %s es una skin de robot y no puede subastarse.", templateId));
        }
        if (template.getItemType() == ItemType.LIFE) {
            throw new AuctionOfferTypeNotAllowedException(
                    String.format("La plantilla %s es una vida y no puede subastarse.", templateId));
        }
        String name = string(lot, NAME_FIELD, template.getName(), false);
        String description = string(lot, DESCRIPTION_FIELD, template.getDescription(), false);
        validateNameAndDescription(lot, name, description);
        JsonNode patch = lot.get(CONFIGURATION_KEY);
        if (patch != null && !patch.isObject()) {
            throw invalid(CONFIGURATION_PATH, MarketErrorCode.VALIDATION_INVALID_VALUE);
        }
        PickedIcon icon = pickedIcon(lot, template.getItemType());
        return resolveConfiguration(template, name, description, patch, icon, sent);
    }

    /**
     * Reads the icon a template lot may carry (DEC-046) and checks it
     * with the offers' rules. An offer lot ignores it, as it copies the
     * offer's.
     *
     * @param lot the lot of the request
     * @param itemType the template's item type, which bounds the shape
     * @return the picked shape and variant; either is {@code null} when absent
     */
    private static PickedIcon pickedIcon(JsonNode lot, ItemType itemType) {
        Integer shape = null;
        if (lot.hasNonNull(ItemIconRules.FIELD_SHAPE)) {
            JsonNode value = lot.get(ItemIconRules.FIELD_SHAPE);
            if (!value.isIntegralNumber()) {
                throw invalid(LOT_PREFIX + ItemIconRules.FIELD_SHAPE, MarketErrorCode.VALIDATION_INVALID_VALUE);
            }
            // A number beyond int is still out of range, answered like any other.
            shape = value.canConvertToInt() ? value.asInt()
                    : value.bigIntegerValue().signum() < 0 ? Integer.MIN_VALUE : Integer.MAX_VALUE;
        }
        String variant = null;
        if (lot.hasNonNull(ItemIconRules.FIELD_VARIANT)) {
            JsonNode value = lot.get(ItemIconRules.FIELD_VARIANT);
            if (!value.isTextual()) {
                throw invalid(LOT_PREFIX + ItemIconRules.FIELD_VARIANT, MarketErrorCode.VALIDATION_INVALID_VALUE);
            }
            variant = value.asText();
        }
        ItemIconRules.violations(LOT_PREFIX, ItemIcon.maxShape(itemType), shape, variant).stream().findFirst()
                .ifPresent(error -> {
                    throw new InvalidRequestException(error.getField(), error.getMessage(), error.getCode(),
                            error.getParams());
                });
        return new PickedIcon(shape, variant);
    }

    /**
     * Icon a template lot may carry (DEC-046).
     *
     * @param shape picked shape, {@code null} to derive it
     * @param variant picked colour, {@code null} for the default one
     */
    private record PickedIcon(Integer shape, String variant) {
    }

    /**
     * Renames a stored offer lot whose source does not change: only its name
     * and description move, the stored mechanics and icon stay. An omitted
     * field keeps the stored value; an explicit null takes the offer's,
     * which is read only then. This keeps an old draft resolved from a
     * template that still carries a source offer id as it is (#450).
     * @param organizationId caller organization
     * @param courseId cohort identifier
     * @param stored current lot of the auction
     * @param lot merged lot of the patch, with its {@code source_offer_id}
     * @param sent lot the client sent in this request
     * @return the stored lot with the new name and description
     */
    public AuctionItemSnapshot renameOfferLot(UUID organizationId, String courseId,
                                              AuctionItemSnapshot stored, JsonNode lot, JsonNode sent) {
        rejectUnknown(sent, LOT_FIELDS, LOT_PATH);
        if (lot.hasNonNull(TEMPLATE_ID_FIELD)) {
            throw invalid(LOT_PATH, MarketErrorCode.VALIDATION_INVALID_VALUE);
        }
        String name = renamed(sent, NAME_FIELD, stored.getItemName());
        String description = renamed(sent, DESCRIPTION_FIELD, stored.getItemDescription());
        boolean nameCleared = cleared(sent, NAME_FIELD);
        boolean descriptionCleared = cleared(sent, DESCRIPTION_FIELD);
        if (nameCleared || descriptionCleared) {
            AuctionItemSnapshot offer = resolve(organizationId, courseId, lot);
            name = nameCleared ? offer.getItemName() : name;
            description = descriptionCleared ? offer.getItemDescription() : description;
        }
        validateNameAndDescription(sent, name, description);
        return stored.toBuilder().itemName(name).itemDescription(description).build();
    }

    private static boolean cleared(JsonNode sent, String field) {
        return sent != null && sent.has(field) && sent.get(field).isNull();
    }

    private static String renamed(JsonNode sent, String field, String kept) {
        if (sent == null || !sent.has(field) || sent.get(field).isNull()) {
            return kept;
        }
        return string(sent, field, kept, false);
    }

    private void validateNameAndDescription(JsonNode lot, String name, String description) {
        if (name == null || name.isBlank() || name.length() > BaseTemplateEntity.NAME_LENGTH) {
            if (!lot.has(NAME_FIELD)) {
                throw new IllegalStateException("Template has invalid auction name");
            }
            throw invalid("lot.name", MarketErrorCode.VALIDATION_INVALID_VALUE);
        }
        if (description != null && description.length() > BaseTemplateEntity.DESCRIPTION_LENGTH) {
            if (!lot.has(DESCRIPTION_FIELD)) {
                throw new IllegalStateException("Template has invalid auction description");
            }
            throw invalid("lot.description", MarketErrorCode.VALIDATION_TOO_LONG);
        }
    }

    private AuctionItemSnapshot resolveFromOffer(UUID organizationId, String courseId, JsonNode lot) {
        if (lot.hasNonNull(TEMPLATE_ID_FIELD)) {
            throw invalid(LOT_PATH, MarketErrorCode.VALIDATION_INVALID_VALUE);
        }
        Long sourceOfferId = lot.get(SOURCE_OFFER_ID_FIELD).asLong();
        CourseCatalogOfferEntity offer = findOffer(organizationId, courseId, sourceOfferId);
        validateOfferAuctionability(offer);
        AuctionItemSnapshot snapshot = AuctionItemSnapshot.fromOffer(offer);
        String name = string(lot, NAME_FIELD, snapshot.getItemName(), false);
        String description = string(lot, DESCRIPTION_FIELD, snapshot.getItemDescription(), false);
        if (!Objects.equals(name, snapshot.getItemName())
                || !Objects.equals(description, snapshot.getItemDescription())) {
            snapshot = snapshot.toBuilder().itemName(name).itemDescription(description).build();
        }
        snapshot.requireComplete();
        return snapshot;
    }

    private CourseCatalogOfferEntity findOffer(UUID organizationId, String courseId, Long sourceOfferId) {
        if (offerRepository == null) {
            throw invalid("lot.source_offer_id", MarketErrorCode.MARKET_OFFER_NOT_FOUND);
        }
        if (organizationId != null && courseId != null) {
            return offerRepository.findIncludingLegacyByIdAndCourseId(organizationId, sourceOfferId, courseId)
                    .orElseThrow(() -> invalid("lot.source_offer_id", MarketErrorCode.MARKET_OFFER_NOT_FOUND));
        }
        return offerRepository.findById(sourceOfferId)
                .orElseThrow(() -> invalid("lot.source_offer_id", MarketErrorCode.MARKET_OFFER_NOT_FOUND));
    }

    private void validateOfferAuctionability(CourseCatalogOfferEntity offer) {
        if (offer.getItemType() == ItemType.AI_CREDITS) {
            if (aiCreditsPolicy != null) {
                aiCreditsPolicy.requireAuctionable(ItemType.AI_CREDITS);
            }
            if (offer.getCapacityPoolId() == null) {
                throw new CatalogOfferInactiveException(
                        String.format("La oferta de créditos de IA con id '%s' no tiene cupo asignado.", offer.getId()),
                        MarketException.params("offerId", offer.getId()));
            }
        } else if (offer.getItemType() == ItemType.ROBOT_SKIN) {
            throw new AuctionOfferTypeNotAllowedException(
                    String.format("La oferta %s es una skin de robot y no puede subastarse.", offer.getId()));
        } else if (offer.getItemType() == ItemType.LIFE) {
            throw new AuctionOfferTypeNotAllowedException(
                    String.format("La oferta %s es una vida y no puede subastarse.", offer.getId()));
        }
    }

    private AuctionItemSnapshot resolveConfiguration(BaseTemplateEntity template,
                                                     String name, String description, JsonNode patch,
                                                     PickedIcon icon, JsonNode sent) {
        AuctionItemSnapshot configuration;
        if (template.getItemType() == ItemType.SHIELD) {
            rejectUnknown(patch, SHIELD_FIELDS, CONFIGURATION_PATH);
            configuration = AuctionItemSnapshot.builder()
                    .charges(integer(patch, "charges", template.getDefaultCharges(),
                            limit(sent, "charges", CatalogOfferLimits.MAX_CHARGES)))
                    .applicableChallenges(enumeration(patch, SCOPE_FIELD,
                            template.getDefaultApplicableChallenges(), ChallengeApplicability.class))
                    .usableInExams(bool(patch, EXAMS_FIELD, template.isDefaultUsableInExams())).build();
        } else {
            configuration = resolveBoost(template, patch, sent);
        }
        requireChangedModeFields(template, patch);
        AuctionItemSnapshot snapshot;
        try {
            AuctionItemSnapshot resolved = configuration.toBuilder()
                    .itemName(name).itemDescription(description)
                    .iconShape(icon.shape()).iconVariant(icon.variant()).build();
            snapshot = AuctionItemSnapshot.fromTemplate(template, resolved);
        } catch (IllegalStateException ex) {
            throw new IllegalStateException("Template has incomplete auction defaults", ex);
        }
        ttlBoostPolicy.requireAuctionable(snapshot.getItemType(), snapshot.getBoostMode());
        return snapshot;
    }

    private static void requireChangedModeFields(BaseTemplateEntity template, JsonNode patch) {
        if (!changedBoostMode(template, patch)) {
            return;
        }
        String missingField = missingChangedModeField(patch);
        if ((DURATION_FIELD.equals(missingField) && !patch.has(DURATION_FIELD))
                || (ATTEMPTS_FIELD.equals(missingField) && !patch.has(ATTEMPTS_FIELD))
                || (CONSUMPTION_RULE_FIELD.equals(missingField) && !patch.has(CONSUMPTION_RULE_FIELD))) {
            throw invalid(CONFIGURATION_FIELD_PATH + missingField, MarketErrorCode.VALIDATION_REQUIRED);
        }
    }

    private static String missingChangedModeField(JsonNode patch) {
        if (patch == null || !patch.has(BOOST_MODE_FIELD)) {
            return BOOST_MODE_FIELD;
        }
        BoostMode target = enumeration(patch, BOOST_MODE_FIELD, null, BoostMode.class);
        if (target == BoostMode.TTL) {
            return DURATION_FIELD;
        }
        if (!patch.has(ATTEMPTS_FIELD)) {
            return ATTEMPTS_FIELD;
        }
        return CONSUMPTION_RULE_FIELD;
    }

    private static boolean changedBoostMode(BaseTemplateEntity template, JsonNode patch) {
        return patch != null && patch.has(BOOST_MODE_FIELD)
                && !patch.get(BOOST_MODE_FIELD).asText().equals(String.valueOf(template.getDefaultBoostMode()));
    }

    private AuctionItemSnapshot resolveBoost(BaseTemplateEntity template, JsonNode patch, JsonNode sent) {
        rejectUnknown(patch, BOOST_FIELDS, CONFIGURATION_PATH);
        BoostMode mode = enumeration(patch, BOOST_MODE_FIELD, template.getDefaultBoostMode(), BoostMode.class);
        BigDecimal multiplier = decimal(patch, MULTIPLIER_FIELD, template.getDefaultMultiplier());
        if (multiplier != null && (multiplier.compareTo(BaseTemplateEntity.MIN_MULTIPLIER) < 0
                || sent != null && sent.has(MULTIPLIER_FIELD) && multiplier.compareTo(MAX_MULTIPLIER) > 0
                || multiplier.scale() > BaseTemplateEntity.MULTIPLIER_SCALE
                || multiplier.precision() > BaseTemplateEntity.MULTIPLIER_PRECISION)) {
            if (patch == null || !patch.has(MULTIPLIER_FIELD)) {
                throw new IllegalStateException("Template has invalid auction multiplier");
            }
            throw invalid(CONFIGURATION_FIELD_PATH + MULTIPLIER_FIELD, MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        }
        AuctionItemSnapshot boost;
        if (mode == BoostMode.TTL) {
            boost = resolveTtl(template, patch, mode, multiplier, sent);
        } else if (mode == BoostMode.PER_EXAM) {
            boost = resolvePerExam(template, patch, mode, multiplier, sent);
        } else {
            boost = AuctionItemSnapshot.builder().boostMode(mode).multiplier(multiplier).build();
        }
        return boost.toBuilder()
                .applicableChallenges(enumeration(patch, SCOPE_FIELD,
                        BoostEligibility.scopeOrDefault(template.getDefaultApplicableChallenges()),
                        ChallengeApplicability.class))
                .usableInExams(bool(patch, EXAMS_FIELD, template.isDefaultUsableInExams())).build();
    }

    private static AuctionItemSnapshot resolveTtl(BaseTemplateEntity template, JsonNode patch,
                                                  BoostMode mode, BigDecimal multiplier, JsonNode sent) {
        if (patch != null && (patch.has(ATTEMPTS_FIELD) || patch.has(CONSUMPTION_RULE_FIELD))) {
            throw invalid(CONFIGURATION_PATH, MarketErrorCode.VALIDATION_INVALID_VALUE);
        }
        Integer fallback = template.getDefaultBoostMode() == BoostMode.TTL
                ? template.getDefaultDurationMinutes() : null;
        return AuctionItemSnapshot.builder().boostMode(mode).multiplier(multiplier)
                .durationMinutes(integer(patch, DURATION_FIELD, fallback,
                        limit(sent, DURATION_FIELD, CatalogOfferLimits.MAX_BOOST_DURATION_MINUTES))).build();
    }

    private static AuctionItemSnapshot resolvePerExam(BaseTemplateEntity template, JsonNode patch,
                                                      BoostMode mode, BigDecimal multiplier, JsonNode sent) {
        if (patch != null && patch.has(DURATION_FIELD)) {
            throw invalid(CONFIGURATION_FIELD_PATH + DURATION_FIELD, MarketErrorCode.VALIDATION_INVALID_VALUE);
        }
        Integer fallbackAttempts = template.getDefaultBoostMode() == BoostMode.PER_EXAM
                ? template.getDefaultAttempts() : null;
        ConsumptionRule fallbackRule = template.getDefaultBoostMode() == BoostMode.PER_EXAM
                ? template.getDefaultConsumptionRule() : null;
        return AuctionItemSnapshot.builder().boostMode(mode).multiplier(multiplier)
                .attempts(integer(patch, ATTEMPTS_FIELD, fallbackAttempts,
                        limit(sent, ATTEMPTS_FIELD, CatalogOfferLimits.MAX_ATTEMPTS)))
                .consumptionRule(enumeration(patch, CONSUMPTION_RULE_FIELD, fallbackRule, ConsumptionRule.class)).build();
    }

    private static String string(JsonNode node, String field, String fallback, boolean required) {
        if (!node.has(field)) {
            if (required) {
                throw invalid(LOT_PREFIX + field, MarketErrorCode.VALIDATION_REQUIRED);
            }
            return fallback;
        }
        JsonNode value = node.get(field);
        if (!value.isTextual() || (required && value.asText().isBlank())) {
            throw invalid(LOT_PREFIX + field, MarketErrorCode.VALIDATION_INVALID_VALUE);
        }
        return value.asText();
    }

    /**
     * Limit of a field the client sent; stored values are not limited.
     * @param sent configuration the client sent, or null
     * @param field wire name of the mechanic
     * @param max limit of the mechanic
     * @return the limit when the client sent the field, else no limit
     */
    private static int limit(JsonNode sent, String field, int max) {
        return sent != null && sent.has(field) ? max : Integer.MAX_VALUE;
    }

    private static Integer integer(JsonNode node, String field, Integer fallback, int max) {
        if (node == null || !node.has(field)) {
            return fallback;
        }
        JsonNode value = node.get(field);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.asInt() <= 0 || value.asInt() > max) {
            throw invalid(CONFIGURATION_FIELD_PATH + field, MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        }
        return value.asInt();
    }

    private static Boolean bool(JsonNode node, String field, Boolean fallback) {
        if (node == null || !node.has(field)) {
            return fallback;
        }
        JsonNode value = node.get(field);
        if (!value.isBoolean()) {
            throw invalid(CONFIGURATION_FIELD_PATH + field, MarketErrorCode.VALIDATION_INVALID_VALUE);
        }
        return value.booleanValue();
    }

    private static BigDecimal decimal(JsonNode node, String field, BigDecimal fallback) {
        if (node == null || !node.has(field)) {
            return fallback;
        }
        JsonNode value = node.get(field);
        if (!value.isNumber()) {
            throw invalid(CONFIGURATION_FIELD_PATH + field, MarketErrorCode.VALIDATION_INVALID_FORMAT);
        }
        return value.decimalValue();
    }

    private static <T extends Enum<T>> T enumeration(JsonNode node, String field, T fallback, Class<T> type) {
        if (node == null || !node.has(field)) {
            return fallback;
        }
        JsonNode value = node.get(field);
        if (!value.isTextual()) {
            throw invalid(CONFIGURATION_FIELD_PATH + field, MarketErrorCode.VALIDATION_INVALID_VALUE);
        }
        for (T candidate : type.getEnumConstants()) {
            if (candidate.name().equals(value.asText())) {
                return candidate;
            }
        }
        throw invalid(CONFIGURATION_FIELD_PATH + field, MarketErrorCode.VALIDATION_INVALID_VALUE);
    }

    private static void rejectUnknown(JsonNode node, Set<String> allowed, String path) {
        if (node == null) {
            return;
        }
        Iterator<String> names = node.propertyNames().iterator();
        while (names.hasNext()) {
            String name = names.next();
            if (!allowed.contains(name)) {
                throw invalid(path + "." + name, MarketErrorCode.VALIDATION_INVALID_VALUE);
            }
        }
    }

    private static InvalidRequestException invalid(String field, MarketErrorCode code) {
        return new InvalidRequestException(field, "El lote de la subasta no es válido.", code, Map.of());
    }
}
