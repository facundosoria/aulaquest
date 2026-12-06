package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionOfferTypeNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferInactiveException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/** Direct lot defaults, overrides and strict field validation. */
@ExtendWith(MockitoExtension.class)
class AuctionLaunchValidatorTest {

    @Mock private BaseTemplateRepository templates;
    @Mock private CourseCatalogOfferRepository offerRepository;
    @Mock private AiCreditsPolicy aiCreditsPolicy;
    private final ObjectMapper mapper = new ObjectMapper();
    private AuctionLaunchValidator validator;

    @BeforeEach
    void setUp() {
        // Resolution rules with TTL boosts enabled; the gate itself is covered by the ttlBoost* tests.
        validator = new AuctionLaunchValidator(templates, new TtlBoostPolicy(true), offerRepository, aiCreditsPolicy);
    }

    private BaseTemplateEntity ttlBoostTemplate() {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("ttl-boost")
                .itemType(ItemType.BOOST_COINS).name("TTL boost")
                .defaultMultiplier(new BigDecimal("1.50"))
                .defaultBoostMode(BoostMode.TTL).defaultDurationMinutes(120).build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("ttl-boost"))
                .thenReturn(Optional.of(template));
        return template;
    }

    @Test
    void ttlBoostLotIsRejectedWhileTtlBoostsAreOff() {
        ttlBoostTemplate();
        AuctionLaunchValidator gated = new AuctionLaunchValidator(templates, new TtlBoostPolicy(false));

        assertThatThrownBy(() -> gated.resolve(json("{\"template_id\":\"ttl-boost\"}")))
                .isInstanceOfSatisfying(InvalidRequestException.class, ex -> {
                    assertThat(ex.getField()).isEqualTo("lot.configuration.boost_mode");
                    assertThat(ex.getFieldCode()).isEqualTo(MarketErrorCode.VALIDATION_INVALID_VALUE);
                });
    }

    @Test
    void ttlBoostTemplateSwitchedToPerExamIsAcceptedWhileTtlBoostsAreOff() throws Exception {
        ttlBoostTemplate();
        AuctionLaunchValidator gated = new AuctionLaunchValidator(templates, new TtlBoostPolicy(false));

        AuctionItemSnapshot lot = gated.resolve(json("{\"template_id\":\"ttl-boost\","
                + "\"configuration\":{\"boost_mode\":\"PER_EXAM\",\"attempts\":2,"
                + "\"consumption_rule\":\"ALWAYS_CONSUME\"}}"));

        assertThat(lot.getBoostMode()).isEqualTo(BoostMode.PER_EXAM);
        assertThat(lot.getDurationMinutes()).isNull();
    }

    private JsonNode json(String value) throws Exception {
        return mapper.readTree(value);
    }

    @Test
    void shieldDefaultsAndOverridesProduceIndependentCompleteLot() throws Exception {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("shield")
                .itemType(ItemType.SHIELD).name("Default shield").description("Default description")
                .defaultCoinPrice(500).defaultCharges(2)
                .defaultApplicableChallenges(ChallengeApplicability.ALL).build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("shield"))
                .thenReturn(Optional.of(template));
        AuctionItemSnapshot lot = validator.resolve(json("{\"template_id\":\"shield\","
                + "\"name\":\"Auction shield\",\"configuration\":{\"charges\":5}}"));
        lot.requireComplete();
        assertThat(lot.getItemName()).isEqualTo("Auction shield");
        assertThat(lot.getItemDescription()).isEqualTo("Default description");
        assertThat(lot.getCharges()).isEqualTo(5);
        assertThat(lot.getApplicableChallenges()).isEqualTo(ChallengeApplicability.ALL);
        assertThat(lot.getIconShape()).isEqualTo(4);
        assertThat(lot.getIconVariant()).isEqualTo("default");
    }

    @Test
    void changedBoostModeDoesNotReuseStaleTtlDefaults() throws Exception {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("boost")
                .itemType(ItemType.BOOST_XP).name("Boost")
                .defaultMultiplier(new BigDecimal("1.50"))
                .defaultBoostMode(BoostMode.TTL).defaultDurationMinutes(120).build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("boost"))
                .thenReturn(Optional.of(template));
        AuctionItemSnapshot lot = validator.resolve(json("{\"template_id\":\"boost\","
                + "\"configuration\":{\"boost_mode\":\"PER_EXAM\",\"attempts\":3,"
                + "\"consumption_rule\":\"CONSUME_ON_PASS_ONLY\"}}"));
        assertThat(lot.getDurationMinutes()).isNull();
        assertThat(lot.getAttempts()).isEqualTo(3);
        assertThat(lot.getConsumptionRule()).isEqualTo(ConsumptionRule.CONSUME_ON_PASS_ONLY);
    }

    @Test
    void boostLotTakesTheTemplateScopeOrTheProfessorsOverride() throws Exception {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("boost")
                .itemType(ItemType.BOOST_XP).name("Boost")
                .defaultMultiplier(new BigDecimal("1.50"))
                .defaultBoostMode(BoostMode.TTL).defaultDurationMinutes(120)
                .defaultApplicableChallenges(ChallengeApplicability.ALL).defaultUsableInExams(true).build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("boost"))
                .thenReturn(Optional.of(template));

        AuctionItemSnapshot defaults = validator.resolve(json("{\"template_id\":\"boost\"}"));
        AuctionItemSnapshot scoped = validator.resolve(json("{\"template_id\":\"boost\","
                + "\"configuration\":{\"applicable_challenges\":\"PRACTICAL_ONLY\",\"usable_in_exams\":false}}"));

        assertThat(defaults.getApplicableChallenges()).isEqualTo(ChallengeApplicability.ALL);
        assertThat(defaults.getUsableInExams()).isTrue();
        assertThat(scoped.getApplicableChallenges()).isEqualTo(ChallengeApplicability.PRACTICAL_ONLY);
        assertThat(scoped.getUsableInExams()).isFalse();
        assertThat(scoped.getDurationMinutes()).isEqualTo(120);
    }

    @Test
    void boostLotWithoutTemplateScopeFallsBackToAllChallenges() throws Exception {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("boost")
                .itemType(ItemType.BOOST_COINS).name("Boost")
                .defaultMultiplier(new BigDecimal("2.00"))
                .defaultBoostMode(BoostMode.PER_EXAM).defaultAttempts(2)
                .defaultConsumptionRule(ConsumptionRule.ALWAYS_CONSUME).build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("boost"))
                .thenReturn(Optional.of(template));

        AuctionItemSnapshot lot = validator.resolve(json("{\"template_id\":\"boost\"}"));

        assertThat(lot.getApplicableChallenges()).isEqualTo(ChallengeApplicability.ALL);
    }

    @Test
    void boostLotRejectsAnInvalidScopeOrExamFlag() throws Exception {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("boost")
                .itemType(ItemType.BOOST_XP).name("Boost")
                .defaultMultiplier(new BigDecimal("1.50"))
                .defaultBoostMode(BoostMode.TTL).defaultDurationMinutes(120).build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("boost"))
                .thenReturn(Optional.of(template));

        assertThatThrownBy(() -> validator.resolve(json("{\"template_id\":\"boost\","
                + "\"configuration\":{\"usable_in_exams\":\"yes\"}}")))
                .isInstanceOf(InvalidRequestException.class)
                .extracting("field").isEqualTo("lot.configuration.usable_in_exams");
        assertThatThrownBy(() -> validator.resolve(json("{\"template_id\":\"boost\","
                + "\"configuration\":{\"applicable_challenges\":\"EXAMS\"}}")))
                .isInstanceOf(InvalidRequestException.class)
                .extracting("field").isEqualTo("lot.configuration.applicable_challenges");
    }

    @Test
    void changedBoostModeReportsMissingAttemptsAtExactWirePath() throws Exception {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("boost")
                .itemType(ItemType.BOOST_XP).name("Boost")
                .defaultMultiplier(new BigDecimal("1.50"))
                .defaultBoostMode(BoostMode.TTL).defaultDurationMinutes(120).build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("boost"))
                .thenReturn(Optional.of(template));

        assertThatThrownBy(() -> validator.resolve(json("{\"template_id\":\"boost\","
                + "\"configuration\":{\"boost_mode\":\"PER_EXAM\","
                + "\"consumption_rule\":\"CONSUME_ON_PASS_ONLY\"}}")))
                .isInstanceOf(InvalidRequestException.class)
                .extracting("field").isEqualTo("lot.configuration.attempts");
    }

    @Test
    void explicitNullAndForeignFieldsAreRejected() throws Exception {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("shield")
                .itemType(ItemType.SHIELD).name("Shield").defaultCharges(2)
                .defaultApplicableChallenges(ChallengeApplicability.ALL).build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("shield"))
                .thenReturn(Optional.of(template));
        assertThatThrownBy(() -> validator.resolve(json("{\"template_id\":\"shield\",\"name\":null}")))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> validator.resolve(json("{\"template_id\":\"shield\","
                + "\"configuration\":{\"multiplier\":1.5}}")))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void malformedTemplateMultiplierRemainsServerFailureWhenBoostModeChanges() throws Exception {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("boost")
                .itemType(ItemType.BOOST_XP).name("Boost")
                .defaultMultiplier(new BigDecimal("1.05"))
                .defaultBoostMode(BoostMode.TTL).defaultDurationMinutes(120).build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("boost"))
                .thenReturn(Optional.of(template));

        assertThatThrownBy(() -> validator.resolve(json("{\"template_id\":\"boost\","
                + "\"configuration\":{\"boost_mode\":\"PER_EXAM\",\"attempts\":3,"
                + "\"consumption_rule\":\"CONSUME_ON_PASS_ONLY\"}}")))
                .isInstanceOf(IllegalStateException.class)
                .isNotInstanceOf(InvalidRequestException.class);
    }

    @Test
    void nullTemplateMultiplierRemainsServerFailureWhenBoostModeChanges() throws Exception {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("boost")
                .itemType(ItemType.BOOST_XP).name("Boost")
                .defaultBoostMode(BoostMode.TTL).defaultDurationMinutes(120).build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("boost"))
                .thenReturn(Optional.of(template));

        assertThatThrownBy(() -> validator.resolve(json("{\"template_id\":\"boost\","
                + "\"configuration\":{\"boost_mode\":\"PER_EXAM\",\"attempts\":3,"
                + "\"consumption_rule\":\"CONSUME_ON_PASS_ONLY\"}}")))
                .isInstanceOf(IllegalStateException.class)
                .isNotInstanceOf(InvalidRequestException.class);
    }

    @Test
    void lifeTemplateIsRejectedWithTheStableAuctionTypeCode() throws Exception {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("life")
                .itemType(ItemType.LIFE).name("Vida").defaultLivesGranted(1).build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("life"))
                .thenReturn(Optional.of(template));

        assertThatThrownBy(() -> validator.resolve(json("{\"template_id\":\"life\"}")))
                .isInstanceOf(AuctionOfferTypeNotAllowedException.class)
                .satisfies(error -> {
                    AuctionOfferTypeNotAllowedException rejected = (AuctionOfferTypeNotAllowedException) error;
                    assertThat(rejected.getField()).isEqualTo("lot.template_id");
                    assertThat(rejected.getCode()).isEqualTo(MarketErrorCode.MARKET_AUCTION_OFFER_TYPE_NOT_ALLOWED);
                });
    }

    @Test
    void unknownChangedBoostModeIsAClientErrorNotAServerFailure() throws Exception {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("boost")
                .itemType(ItemType.BOOST_XP).name("Boost")
                .defaultMultiplier(new BigDecimal("1.50"))
                .defaultBoostMode(BoostMode.TTL).defaultDurationMinutes(120).build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("boost"))
                .thenReturn(Optional.of(template));

        assertThatThrownBy(() -> validator.resolve(json("{\"template_id\":\"boost\","
                + "\"configuration\":{\"boost_mode\":\"FOREVER\"}}")))
                .isInstanceOf(InvalidRequestException.class)
                .extracting("field").isEqualTo("lot.configuration.boost_mode");
    }

    @Test
    void robotSkinTemplateIsRejectedWithTheStableAuctionTypeCode() throws Exception {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("tpl-skin-robot-gold")
                .itemType(ItemType.ROBOT_SKIN).name("Skin dorada").build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-skin-robot-gold"))
                .thenReturn(Optional.of(template));

        assertThatThrownBy(() -> validator.resolve(json("{\"template_id\":\"tpl-skin-robot-gold\"}")))
                .isInstanceOf(AuctionOfferTypeNotAllowedException.class)
                .satisfies(error -> assertThat(((AuctionOfferTypeNotAllowedException) error).getCode())
                        .isEqualTo(MarketErrorCode.MARKET_AUCTION_OFFER_TYPE_NOT_ALLOWED));
    }

    @Test
    void aiCreditsTemplateIsRejected() throws Exception {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("tpl-ai-credits")
                .itemType(ItemType.AI_CREDITS).name("Paquete AI").defaultCreditsQuantity(50).build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-ai-credits"))
                .thenReturn(Optional.of(template));

        assertThatThrownBy(() -> validator.resolve(json("{\"template_id\":\"tpl-ai-credits\"}")))
                .isInstanceOf(AuctionOfferTypeNotAllowedException.class)
                .satisfies(error -> {
                    AuctionOfferTypeNotAllowedException rejected = (AuctionOfferTypeNotAllowedException) error;
                    assertThat(rejected.getField()).isEqualTo("lot.template_id");
                    assertThat(rejected.getCode()).isEqualTo(MarketErrorCode.MARKET_AUCTION_OFFER_TYPE_NOT_ALLOWED);
                });
    }

    @Test
    void aiCreditsFromOfferRejectedWhenPolicyRejects() throws Exception {
        UUID orgId = UUID.randomUUID();
        String courseId = "course-1";
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder()
                .id(42L).organizationId(orgId).courseId(courseId)
                .templateId("tpl-ai-credits").customName("Creditos").customDescription("Desc")
                .itemType(ItemType.AI_CREDITS).creditsQuantity(50)
                .capacityPoolId(UUID.randomUUID()).build();
        when(offerRepository.findIncludingLegacyByIdAndCourseId(orgId, 42L, courseId))
                .thenReturn(Optional.of(offer));
        doThrow(new AuctionOfferTypeNotAllowedException("Auctions disabled"))
                .when(aiCreditsPolicy).requireAuctionable(ItemType.AI_CREDITS);

        assertThatThrownBy(() -> validator.resolve(orgId, courseId, json("{\"source_offer_id\":42}")))
                .isInstanceOf(AuctionOfferTypeNotAllowedException.class);
    }

    @Test
    void aiCreditsFromOfferRejectedWhenCapacityPoolMissing() throws Exception {
        UUID orgId = UUID.randomUUID();
        String courseId = "course-1";
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder()
                .id(42L).organizationId(orgId).courseId(courseId)
                .templateId("tpl-ai-credits").customName("Creditos").customDescription("Desc")
                .itemType(ItemType.AI_CREDITS).creditsQuantity(50)
                .capacityPoolId(null).build();
        when(offerRepository.findIncludingLegacyByIdAndCourseId(orgId, 42L, courseId))
                .thenReturn(Optional.of(offer));

        assertThatThrownBy(() -> validator.resolve(orgId, courseId, json("{\"source_offer_id\":42}")))
                .isInstanceOf(CatalogOfferInactiveException.class);
    }

    @Test
    void aiCreditsFromOfferAllowedWhenPolicyAndPoolPresent() throws Exception {
        UUID orgId = UUID.randomUUID();
        String courseId = "course-1";
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder()
                .id(42L).organizationId(orgId).courseId(courseId)
                .templateId("tpl-ai-credits").customName("Creditos").customDescription("Desc")
                .itemType(ItemType.AI_CREDITS).creditsQuantity(100)
                .capacityPoolId(poolId).build();
        when(offerRepository.findIncludingLegacyByIdAndCourseId(orgId, 42L, courseId))
                .thenReturn(Optional.of(offer));

        AuctionItemSnapshot snapshot = validator.resolve(orgId, courseId, json("{\"source_offer_id\":42}"));
        assertThat(snapshot.getItemType()).isEqualTo(ItemType.AI_CREDITS);
        assertThat(snapshot.getCreditsQuantity()).isEqualTo(100);
        assertThat(snapshot.getItemName()).isEqualTo("Creditos");
    }

    private void shieldTemplate() {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("shield")
                .itemType(ItemType.SHIELD).name("Shield").defaultCharges(2)
                .defaultApplicableChallenges(ChallengeApplicability.ALL).build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("shield")).thenReturn(Optional.of(template));
    }

    @Test
    void templateLotKeepsThePickedIcon() throws Exception {
        shieldTemplate();

        AuctionItemSnapshot lot = validator.resolve(json("{\"template_id\":\"shield\","
                + "\"icon_shape\":2,\"icon_variant\":\"emerald\"}"));

        assertThat(lot.getIconShape()).isEqualTo(2);
        assertThat(lot.getIconVariant()).isEqualTo("emerald");
    }

    @Test
    void templateLotRejectsAnInvalidIcon() throws Exception {
        shieldTemplate();

        assertThatThrownBy(() -> validator.resolve(json("{\"template_id\":\"shield\",\"icon_shape\":5}")))
                .isInstanceOfSatisfying(InvalidRequestException.class,
                        ex -> assertThat(ex.getField()).isEqualTo("lot.icon_shape"));
        assertThatThrownBy(() -> validator.resolve(json("{\"template_id\":\"shield\",\"icon_variant\":\"gold\"}")))
                .isInstanceOfSatisfying(InvalidRequestException.class,
                        ex -> assertThat(ex.getField()).isEqualTo("lot.icon_variant"));
        assertThatThrownBy(() -> validator.resolve(json("{\"template_id\":\"shield\",\"icon_shape\":\"2\"}")))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void templateLotAnswersAShapeBeyondIntAsOutOfRange() throws Exception {
        shieldTemplate();

        assertThatThrownBy(() -> validator.resolve(json("{\"template_id\":\"shield\",\"icon_shape\":9999999999}")))
                .isInstanceOfSatisfying(InvalidRequestException.class, ex -> {
                    assertThat(ex.getField()).isEqualTo("lot.icon_shape");
                    assertThat(ex.getFieldCode()).isEqualTo(MarketErrorCode.VALIDATION_OUT_OF_RANGE);
                });
    }

    @Test
    void offerLotIgnoresARequestedIcon() throws Exception {
        UUID orgId = UUID.randomUUID();
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder()
                .id(42L).organizationId(orgId).courseId("course-1")
                .templateId("shield").customName("Shield").customDescription("Desc")
                .itemType(ItemType.SHIELD).charges(1).applicableChallenges(ChallengeApplicability.ALL)
                .usableInExams(false).iconShape(3).iconVariant("amber").build();
        when(offerRepository.findIncludingLegacyByIdAndCourseId(orgId, 42L, "course-1"))
                .thenReturn(Optional.of(offer));

        AuctionItemSnapshot lot = validator.resolve(orgId, "course-1",
                json("{\"source_offer_id\":42,\"icon_shape\":1,\"icon_variant\":\"azure\"}"));

        assertThat(lot.getIconShape()).isEqualTo(3);
        assertThat(lot.getIconVariant()).isEqualTo("amber");
    }

    private void perExamBoostTemplate() {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("exam-boost")
                .itemType(ItemType.BOOST_XP).name("Exam boost")
                .defaultMultiplier(new BigDecimal("1.50")).defaultBoostMode(BoostMode.PER_EXAM)
                .defaultAttempts(3).defaultConsumptionRule(ConsumptionRule.CONSUME_ON_PASS_ONLY).build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("exam-boost")).thenReturn(Optional.of(template));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
        "shield|{\"charges\":99}|charges|99",
        "exam-boost|{\"attempts\":99}|attempts|99",
        "exam-boost|{\"multiplier\":10.00}|multiplier|10.00",
        "ttl-boost|{\"duration_minutes\":20160}|duration_minutes|20160"
    })
    @DisplayName("A lot override at the limit of its mechanic is accepted (tpi-market#450)")
    void lotOverrideAtTheLimitIsAccepted(String template, String configuration, String field, String value)
            throws Exception {
        stubTemplate(template);

        AuctionItemSnapshot lot = validator.resolve(json("{\"template_id\":\"" + template
                + "\",\"configuration\":" + configuration + "}"));

        Object actual = switch (field) {
            case "charges" -> lot.getCharges();
            case "attempts" -> lot.getAttempts();
            case "multiplier" -> lot.getMultiplier();
            case "duration_minutes" -> lot.getDurationMinutes();
            default -> throw new IllegalArgumentException("Unknown mechanic " + field);
        };
        assertThat(new BigDecimal(String.valueOf(actual))).isEqualByComparingTo(value);
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource(delimiter = '|', value = {
        "shield|{\"charges\":100}|lot.configuration.charges",
        "exam-boost|{\"attempts\":100}|lot.configuration.attempts",
        "exam-boost|{\"multiplier\":10.5}|lot.configuration.multiplier",
        "ttl-boost|{\"duration_minutes\":20161}|lot.configuration.duration_minutes"
    })
    @DisplayName("A lot override past the limit of its mechanic is rejected (tpi-market#450)")
    void lotOverridePastTheLimitIsRejected(String template, String configuration, String field) throws Exception {
        stubTemplate(template);

        assertThatThrownBy(() -> validator.resolve(json("{\"template_id\":\"" + template
                + "\",\"configuration\":" + configuration + "}")))
                .isInstanceOfSatisfying(InvalidRequestException.class, ex -> {
                    assertThat(ex.getField()).isEqualTo(field);
                    assertThat(ex.getFieldCode()).isEqualTo(MarketErrorCode.VALIDATION_OUT_OF_RANGE);
                });
    }

    private void stubTemplate(String template) {
        switch (template) {
            case "shield" -> shieldTemplate();
            case "exam-boost" -> perExamBoostTemplate();
            case "ttl-boost" -> ttlBoostTemplate();
            default -> throw new IllegalArgumentException("Unknown template " + template);
        }
    }

    @Test
    @DisplayName("A template multiplier above the limit is kept when the lot does not override it (tpi-market#450)")
    void inheritedMultiplierAboveTheLimitIsNotCheckedAgain() throws Exception {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("old-boost")
                .itemType(ItemType.BOOST_XP).name("Old boost")
                .defaultMultiplier(new BigDecimal("10.50")).defaultBoostMode(BoostMode.PER_EXAM)
                .defaultAttempts(3).defaultConsumptionRule(ConsumptionRule.CONSUME_ON_PASS_ONLY).build();
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("old-boost")).thenReturn(Optional.of(template));

        AuctionItemSnapshot lot = validator.resolve(json("{\"template_id\":\"old-boost\"}"));

        assertThat(lot.getMultiplier()).isEqualByComparingTo("10.50");
    }
}
