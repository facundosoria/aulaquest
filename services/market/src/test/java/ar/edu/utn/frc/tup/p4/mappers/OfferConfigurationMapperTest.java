package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.storefront.OfferConfigurationDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Direct unit tests for {@link OfferConfigurationMapper#applyConfiguration}: the per-type
 * field-copy switch (D2). Every existing test in {@code CourseCatalogManageServiceTest} mocks
 * this mapper, so these are the only tests exercising the real write-direction logic.
 */
class OfferConfigurationMapperTest {

    private final OfferConfigurationMapper mapper = new OfferConfigurationMapper();

    @Test
    @DisplayName("toDto(offer): the store's effect summaries, with the multiplier as the database stores it")
    void toDtoFromOfferShouldBuildTheStoreSummaries() {
        assertEquals("Absorbe hasta 3 fallos (Solo quizzes teóricos)", mapper.toDto(offer(ItemType.SHIELD)
                .charges(3).applicableChallenges(ChallengeApplicability.THEORETICAL_ONLY).build()).getEffectSummary());
        assertEquals("Absorbe hasta 1 fallo (Todos los desafíos)",
                mapper.toDto(offer(ItemType.SHIELD).build()).getEffectSummary());
        assertEquals("Multiplica XP x2 (Duración: 120 min)", mapper.toDto(offer(ItemType.BOOST_XP)
                .multiplier(new BigDecimal("2.00")).boostMode(BoostMode.TTL).durationMinutes(120).build()).getEffectSummary());
        assertEquals("Multiplica XP x1 (Duración: 60 min)", mapper.toDto(offer(ItemType.BOOST_XP)
                .boostMode(BoostMode.TTL).build()).getEffectSummary());
        assertEquals("Multiplica Monedas x1,5 (Válido por 2 intentos)", mapper.toDto(offer(ItemType.BOOST_COINS)
                .multiplier(new BigDecimal("1.50")).boostMode(BoostMode.PER_EXAM).attempts(2).build()).getEffectSummary());
        assertEquals("Multiplica Monedas x1 (Efecto estándar)",
                mapper.toDto(offer(ItemType.BOOST_COINS).build()).getEffectSummary());
        assertEquals("Restaura +2 vidas para desafíos",
                mapper.toDto(offer(ItemType.LIFE).livesGranted(2).build()).getEffectSummary());
        assertEquals("", mapper.toDto(CourseCatalogOfferEntity.builder().build()).getEffectSummary());
        assertNull(mapper.toDto((CourseCatalogOfferEntity) null));
    }

    @Test
    @DisplayName("toDto: fallos, vidas, intentos y créditos van en singular con 1 y en plural con 2 o más")
    void toDtoShouldUseSingularOnlyForOne() {
        assertEquals("Absorbe hasta 1 fallo (Todos los desafíos)",
                mapper.toDto(offer(ItemType.SHIELD).charges(1).build()).getEffectSummary());
        assertEquals("Absorbe hasta 2 fallos (Todos los desafíos)",
                mapper.toDto(offer(ItemType.SHIELD).charges(2).build()).getEffectSummary());
        assertEquals("Restaura +1 vida para desafíos",
                mapper.toDto(offer(ItemType.LIFE).livesGranted(1).build()).getEffectSummary());
        assertEquals("Restaura +2 vidas para desafíos",
                mapper.toDto(offer(ItemType.LIFE).livesGranted(2).build()).getEffectSummary());
        assertEquals("Multiplica XP x2 (Válido por 1 intento)", mapper.toDto(offer(ItemType.BOOST_XP)
                .multiplier(new BigDecimal("2.00")).boostMode(BoostMode.PER_EXAM).attempts(1).build()).getEffectSummary());
        assertEquals("Multiplica XP x2 (Válido por 2 intentos)", mapper.toDto(offer(ItemType.BOOST_XP)
                .multiplier(new BigDecimal("2.00")).boostMode(BoostMode.PER_EXAM).attempts(2).build()).getEffectSummary());
        assertEquals("1 crédito de IA",
                mapper.toDto(offer(ItemType.AI_CREDITS).creditsQuantity(1).build()).getEffectSummary());
        assertEquals("50 créditos de IA",
                mapper.toDto(offer(ItemType.AI_CREDITS).creditsQuantity(50).build()).getEffectSummary());
    }

    @Test
    @DisplayName("toDto: el multiplicador con la scale 2 de la base sale sin ceros finales y con coma")
    void toDtoShouldFormatTheMultiplierWithoutTrailingZeros() {
        assertEquals("Multiplica XP x2 (Duración: 120 min)", mapper.toDto(offer(ItemType.BOOST_XP)
                .multiplier(new BigDecimal("2.00")).boostMode(BoostMode.TTL).durationMinutes(120).build()).getEffectSummary());
        assertEquals("Multiplica XP x1,5 (Duración: 120 min)", mapper.toDto(offer(ItemType.BOOST_XP)
                .multiplier(new BigDecimal("1.50")).boostMode(BoostMode.TTL).durationMinutes(120).build()).getEffectSummary());
        assertEquals("Multiplica Monedas x1,25 (Duración: 60 min)", mapper.toDto(offer(ItemType.BOOST_COINS)
                .multiplier(new BigDecimal("1.25")).boostMode(BoostMode.TTL).build()).getEffectSummary());
        assertEquals("Multiplica Monedas x2 (Duración: 60 min)", mapper.toDto(offer(ItemType.BOOST_COINS)
                .multiplier(new BigDecimal("2.00")).boostMode(BoostMode.TTL).build()).getEffectSummary());
    }

    @Test
    @DisplayName("toDto(copy): la copia del cofre usa el mismo texto singular y multiplicador que la tienda")
    void toDtoFromCopyShouldUseTheSameFormat() {
        assertEquals("Restaura +1 vida para desafíos",
                mapper.toDto(copy(ItemType.LIFE).livesGranted(1).build()).getEffectSummary());
        assertEquals("Multiplica Monedas x1,5 (Válido por 1 intento)", mapper.toDto(copy(ItemType.BOOST_COINS)
                .multiplier(new BigDecimal("1.50")).boostMode(BoostMode.PER_EXAM).attempts(1).build()).getEffectSummary());
    }

    @Test
    @DisplayName("toDto(copy): an offer and its frozen copy give the same configuration (US-12003 T02)")
    void toDtoFromCopyShouldMatchTheOffer() {
        assertSameConfiguration(offer(ItemType.SHIELD).charges(3)
                        .applicableChallenges(ChallengeApplicability.ALL).build(),
                copy(ItemType.SHIELD).charges(3).applicableChallenges(ChallengeApplicability.ALL)
                        .usableInExams(false).build());
        assertSameConfiguration(offer(ItemType.BOOST_XP).multiplier(new BigDecimal("2.0")).boostMode(BoostMode.TTL)
                        .durationMinutes(90).applicableChallenges(ChallengeApplicability.ALL).usableInExams(true)
                        .build(),
                copy(ItemType.BOOST_XP).multiplier(new BigDecimal("2.0")).boostMode(BoostMode.TTL)
                        .durationMinutes(90).applicableChallenges(ChallengeApplicability.ALL).usableInExams(true)
                        .build());
        assertSameConfiguration(offer(ItemType.BOOST_COINS).multiplier(new BigDecimal("1.5"))
                        .boostMode(BoostMode.PER_EXAM).attempts(3).consumptionRule(ConsumptionRule.CONSUME_ON_PASS_ONLY)
                        .applicableChallenges(ChallengeApplicability.THEORETICAL_ONLY).usableInExams(false).build(),
                copy(ItemType.BOOST_COINS).multiplier(new BigDecimal("1.5")).boostMode(BoostMode.PER_EXAM).attempts(3)
                        .consumptionRule(ConsumptionRule.CONSUME_ON_PASS_ONLY)
                        .applicableChallenges(ChallengeApplicability.THEORETICAL_ONLY).usableInExams(false).build());
        assertSameConfiguration(offer(ItemType.LIFE).livesGranted(2).build(),
                copy(ItemType.LIFE).livesGranted(2).build());
        assertEquals("Restaura +2 vidas para desafíos",
                mapper.toDto(copy(ItemType.LIFE).livesGranted(2).build()).getEffectSummary());
        assertNull(mapper.toDto((AuctionItemSnapshot) null));
    }

    private void assertSameConfiguration(CourseCatalogOfferEntity offer, AuctionItemSnapshot copy) {
        assertEquals(mapper.toDto(offer), mapper.toDto(copy));
    }

    private static CourseCatalogOfferEntity.CourseCatalogOfferEntityBuilder offer(ItemType type) {
        return CourseCatalogOfferEntity.builder().itemType(type);
    }

    private static AuctionItemSnapshot.AuctionItemSnapshotBuilder copy(ItemType type) {
        return AuctionItemSnapshot.builder().itemType(type).itemName("Copia");
    }

    @Test
    @DisplayName("applyConfiguration: SHIELD copies charges/applicableChallenges only")
    void applyConfigurationShouldCopyShieldOwnedFieldsOnly() {
        CourseCatalogOfferEntity entity = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).itemType(ItemType.SHIELD).build();
        OfferConfigurationRequestDto configuration = OfferConfigurationRequestDto.builder()
                .charges(3)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .multiplier(new BigDecimal("2.0"))
                .boostMode(BoostMode.TTL)
                .durationMinutes(30)
                .attempts(5)
                .consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                .livesGranted(2)
                .build();

        mapper.applyConfiguration(entity, configuration);

        assertEquals(3, entity.getCharges());
        assertEquals(ChallengeApplicability.PRACTICAL_ONLY, entity.getApplicableChallenges());
        assertNull(entity.getMultiplier());
        assertNull(entity.getBoostMode());
        assertNull(entity.getDurationMinutes());
        assertNull(entity.getAttempts());
        assertNull(entity.getConsumptionRule());
        assertNull(entity.getLivesGranted());
    }

    @Test
    @DisplayName("applyConfiguration: BOOST_XP/TTL copies multiplier/boostMode/durationMinutes only")
    void applyConfigurationShouldCopyBoostXpTtlOwnedFieldsOnly() {
        CourseCatalogOfferEntity entity = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).itemType(ItemType.BOOST_XP).build();
        OfferConfigurationRequestDto configuration = OfferConfigurationRequestDto.builder()
                .charges(1)
                .applicableChallenges(ChallengeApplicability.ALL)
                .multiplier(new BigDecimal("1.5"))
                .boostMode(BoostMode.TTL)
                .durationMinutes(45)
                .attempts(7)
                .consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                .livesGranted(4)
                .build();

        mapper.applyConfiguration(entity, configuration);

        assertEquals(new BigDecimal("1.5"), entity.getMultiplier());
        assertEquals(BoostMode.TTL, entity.getBoostMode());
        assertEquals(45, entity.getDurationMinutes());
        assertNull(entity.getAttempts());
        assertNull(entity.getConsumptionRule());
        assertNull(entity.getCharges());
        assertEquals(ChallengeApplicability.ALL, entity.getApplicableChallenges());
        assertNull(entity.getLivesGranted());
    }

    @Test
    @DisplayName("applyConfiguration: a boost keeps the professor's scope and exam eligibility")
    void applyConfigurationShouldCopyBoostScopeAndExamEligibility() {
        CourseCatalogOfferEntity entity = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .itemType(ItemType.BOOST_COINS).build();
        OfferConfigurationRequestDto configuration = OfferConfigurationRequestDto.builder()
                .multiplier(new BigDecimal("1.5"))
                .boostMode(BoostMode.PER_EXAM)
                .attempts(2)
                .consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .usableInExams(false)
                .build();

        mapper.applyConfiguration(entity, configuration);

        assertEquals(ChallengeApplicability.PRACTICAL_ONLY, entity.getApplicableChallenges());
        assertFalse(entity.isUsableInExams());
    }

    @Test
    @DisplayName("applyConfiguration: a boost without scope nor exam flag stores ALL and usable in exams")
    void applyConfigurationShouldDefaultBoostScopeAndExamEligibility() {
        CourseCatalogOfferEntity entity = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .itemType(ItemType.BOOST_XP).build();
        OfferConfigurationRequestDto configuration = OfferConfigurationRequestDto.builder()
                .multiplier(new BigDecimal("2.0"))
                .boostMode(BoostMode.TTL)
                .durationMinutes(30)
                .build();

        mapper.applyConfiguration(entity, configuration);

        assertEquals(ChallengeApplicability.ALL, entity.getApplicableChallenges());
        assertTrue(entity.isUsableInExams());
    }

    @Test
    @DisplayName("toDto: a boost returns its scope and exam eligibility, and the summary names a limited scope")
    void toDtoShouldReturnBoostScopeAndExamEligibility() {
        OfferConfigurationDto scoped = mapper.toDto(offer(ItemType.BOOST_XP).multiplier(new BigDecimal("1.50"))
                .boostMode(BoostMode.PER_EXAM).attempts(2)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY).usableInExams(false).build());
        assertEquals(ChallengeApplicability.PRACTICAL_ONLY, scoped.getApplicableChallenges());
        assertEquals(Boolean.FALSE, scoped.getUsableInExams());
        assertEquals("Multiplica XP x1,5 (Válido por 2 intentos · Solo ejercicios prácticos)",
                scoped.getEffectSummary());

        OfferConfigurationDto all = mapper.toDto(offer(ItemType.BOOST_COINS).multiplier(new BigDecimal("2.00"))
                .boostMode(BoostMode.TTL).durationMinutes(30)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        assertEquals(Boolean.TRUE, all.getUsableInExams());
        assertEquals("Multiplica Monedas x2 (Duración: 30 min)", all.getEffectSummary());

        OfferConfigurationDto copy = mapper.toDto(copy(ItemType.BOOST_XP).multiplier(new BigDecimal("2.00"))
                .boostMode(BoostMode.TTL).durationMinutes(30)
                .applicableChallenges(ChallengeApplicability.THEORETICAL_ONLY).usableInExams(true).build());
        assertEquals(ChallengeApplicability.THEORETICAL_ONLY, copy.getApplicableChallenges());
        assertEquals(Boolean.TRUE, copy.getUsableInExams());

        assertNull(mapper.toDto(offer(ItemType.LIFE).livesGranted(1).build()).getUsableInExams());
    }

    @Test
    @DisplayName("applyConfiguration: BOOST_XP/PER_EXAM copies multiplier/boostMode/attempts/consumptionRule only")
    void applyConfigurationShouldCopyBoostXpPerExamOwnedFieldsOnly() {
        CourseCatalogOfferEntity entity = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).itemType(ItemType.BOOST_XP).build();
        OfferConfigurationRequestDto configuration = OfferConfigurationRequestDto.builder()
                .multiplier(new BigDecimal("3.0"))
                .boostMode(BoostMode.PER_EXAM)
                .durationMinutes(99)
                .attempts(4)
                .consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                .build();

        mapper.applyConfiguration(entity, configuration);

        assertEquals(new BigDecimal("3.0"), entity.getMultiplier());
        assertEquals(BoostMode.PER_EXAM, entity.getBoostMode());
        assertEquals(4, entity.getAttempts());
        assertEquals(ConsumptionRule.ALWAYS_CONSUME, entity.getConsumptionRule());
        assertNull(entity.getDurationMinutes());
    }

    @Test
    @DisplayName("applyConfiguration: BOOST_COINS/TTL copies multiplier/boostMode/durationMinutes only")
    void applyConfigurationShouldCopyBoostCoinsTtlOwnedFieldsOnly() {
        CourseCatalogOfferEntity entity = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).itemType(ItemType.BOOST_COINS).build();
        OfferConfigurationRequestDto configuration = OfferConfigurationRequestDto.builder()
                .multiplier(new BigDecimal("2.5"))
                .boostMode(BoostMode.TTL)
                .durationMinutes(20)
                .attempts(9)
                .consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                .build();

        mapper.applyConfiguration(entity, configuration);

        assertEquals(new BigDecimal("2.5"), entity.getMultiplier());
        assertEquals(BoostMode.TTL, entity.getBoostMode());
        assertEquals(20, entity.getDurationMinutes());
        assertNull(entity.getAttempts());
        assertNull(entity.getConsumptionRule());
    }

    @Test
    @DisplayName("applyConfiguration: BOOST_COINS/PER_EXAM copies multiplier/boostMode/attempts/consumptionRule only")
    void applyConfigurationShouldCopyBoostCoinsPerExamOwnedFieldsOnly() {
        CourseCatalogOfferEntity entity = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).itemType(ItemType.BOOST_COINS).build();
        OfferConfigurationRequestDto configuration = OfferConfigurationRequestDto.builder()
                .multiplier(new BigDecimal("1.1"))
                .boostMode(BoostMode.PER_EXAM)
                .durationMinutes(15)
                .attempts(2)
                .consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                .build();

        mapper.applyConfiguration(entity, configuration);

        assertEquals(new BigDecimal("1.1"), entity.getMultiplier());
        assertEquals(BoostMode.PER_EXAM, entity.getBoostMode());
        assertEquals(2, entity.getAttempts());
        assertEquals(ConsumptionRule.ALWAYS_CONSUME, entity.getConsumptionRule());
        assertNull(entity.getDurationMinutes());
    }

    @Test
    @DisplayName("applyConfiguration: LIFE copies livesGranted only")
    void applyConfigurationShouldCopyLifeOwnedFieldsOnly() {
        CourseCatalogOfferEntity entity = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).itemType(ItemType.LIFE).build();
        OfferConfigurationRequestDto configuration = OfferConfigurationRequestDto.builder()
                .charges(1)
                .applicableChallenges(ChallengeApplicability.ALL)
                .multiplier(new BigDecimal("1.0"))
                .boostMode(BoostMode.TTL)
                .durationMinutes(10)
                .livesGranted(3)
                .build();

        mapper.applyConfiguration(entity, configuration);

        assertEquals(3, entity.getLivesGranted());
        assertNull(entity.getCharges());
        assertNull(entity.getApplicableChallenges());
        assertNull(entity.getMultiplier());
        assertNull(entity.getBoostMode());
        assertNull(entity.getDurationMinutes());
    }

    @Test
    @DisplayName("applyConfiguration: no-op when entity, configuration or itemType is null")
    void applyConfigurationShouldNoOpOnNullArguments() {
        OfferConfigurationRequestDto configuration = OfferConfigurationRequestDto.builder().charges(1).build();
        CourseCatalogOfferEntity entityWithoutType = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).build();

        mapper.applyConfiguration(null, configuration);
        mapper.applyConfiguration(entityWithoutType, null);
        mapper.applyConfiguration(entityWithoutType, configuration);

        assertNull(entityWithoutType.getCharges());
    }
}
