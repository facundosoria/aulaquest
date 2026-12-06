package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Seeds demo catalog offerings, only with the {@code dev} profile
 * (never in {@code prod}, US-9727 T02).
 */
@Component
@Profile(ProfileEnvironmentGuard.DEV_PROFILE)
@RequiredArgsConstructor
public class CatalogDataInitializer implements CommandLineRunner {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(CatalogDataInitializer.class);

    /**
     * Target sample course identifier.
     */
    public static final String SAMPLE_COURSE_ID = "COURSE_PROG4_2026";

    /**
     * Required organization placeholder for the development catalog seed.
     */
    @Value("${spring.flyway.placeholders.dev_organization_id}")
    private String seedOrganizationId;

    /**
     * Separate course identifier for testing cohort isolation.
     */
    public static final String OTHER_COURSE_ID = "COURSE_OTHER_9999";

    /**
     * Repository for storing initial catalog offers.
     */
    private final CourseCatalogOfferRepository offerRepository;

    /**
     * {@inheritDoc}
     */
    @Override
    public void run(String... args) {
        UUID organizationId = UUID.fromString(seedOrganizationId);
        LocalDateTime now = LocalDateTime.now();
        if (offerRepository.count() == 0) {
            List<CourseCatalogOfferEntity> baseOffers = buildBaseOffers(now, organizationId);
            offerRepository.saveAll(baseOffers);
            LOGGER.info("[SEED] Base catalog offers loaded for dev profile ({} items).",
                    baseOffers.size());
        }

        if (!offerRepository.existsByCourseIdAndTemplateId(SAMPLE_COURSE_ID, "ITEM-PLACEHOLDER-1")) {
            List<CourseCatalogOfferEntity> placeholderOffers = buildPlaceholderOffers(now, organizationId);
            offerRepository.saveAll(placeholderOffers);
            LOGGER.info("[SEED] Accounting placeholder offers seeded for {} ({} items).",
                    SAMPLE_COURSE_ID, placeholderOffers.size());
        }
    }

    /**
     * Builds the standard baseline catalog offerings.
     *
     * @param now timestamp to record creation and updates
     * @param organizationId organization the seeded offers belong to
     * @return list of base catalog offer entities
     */
    private List<CourseCatalogOfferEntity> buildBaseOffers(LocalDateTime now, UUID organizationId) {
        CourseCatalogOfferEntity shield = CourseCatalogOfferEntity.builder()
                .organizationId(organizationId)
                .courseId(SAMPLE_COURSE_ID)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Rúnico de Laboratorio")
                .customDescription("Absorbe hasta 2 fallos de pruebas en ejercicios prácticos de programación.")
                .coinPrice(350)
                .totalStock(10)
                .availableStock(10)
                .active(true)
                .deleted(false)
                .charges(2)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .usableInExams(true)
                .createdAt(now)
                .updatedAt(now)
                .build();

        CourseCatalogOfferEntity xpBoost = CourseCatalogOfferEntity.builder()
                .organizationId(organizationId)
                .courseId(SAMPLE_COURSE_ID)
                .templateId("tpl-boost-xp")
                .itemType(ItemType.BOOST_XP)
                .customName("Elixir de Sabiduría (XP x1.5)")
                .customDescription("Multiplica por 1.50 los puntos de experiencia obtenidos durante 2 horas.")
                .coinPrice(400)
                .totalStock(null)
                .availableStock(null)
                .active(true)
                .deleted(false)
                .multiplier(new BigDecimal("1.50"))
                .boostMode(BoostMode.TTL)
                .durationMinutes(120)
                .applicableChallenges(ChallengeApplicability.ALL)
                .usableInExams(true)
                .createdAt(now)
                .updatedAt(now)
                .build();

        CourseCatalogOfferEntity coinBoost = CourseCatalogOfferEntity.builder()
                .organizationId(organizationId)
                .courseId(SAMPLE_COURSE_ID)
                .templateId("tpl-boost-coins")
                .itemType(ItemType.BOOST_COINS)
                .customName("Imán de Monedas Doble (x2.0)")
                .customDescription("Duplica las monedas recibidas al aprobar los próximos 3 desafíos prácticos.")
                .coinPrice(300)
                .totalStock(5)
                .availableStock(5)
                .active(true)
                .deleted(false)
                .multiplier(new BigDecimal("2.00"))
                .boostMode(BoostMode.PER_EXAM)
                .attempts(3)
                .consumptionRule(ConsumptionRule.CONSUME_ON_PASS_ONLY)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .usableInExams(true)
                .createdAt(now)
                .updatedAt(now)
                .build();

        CourseCatalogOfferEntity lifePotion = CourseCatalogOfferEntity.builder()
                .organizationId(organizationId)
                .courseId(SAMPLE_COURSE_ID)
                .templateId("tpl-life-potion")
                .itemType(ItemType.LIFE)
                .customName("Poción de Reanimación")
                .customDescription("Restaura 1 vida para continuar intentando desafíos del curso.")
                .coinPrice(500)
                .totalStock(null)
                .availableStock(null)
                .active(true)
                .deleted(false)
                .livesGranted(1)
                .createdAt(now)
                .updatedAt(now)
                .build();

        CourseCatalogOfferEntity inactiveOffer = CourseCatalogOfferEntity.builder()
                .organizationId(organizationId)
                .courseId(SAMPLE_COURSE_ID)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Prototipo Oculto")
                .customDescription("Oferta desactivada de prueba: no debe aparecer en la vitrina del alumno.")
                .coinPrice(999)
                .totalStock(2)
                .availableStock(2)
                .active(false)
                .deleted(false)
                .charges(1)
                .applicableChallenges(ChallengeApplicability.ALL)
                .usableInExams(true)
                .createdAt(now)
                .updatedAt(now)
                .build();

        CourseCatalogOfferEntity otherCourseOffer = CourseCatalogOfferEntity.builder()
                .organizationId(organizationId)
                .courseId(OTHER_COURSE_ID)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo de Otro Curso")
                .customDescription("Oferta de otro curso: no debe ser accesible desde COURSE_PROG4_2026.")
                .coinPrice(200)
                .totalStock(1)
                .availableStock(1)
                .active(true)
                .deleted(false)
                .charges(1)
                .applicableChallenges(ChallengeApplicability.ALL)
                .usableInExams(true)
                .createdAt(now)
                .updatedAt(now)
                .build();

        return List.of(shield, xpBoost, coinBoost, lifePotion, inactiveOffer, otherCourseOffer);
    }

    /**
     * Builds the agreed placeholder catalog items for Accounting integration
     * (DEC-009).
     *
     * @param now timestamp to record creation and updates
     * @param organizationId organization the seeded offers belong to
     * @return list of placeholder catalog offer entities
     */
    private List<CourseCatalogOfferEntity> buildPlaceholderOffers(LocalDateTime now, UUID organizationId) {
        CourseCatalogOfferEntity placeholder1 = CourseCatalogOfferEntity.builder()
                .organizationId(organizationId)
                .courseId(SAMPLE_COURSE_ID)
                .templateId("ITEM-PLACEHOLDER-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Protector (Placeholder 1)")
                .customDescription("Ítem de prueba acordado con Accounting: absorbe hasta 1 fallo de prueba.")
                .coinPrice(150)
                .totalStock(100)
                .availableStock(100)
                .active(true)
                .deleted(false)
                .charges(1)
                .applicableChallenges(ChallengeApplicability.ALL)
                .usableInExams(true)
                .createdAt(now)
                .updatedAt(now)
                .build();

        CourseCatalogOfferEntity placeholder2 = CourseCatalogOfferEntity.builder()
                .organizationId(organizationId)
                .courseId(SAMPLE_COURSE_ID)
                .templateId("ITEM-PLACEHOLDER-2")
                .itemType(ItemType.BOOST_XP)
                .customName("Multiplicador XP (Placeholder 2)")
                .customDescription("Ítem de prueba acordado con Accounting: boost x1.50 de experiencia durante 1 hora.")
                .coinPrice(200)
                .totalStock(100)
                .availableStock(100)
                .active(true)
                .deleted(false)
                .multiplier(new BigDecimal("1.50"))
                .boostMode(BoostMode.TTL)
                .durationMinutes(60)
                .applicableChallenges(ChallengeApplicability.ALL)
                .usableInExams(true)
                .createdAt(now)
                .updatedAt(now)
                .build();

        CourseCatalogOfferEntity placeholder3 = CourseCatalogOfferEntity.builder()
                .organizationId(organizationId)
                .courseId(SAMPLE_COURSE_ID)
                .templateId("ITEM-PLACEHOLDER-3")
                .itemType(ItemType.BOOST_COINS)
                .customName("Moneda de la Suerte (Placeholder 3)")
                .customDescription("Ítem de prueba acordado con Accounting: duplica monedas en los próximos 3 exámenes.")
                .coinPrice(250)
                .totalStock(100)
                .availableStock(100)
                .active(true)
                .deleted(false)
                .multiplier(new BigDecimal("2.00"))
                .boostMode(BoostMode.PER_EXAM)
                .attempts(3)
                .consumptionRule(ConsumptionRule.CONSUME_ON_PASS_ONLY)
                .applicableChallenges(ChallengeApplicability.ALL)
                .usableInExams(true)
                .createdAt(now)
                .updatedAt(now)
                .build();

        return List.of(placeholder1, placeholder2, placeholder3);
    }
}
