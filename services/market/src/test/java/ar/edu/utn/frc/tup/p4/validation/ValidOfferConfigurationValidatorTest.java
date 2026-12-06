package ar.edu.utn.frc.tup.p4.validation;

import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers every row of the D2 per-type required-field map for
 * {@link ValidOfferConfigurationValidator}, plain {@link Validator}, no Spring context.
 */
class ValidOfferConfigurationValidatorTest {

    /**
     * Shared validator factory for the test class.
     */
    private static ValidatorFactory factory;

    /**
     * Plain Bean Validation validator under test.
     */
    private static Validator validator;

    /**
     * Builds the validator factory once for the whole test class.
     */
    @BeforeAll
    static void setUpValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    /**
     * Releases the validator factory after the test class finishes.
     */
    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    private CatalogOfferPublishDto.CatalogOfferPublishDtoBuilder baseDto() {
        return CatalogOfferPublishDto.builder()
                .templateId("tpl-base")
                .customName("Oferta de prueba")
                .coinPrice(100);
    }

    @Test
    @DisplayName("SHIELD completo no produce violaciones de configuración")
    void shieldCompleteHasNoConfigurationViolations() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.SHIELD)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(2)
                        .applicableChallenges(ChallengeApplicability.ALL)
                        .usableInExams(true)
                        .build())
                .build();

        Set<ConstraintViolation<CatalogOfferPublishDto>> violations = validator.validate(dto);

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("SHIELD sin charges reporta configuration.charges")
    void shieldMissingChargesReportsField() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.SHIELD)
                .configuration(OfferConfigurationRequestDto.builder()
                        .applicableChallenges(ChallengeApplicability.ALL)
                        .usableInExams(true)
                        .build())
                .build();

        Set<String> paths = fieldPaths(validator.validate(dto));

        assertEquals(Set.of("configuration.charges"), paths);
    }

    @Test
    @DisplayName("SHIELD sin applicableChallenges reporta configuration.applicableChallenges")
    void shieldMissingApplicableChallengesReportsField() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.SHIELD)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(2)
                        .usableInExams(true)
                        .build())
                .build();

        Set<String> paths = fieldPaths(validator.validate(dto));

        assertEquals(Set.of("configuration.applicableChallenges"), paths);
    }

    @Test
    @DisplayName("SHIELD sin ambos campos reporta las dos violaciones combinadas")
    void shieldMissingBothFieldsReportsBothCombined() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.SHIELD)
                .configuration(OfferConfigurationRequestDto.builder().usableInExams(true).build())
                .build();

        Set<String> paths = fieldPaths(validator.validate(dto));

        assertEquals(Set.of("configuration.charges", "configuration.applicableChallenges"), paths);
    }

    @Test
    @DisplayName("SHIELD sin usableInExams reporta configuration.usableInExams")
    void shieldMissingExamEligibilityReportsField() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.SHIELD)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(2)
                        .applicableChallenges(ChallengeApplicability.ALL)
                        .build())
                .build();

        assertEquals(Set.of("configuration.usableInExams"), fieldPaths(validator.validate(dto)));
    }

    @Test
    @DisplayName("BOOST_XP TTL completo no produce violaciones")
    void boostXpTtlCompleteHasNoViolations() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.BOOST_XP)
                .configuration(OfferConfigurationRequestDto.builder()
                        .multiplier(new BigDecimal("1.5"))
                        .boostMode(BoostMode.TTL)
                        .durationMinutes(60)
                        .build())
                .build();

        assertTrue(validator.validate(dto).isEmpty());
    }

    @Test
    @DisplayName("BOOST_COINS con alcance y elegibilidad de examen no produce violaciones")
    void boostWithScopeAndExamEligibilityHasNoViolations() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.BOOST_COINS)
                .configuration(OfferConfigurationRequestDto.builder()
                        .multiplier(new BigDecimal("1.5"))
                        .boostMode(BoostMode.PER_EXAM)
                        .attempts(2)
                        .consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                        .applicableChallenges(ChallengeApplicability.THEORETICAL_ONLY)
                        .usableInExams(false)
                        .build())
                .build();

        assertTrue(validator.validate(dto).isEmpty());
    }

    @Test
    @DisplayName("BOOST_XP TTL sin durationMinutes reporta configuration.durationMinutes")
    void boostXpTtlMissingDurationReportsField() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.BOOST_XP)
                .configuration(OfferConfigurationRequestDto.builder()
                        .multiplier(new BigDecimal("1.5"))
                        .boostMode(BoostMode.TTL)
                        .build())
                .build();

        Set<String> paths = fieldPaths(validator.validate(dto));

        assertEquals(Set.of("configuration.durationMinutes"), paths);
    }

    @Test
    @DisplayName("BOOST_XP PER_EXAM completo no produce violaciones")
    void boostXpPerExamCompleteHasNoViolations() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.BOOST_XP)
                .configuration(OfferConfigurationRequestDto.builder()
                        .multiplier(new BigDecimal("1.5"))
                        .boostMode(BoostMode.PER_EXAM)
                        .attempts(3)
                        .consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                        .build())
                .build();

        assertTrue(validator.validate(dto).isEmpty());
    }

    @Test
    @DisplayName("BOOST_XP PER_EXAM sin consumptionRule reporta configuration.consumptionRule")
    void boostXpPerExamMissingConsumptionRuleReportsField() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.BOOST_XP)
                .configuration(OfferConfigurationRequestDto.builder()
                        .multiplier(new BigDecimal("1.5"))
                        .boostMode(BoostMode.PER_EXAM)
                        .attempts(3)
                        .build())
                .build();

        Set<String> paths = fieldPaths(validator.validate(dto));

        assertEquals(Set.of("configuration.consumptionRule"), paths);
    }

    @Test
    @DisplayName("BOOST_XP PER_EXAM sin attempts reporta configuration.attempts")
    void boostXpPerExamMissingAttemptsReportsField() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.BOOST_XP)
                .configuration(OfferConfigurationRequestDto.builder()
                        .multiplier(new BigDecimal("1.5"))
                        .boostMode(BoostMode.PER_EXAM)
                        .consumptionRule(ConsumptionRule.CONSUME_ON_PASS_ONLY)
                        .build())
                .build();

        Set<String> paths = fieldPaths(validator.validate(dto));

        assertEquals(Set.of("configuration.attempts"), paths);
    }

    @Test
    @DisplayName("BOOST_XP sin boostMode reporta solo configuration.boostMode, sin campos dependientes")
    void boostXpMissingBoostModeReportsOnlyBoostMode() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.BOOST_XP)
                .configuration(OfferConfigurationRequestDto.builder()
                        .multiplier(new BigDecimal("1.5"))
                        .build())
                .build();

        Set<String> paths = fieldPaths(validator.validate(dto));

        assertEquals(Set.of("configuration.boostMode"), paths);
    }

    @Test
    @DisplayName("BOOST_XP sin multiplier reporta configuration.multiplier")
    void boostXpMissingMultiplierReportsField() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.BOOST_XP)
                .configuration(OfferConfigurationRequestDto.builder()
                        .boostMode(BoostMode.TTL)
                        .durationMinutes(30)
                        .build())
                .build();

        Set<String> paths = fieldPaths(validator.validate(dto));

        assertEquals(Set.of("configuration.multiplier"), paths);
    }

    @Test
    @DisplayName("BOOST_COINS PER_EXAM completo no produce violaciones (paridad de tipo)")
    void boostCoinsPerExamCompleteHasNoViolations() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.BOOST_COINS)
                .configuration(OfferConfigurationRequestDto.builder()
                        .multiplier(new BigDecimal("2.0"))
                        .boostMode(BoostMode.PER_EXAM)
                        .attempts(2)
                        .consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                        .build())
                .build();

        assertTrue(validator.validate(dto).isEmpty());
    }

    @Test
    @DisplayName("LIFE completo no produce violaciones")
    void lifeCompleteHasNoViolations() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.LIFE)
                .configuration(OfferConfigurationRequestDto.builder()
                        .livesGranted(1)
                        .build())
                .build();

        assertTrue(validator.validate(dto).isEmpty());
    }

    @Test
    @DisplayName("LIFE sin livesGranted reporta configuration.livesGranted")
    void lifeMissingLivesGrantedReportsField() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.LIFE)
                .configuration(OfferConfigurationRequestDto.builder().build())
                .build();

        Set<String> paths = fieldPaths(validator.validate(dto));

        assertEquals(Set.of("configuration.livesGranted"), paths);
    }

    @Test
    @DisplayName("AI_CREDITS completo con múltiplo de 10 no produce violaciones")
    void aiCreditsCompleteHasNoViolations() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.AI_CREDITS)
                .configuration(OfferConfigurationRequestDto.builder()
                        .creditsQuantity(50)
                        .build())
                .build();

        assertTrue(validator.validate(dto).isEmpty());
    }

    @Test
    @DisplayName("AI_CREDITS sin creditsQuantity reporta configuration.creditsQuantity")
    void aiCreditsMissingCreditsQuantityReportsField() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.AI_CREDITS)
                .configuration(OfferConfigurationRequestDto.builder().build())
                .build();

        Set<String> paths = fieldPaths(validator.validate(dto));

        assertEquals(Set.of("configuration.creditsQuantity"), paths);
    }

    @Test
    @DisplayName("AI_CREDITS con creditsQuantity no múltiplo de 10 reporta configuration.creditsQuantity")
    void aiCreditsNotMultipleOfTenReportsField() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.AI_CREDITS)
                .configuration(OfferConfigurationRequestDto.builder()
                        .creditsQuantity(55)
                        .build())
                .build();

        Set<String> paths = fieldPaths(validator.validate(dto));

        assertEquals(Set.of("configuration.creditsQuantity"), paths);
    }

    @Test
    @DisplayName("AI_CREDITS con campos de otros tipos reporta los campos ajenos")
    void aiCreditsWithForeignFieldsReportsFields() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.AI_CREDITS)
                .configuration(OfferConfigurationRequestDto.builder()
                        .creditsQuantity(50)
                        .charges(2)
                        .livesGranted(1)
                        .build())
                .build();

        Set<String> paths = fieldPaths(validator.validate(dto));

        assertEquals(Set.of("configuration.charges", "configuration.livesGranted"), paths);
    }

    @Test
    @DisplayName("SHIELD con creditsQuantity reporta configuration.creditsQuantity")
    void shieldWithCreditsQuantityReportsField() {
        CatalogOfferPublishDto dto = baseDto()
                .itemType(ItemType.SHIELD)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(2)
                        .applicableChallenges(ChallengeApplicability.ALL)
                        .usableInExams(true)
                        .creditsQuantity(50)
                        .build())
                .build();

        Set<String> paths = fieldPaths(validator.validate(dto));

        assertEquals(Set.of("configuration.creditsQuantity"), paths);
    }

    private Set<String> fieldPaths(Set<ConstraintViolation<CatalogOfferPublishDto>> violations) {
        return violations.stream()
                .map(v -> v.getPropertyPath().toString())
                .collect(Collectors.toSet());
    }
}
