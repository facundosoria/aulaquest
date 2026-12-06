package ar.edu.utn.frc.tup.p4.configs.filters;

import ar.edu.utn.frc.tup.p4.configs.AgentGuardProperties;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Body rules of the drafts an AI agent may create in Mercado: catalog offers,
 * chests, collective goals and auction drafts. Each body is checked against a
 * closed list of fields, the money and size limits of
 * {@link AgentGuardProperties}, and the item types an agent may use; the
 * fields that would make the draft visible or move coins are forced to their
 * safe value when omitted ({@code active=false}, {@code publish=false},
 * {@code on_failure=REFUND}, {@code losing_bids_pay=false}) and rejected when
 * sent with any other value. Item references (a template or an existing
 * offer) are resolved to their item type, so a draft can never reference an
 * AI credits or coin boost item through an offer either.
 *
 * <p>The rules only narrow the request: every field still goes through the
 * service's own validation after the guard lets it through.</p>
 */
@Component
@SuppressWarnings({"PMD.GodClass", "PMD.TooManyMethods", "PMD.AvoidDuplicateLiterals", "PMD.CommentSize"})
public class AgentDraftRules {

    /** The only goal benefit an agent may propose: an item, never an academic promise. */
    private static final String BENEFIT_ITEM = "ITEM";

    /** The only failure policy an agent may set: contributions are refunded. */
    private static final String REFUND = "REFUND";

    /** The only chest prize kind an agent may use: coins and XP are never prizes of an agent chest. */
    private static final String PRIZE_ITEM = "ITEM";

    /** Wire field of the item type. */
    private static final String ITEM_TYPE = "item_type";

    /** Wire field of the base template. */
    private static final String TEMPLATE_ID = "template_id";

    /** Wire field of an existing offer used as source. */
    private static final String SOURCE_OFFER_ID = "source_offer_id";

    /** Wire field of the item configuration. */
    private static final String CONFIGURATION = "configuration";

    /** Wire field of the coin price. */
    private static final String COIN_PRICE = "coin_price";

    /** Wire field of a description. */
    private static final String DESCRIPTION = "description";

    /** Wire field of a name. */
    private static final String NAME = "name";

    /** Fields of an offer creation. */
    private static final Set<String> OFFER_FIELDS = Set.of(TEMPLATE_ID, ITEM_TYPE, "custom_name",
            "custom_description", COIN_PRICE, "total_stock", "active", "publication_duration_minutes",
            "icon_shape", "icon_variant", CONFIGURATION);

    /** Fields of the configuration of an item an agent proposes; credits are never one of them. */
    private static final Set<String> CONFIGURATION_FIELDS = Set.of("charges", "applicable_challenges",
            "usable_in_exams", "multiplier", "boost_mode", "duration_minutes", "attempts", "consumption_rule",
            "lives_granted");

    /** Fields of a chest creation; {@code version} belongs to an edit. */
    private static final Set<String> CHEST_FIELDS = Set.of(NAME, DESCRIPTION, COIN_PRICE, "show_probabilities",
            "rarity_weights", "purchase_limit", "icon_shape", "icon_variant", "prizes");

    /** Fields of a chest prize; coin and XP amounts are not among them. */
    private static final Set<String> PRIZE_FIELDS = Set.of("reward_kind", SOURCE_OFFER_ID, "rarity");

    /** Fields of a chest purchase limit. */
    private static final Set<String> PURCHASE_LIMIT_FIELDS = Set.of("max_per_student", "period");

    /** Fields of a goal creation; {@code external_benefit} is not among them. */
    private static final Set<String> GOAL_FIELDS = Set.of("title", DESCRIPTION, "benefit_type", "reward_item",
            "target_amount", "contribution_mode", "min_contribution", "max_per_student", "fixed_amount",
            "closes_at", "on_failure", "publish");

    /** Fields of a goal reward item. */
    private static final Set<String> REWARD_ITEM_FIELDS = Set.of(SOURCE_OFFER_ID, TEMPLATE_ID, ITEM_TYPE,
            "custom_name", "custom_description", CONFIGURATION, "icon_shape", "icon_variant");

    /** Fields of an auction draft. */
    private static final Set<String> AUCTION_FIELDS = Set.of("mode", "lot", "duration_minutes",
            "final_phase_minutes", "min_increment", "base_amount", "losing_bids_pay",
            "allow_rebid_after_withdrawal", SOURCE_OFFER_ID);

    /** Fields of an auction lot. */
    private static final Set<String> LOT_FIELDS = Set.of(TEMPLATE_ID, SOURCE_OFFER_ID, NAME, DESCRIPTION,
            "icon_shape", "icon_variant", CONFIGURATION);

    /** Limits of the agent drafts. */
    private final AgentGuardProperties limits;

    /** Base templates, to resolve the item type of a template reference. */
    private final BaseTemplateRepository templates;

    /** Course offers, to resolve the item type of an offer reference. */
    private final CourseCatalogOfferRepository offers;

    /**
     * Creates the rules.
     *
     * @param properties limits of the agent drafts
     * @param templateRepository base templates
     * @param offerRepository course offers
     */
    public AgentDraftRules(AgentGuardProperties properties, BaseTemplateRepository templateRepository,
                           CourseCatalogOfferRepository offerRepository) {
        this.limits = properties;
        this.templates = templateRepository;
        this.offers = offerRepository;
    }

    /**
     * Checks, and where safe completes, the body of an agent draft.
     *
     * @param kind what is being created
     * @param body the JSON object of the request; omitted safe values are written into it
     * @param organizationId organization of the caller
     * @param courseId cohort of the draft
     * @return the rejections, empty when the body may be forwarded
     */
    public List<AgentRejection> check(DraftKind kind, ObjectNode body, UUID organizationId, String courseId) {
        Check check = new Check(organizationId, courseId);
        switch (kind) {
            case OFFER -> offer(check, body);
            case CHEST -> chest(check, body);
            case GOAL -> goal(check, body);
            case AUCTION -> auction(check, body);
            default -> check.reject("body", AgentRejection.BODY_INVALID);
        }
        return check.rejections;
    }

    private void offer(Check check, ObjectNode body) {
        check.closedFields("", body, OFFER_FIELDS);
        forceFalse(check, body, "active", AgentRejection.ACTIVE_NOT_ALLOWED);
        Optional<ItemType> declared = itemType(check, ITEM_TYPE, body.get(ITEM_TYPE));
        templateType(check, TEMPLATE_ID, body.get(TEMPLATE_ID), true).ifPresent(template -> {
            if (declared.isPresent() && declared.get() != template) {
                check.reject(ITEM_TYPE, AgentRejection.ITEM_TYPE_NOT_ALLOWED);
            }
        });
        check.text("custom_name", body.get("custom_name"), limits.getMaxNameLength());
        check.text("custom_description", body.get("custom_description"), limits.getMaxDescriptionLength());
        check.integer(COIN_PRICE, body.get(COIN_PRICE), true, limits.getMaxCoinPrice());
        if (absent(body.get("total_stock"))) {
            check.reject("total_stock", AgentRejection.STOCK_REQUIRED);
        } else {
            check.integer("total_stock", body.get("total_stock"), true, limits.getMaxTotalStock());
        }
        checkConfiguration(check, CONFIGURATION, body.get(CONFIGURATION));
    }

    private void chest(Check check, ObjectNode body) {
        check.closedFields("", body, CHEST_FIELDS);
        check.text(NAME, body.get(NAME), limits.getMaxNameLength());
        check.text(DESCRIPTION, body.get(DESCRIPTION), limits.getMaxDescriptionLength());
        check.integer(COIN_PRICE, body.get(COIN_PRICE), true, limits.getMaxCoinPrice());
        JsonNode probabilities = body.get("show_probabilities");
        if (!absent(probabilities) && !(probabilities.isBoolean() && probabilities.booleanValue())) {
            check.reject("show_probabilities", AgentRejection.HIDDEN_PROBABILITIES_NOT_ALLOWED);
        }
        JsonNode limit = body.get("purchase_limit");
        if (limit == null || !limit.isObject()) {
            check.reject("purchase_limit", AgentRejection.PURCHASE_LIMIT_REQUIRED);
        } else {
            check.closedFields("purchase_limit.", limit, PURCHASE_LIMIT_FIELDS);
            check.integer("purchase_limit.max_per_student", limit.get("max_per_student"), true,
                    limits.getMaxChestPurchasesPerStudent());
        }
        JsonNode prizes = body.get("prizes");
        if (prizes == null || !prizes.isArray() || prizes.isEmpty()) {
            check.reject("prizes", AgentRejection.PRIZES_REQUIRED);
            return;
        }
        if (prizes.size() > limits.getMaxChestPrizes()) {
            check.reject("prizes", AgentRejection.TOO_MANY_PRIZES);
            return;
        }
        for (int i = 0; i < prizes.size(); i++) {
            prize(check, "prizes[" + i + "]", prizes.get(i));
        }
    }

    private void prize(Check check, String path, JsonNode prize) {
        if (prize == null || !prize.isObject()) {
            check.reject(path, AgentRejection.FIELD_INVALID);
            return;
        }
        check.closedFields(path + ".", prize, PRIZE_FIELDS);
        JsonNode kind = prize.get("reward_kind");
        if (!absent(kind) && !(kind.isString() && PRIZE_ITEM.equals(kind.asString()))) {
            check.reject(path + ".reward_kind", AgentRejection.REWARD_KIND_NOT_ALLOWED);
        }
        offerType(check, path + "." + SOURCE_OFFER_ID, prize.get(SOURCE_OFFER_ID), true);
    }

    private void goal(Check check, ObjectNode body) {
        check.closedFields("", body, GOAL_FIELDS);
        forceFalse(check, body, "publish", AgentRejection.PUBLISH_NOT_ALLOWED);
        JsonNode failure = body.get("on_failure");
        if (absent(failure)) {
            body.put("on_failure", REFUND);
        } else if (!(failure.isString() && REFUND.equals(failure.asString()))) {
            check.reject("on_failure", AgentRejection.FORFEIT_NOT_ALLOWED);
        }
        JsonNode benefit = body.get("benefit_type");
        if (benefit == null || !benefit.isString() || !BENEFIT_ITEM.equals(benefit.asString())) {
            check.reject("benefit_type", AgentRejection.BENEFIT_TYPE_NOT_ALLOWED);
        }
        check.text("title", body.get("title"), limits.getMaxNameLength());
        check.text(DESCRIPTION, body.get(DESCRIPTION), limits.getMaxDescriptionLength());
        check.amount("target_amount", body.get("target_amount"), true, limits.getMaxGoalTarget());
        check.amount("min_contribution", body.get("min_contribution"), false, limits.getMaxGoalContribution());
        check.amount("max_per_student", body.get("max_per_student"), false, limits.getMaxGoalContribution());
        check.amount("fixed_amount", body.get("fixed_amount"), false, limits.getMaxGoalContribution());
        JsonNode reward = body.get("reward_item");
        if (reward == null || !reward.isObject()) {
            check.reject("reward_item", AgentRejection.FIELD_INVALID);
            return;
        }
        check.closedFields("reward_item.", reward, REWARD_ITEM_FIELDS);
        check.text("reward_item.custom_name", reward.get("custom_name"), limits.getMaxNameLength());
        check.text("reward_item.custom_description", reward.get("custom_description"),
                limits.getMaxDescriptionLength());
        if (absent(reward.get(SOURCE_OFFER_ID))) {
            itemType(check, "reward_item.item_type", reward.get(ITEM_TYPE));
            templateType(check, "reward_item.template_id", reward.get(TEMPLATE_ID), true);
            checkConfiguration(check, "reward_item.configuration", reward.get(CONFIGURATION));
        } else {
            offerType(check, "reward_item.source_offer_id", reward.get(SOURCE_OFFER_ID), true);
        }
    }

    private void auction(Check check, ObjectNode body) {
        check.closedFields("", body, AUCTION_FIELDS);
        forceFalse(check, body, "losing_bids_pay", AgentRejection.LOSING_BIDS_PAY_NOT_ALLOWED);
        check.amount("base_amount", body.get("base_amount"), false, limits.getMaxCoinPrice());
        check.amount("min_increment", body.get("min_increment"), false, limits.getMaxAuctionIncrement());
        offerType(check, SOURCE_OFFER_ID, body.get(SOURCE_OFFER_ID), false);
        JsonNode lot = body.get("lot");
        if (lot == null || !lot.isObject()) {
            check.reject("lot", AgentRejection.FIELD_INVALID);
            return;
        }
        check.closedFields("lot.", lot, LOT_FIELDS);
        check.text("lot.name", lot.get(NAME), limits.getMaxNameLength());
        check.text("lot.description", lot.get(DESCRIPTION), limits.getMaxDescriptionLength());
        if (absent(lot.get(SOURCE_OFFER_ID))) {
            templateType(check, "lot.template_id", lot.get(TEMPLATE_ID), true);
            checkConfiguration(check, "lot.configuration", lot.get(CONFIGURATION));
        } else {
            offerType(check, "lot.source_offer_id", lot.get(SOURCE_OFFER_ID), true);
            if (!absent(lot.get(TEMPLATE_ID))) {
                check.reject("lot.template_id", AgentRejection.FIELD_NOT_ALLOWED);
            }
        }
    }

    private void checkConfiguration(Check check, String path, JsonNode configuration) {
        if (absent(configuration)) {
            return;
        }
        if (!configuration.isObject()) {
            check.reject(path, AgentRejection.FIELD_INVALID);
            return;
        }
        check.closedFields(path + ".", configuration, CONFIGURATION_FIELDS);
        check.integer(path + ".charges", configuration.get("charges"), false, limits.getMaxShieldCharges());
        check.integer(path + ".lives_granted", configuration.get("lives_granted"), false,
                limits.getMaxLivesGranted());
        check.integer(path + ".duration_minutes", configuration.get("duration_minutes"), false,
                limits.getMaxBoostDurationMinutes());
        check.integer(path + ".attempts", configuration.get("attempts"), false, limits.getMaxBoostAttempts());
        JsonNode inExams = configuration.get("usable_in_exams");
        if (!absent(inExams) && !(inExams.isBoolean() && !inExams.booleanValue())) {
            check.reject(path + ".usable_in_exams", AgentRejection.EXAMS_NOT_ALLOWED);
        }
        JsonNode multiplier = configuration.get("multiplier");
        if (!absent(multiplier)) {
            if (!multiplier.isNumber()) {
                check.reject(path + ".multiplier", AgentRejection.AMOUNT_INVALID);
            } else if (multiplier.decimalValue().compareTo(limits.getMaxBoostMultiplier()) > 0) {
                check.reject(path + ".multiplier", AgentRejection.AMOUNT_ABOVE_LIMIT);
            }
        }
    }

    private void forceFalse(Check check, ObjectNode body, String field, String code) {
        JsonNode value = body.get(field);
        if (absent(value)) {
            body.put(field, false);
        } else if (!value.isBoolean() || value.booleanValue()) {
            check.reject(field, code);
        }
    }

    private Optional<ItemType> itemType(Check check, String path, JsonNode value) {
        Optional<ItemType> type = parseItemType(value);
        if (type.isEmpty() || !limits.allows(type.get())) {
            check.reject(path, AgentRejection.ITEM_TYPE_NOT_ALLOWED);
            return Optional.empty();
        }
        return type;
    }

    private Optional<ItemType> templateType(Check check, String path, JsonNode value, boolean required) {
        if (absent(value)) {
            if (required) {
                check.reject(path, AgentRejection.ITEM_REFERENCE_UNKNOWN);
            }
            return Optional.empty();
        }
        Optional<ItemType> type = value.isString()
                ? templates.findByTemplateIdAndActiveTrueAndDeletedFalse(value.asString())
                        .map(BaseTemplateEntity::getItemType)
                : Optional.empty();
        return allowedReference(check, path, type);
    }

    private Optional<ItemType> offerType(Check check, String path, JsonNode value, boolean required) {
        if (absent(value)) {
            if (required) {
                check.reject(path, AgentRejection.ITEM_REFERENCE_UNKNOWN);
            }
            return Optional.empty();
        }
        Optional<ItemType> type = value.isIntegralNumber() && value.canConvertToLong()
                ? offers.findIncludingLegacyByIdAndCourseId(check.organizationId, value.longValue(), check.courseId)
                        .map(CourseCatalogOfferEntity::getItemType)
                : Optional.empty();
        return allowedReference(check, path, type);
    }

    private Optional<ItemType> allowedReference(Check check, String path, Optional<ItemType> type) {
        if (type.isEmpty()) {
            check.reject(path, AgentRejection.ITEM_REFERENCE_UNKNOWN);
            return Optional.empty();
        }
        if (!limits.allows(type.get())) {
            check.reject(path, AgentRejection.ITEM_TYPE_NOT_ALLOWED);
            return Optional.empty();
        }
        return type;
    }

    private static Optional<ItemType> parseItemType(JsonNode value) {
        if (value == null || !value.isString()) {
            return Optional.empty();
        }
        String name = value.asString();
        for (ItemType type : ItemType.values()) {
            if (type.name().equals(name)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }

    private static boolean absent(JsonNode value) {
        return value == null || value.isNull();
    }

    /** What an agent request creates. */
    public enum DraftKind {
        /** A course catalog offer, always paused. */
        OFFER,
        /** A chest, born as a draft. */
        CHEST,
        /** A collective goal, kept as a draft. */
        GOAL,
        /** An auction draft. */
        AUCTION
    }

    /** Rejections collected while checking one body. */
    private static final class Check {

        /** Organization of the caller. */
        private final UUID organizationId;

        /** Cohort of the draft. */
        private final String courseId;

        /** Rejections found so far. */
        private final List<AgentRejection> rejections = new ArrayList<>();

        Check(UUID organization, String course) {
            this.organizationId = organization;
            this.courseId = course;
        }

        void reject(String field, String code) {
            rejections.add(new AgentRejection(field, code));
        }

        void closedFields(String prefix, JsonNode object, Set<String> allowed) {
            for (String field : object.propertyNames()) {
                if (!allowed.contains(field)) {
                    reject(prefix + field, AgentRejection.FIELD_NOT_ALLOWED);
                }
            }
        }

        void text(String field, JsonNode value, int max) {
            if (absent(value)) {
                return;
            }
            if (!value.isString()) {
                reject(field, AgentRejection.FIELD_INVALID);
            } else if (value.asString().codePointCount(0, value.asString().length()) > max) {
                reject(field, AgentRejection.TEXT_TOO_LONG);
            }
        }

        void integer(String field, JsonNode value, boolean required, int max) {
            if (absent(value)) {
                if (required) {
                    reject(field, AgentRejection.AMOUNT_INVALID);
                }
                return;
            }
            if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 1) {
                reject(field, AgentRejection.AMOUNT_INVALID);
            } else if (value.longValue() > max) {
                reject(field, AgentRejection.AMOUNT_ABOVE_LIMIT);
            }
        }

        void amount(String field, JsonNode value, boolean required, int max) {
            if (absent(value)) {
                if (required) {
                    reject(field, AgentRejection.AMOUNT_INVALID);
                }
                return;
            }
            if (!value.isNumber() || value.decimalValue().signum() < 0) {
                reject(field, AgentRejection.AMOUNT_INVALID);
            } else if (value.decimalValue().compareTo(BigDecimal.valueOf(max)) > 0) {
                reject(field, AgentRejection.AMOUNT_ABOVE_LIMIT);
            }
        }
    }
}
