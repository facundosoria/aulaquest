package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.goals.GoalRewardItemDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.RewardItemTypeNotAllowedException;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.goals.GoalRewardItemSnapshot;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link GoalRewardItemResolver} (D27, D28, US-9465).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("GoalRewardItemResolver: copy reward items from catalog offers or base templates")
class GoalRewardItemResolverTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String OTHER_COURSE_ID = "COURSE_OTHER_2026";

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private BaseTemplateRepository templateRepository;

    private ObjectMapper objectMapper;
    private GoalRewardItemResolver resolver;

    @BeforeEach
    void setUp() {
        this.objectMapper = RestWire.requestMapper();
        this.resolver = new GoalRewardItemResolver(offerRepository, templateRepository, objectMapper);
    }

    private CourseCatalogOfferEntity buildSampleShieldOffer(Long id, String courseId) {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .courseId(courseId)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Rúnico de Examen")
                .customDescription("Absorbe fallos en parciales")
                .charges(3)
                .usableInExams(true)
                .iconShape(1)
                .iconVariant("amber")
                .applicableChallenges(ChallengeApplicability.ALL)
                .active(true)
                .deleted(false)
                .totalStock(10)
                .availableStock(10)
                .unitsSold(0)
                .build();
    }

    private CourseCatalogOfferEntity buildSampleBoostOffer(Long id, String courseId, BoostMode mode) {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .courseId(courseId)
                .templateId("tpl-boost-xp")
                .itemType(ItemType.BOOST_XP)
                .customName("Poción de Experiencia")
                .customDescription("Multiplica XP obtenida")
                .multiplier(new BigDecimal("1.50"))
                .boostMode(mode)
                .durationMinutes(mode == BoostMode.TTL ? 60 : null)
                .attempts(mode == BoostMode.PER_EXAM ? 2 : null)
                .consumptionRule(mode == BoostMode.PER_EXAM ? ConsumptionRule.ALWAYS_CONSUME : null)
                .active(true)
                .deleted(false)
                .build();
    }

    private BaseTemplateEntity buildSampleShieldTemplate(String templateId) {
        return BaseTemplateEntity.builder()
                .id(1L)
                .templateId(templateId)
                .itemType(ItemType.SHIELD)
                .name("Escudo Base")
                .description("Plantilla de escudo protector")
                .defaultCharges(1)
                .defaultApplicableChallenges(ChallengeApplicability.ALL)
                .defaultUsableInExams(true)
                .active(true)
                .deleted(false)
                .build();
    }

    private BaseTemplateEntity buildSampleBoostTemplate(String templateId) {
        return BaseTemplateEntity.builder()
                .id(2L)
                .templateId(templateId)
                .itemType(ItemType.BOOST_COINS)
                .name("Multiplicador de Monedas")
                .description("Plantilla de boost de monedas")
                .defaultMultiplier(new BigDecimal("2.00"))
                .defaultBoostMode(BoostMode.PER_EXAM)
                .defaultAttempts(3)
                .defaultConsumptionRule(ChallengeApplicability.ALL != null ? ConsumptionRule.ALWAYS_CONSUME : null)
                .active(true)
                .deleted(false)
                .build();
    }

    @Nested
    @DisplayName("General argument validations")
    class GeneralArgumentValidationTests {

        @Test
        @DisplayName("Rejects null or blank courseId")
        void rejectsNullOrBlankCourseId() {
            GoalRewardItemDto dto = GoalRewardItemDto.builder().sourceOfferId(1L).build();

            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, null, dto))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("El identificador del curso no puede ser nulo o vacío");

            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, "   ", dto))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("El identificador del curso no puede ser nulo o vacío");
        }

        @Test
        @DisplayName("Rejects null reward item DTO")
        void rejectsNullDto() {
            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, null))
                    .isInstanceOf(GoalInvalidParametersException.class)
                    .satisfies(ex -> {
                        GoalInvalidParametersException gex = (GoalInvalidParametersException) ex;
                        assertThat(gex.getErrors()).anyMatch(e -> e.getField().equals("reward_item"));
                    });
        }

        @Test
        @DisplayName("Rejects when neither sourceOfferId nor templateId is specified")
        void rejectsMissingBothSourceOfferAndTemplate() {
            GoalRewardItemDto dto = GoalRewardItemDto.builder().build();

            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto))
                    .isInstanceOf(GoalInvalidParametersException.class)
                    .hasMessageContaining(GoalRewardItemResolver.MSG_SOURCE_OR_TEMPLATE_REQUIRED);
        }

        @Test
        @DisplayName("Rejects when both sourceOfferId and templateId are specified simultaneously")
        void rejectsBothSourceOfferAndTemplateProvided() {
            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .sourceOfferId(5L)
                    .templateId("tpl-shield-base")
                    .build();

            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto))
                    .isInstanceOf(GoalInvalidParametersException.class)
                    .hasMessageContaining(GoalRewardItemResolver.MSG_MUTUALLY_EXCLUSIVE);
        }
    }

    @Nested
    @DisplayName("Resolving from source offer (D27)")
    class SourceOfferResolutionTests {

        @Test
        @DisplayName("Successfully copies SHIELD offer to goal reward item snapshot")
        void resolvesShieldOfferSuccessfully() {
            CourseCatalogOfferEntity offer = buildSampleShieldOffer(10L, COURSE_ID);
            when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 10L, COURSE_ID))
                    .thenReturn(Optional.of(offer));

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .sourceOfferId(10L)
                    .build();

            GoalRewardItemSnapshot snapshot = resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto);

            assertThat(snapshot.sourceOfferId()).isEqualTo(10L);
            assertThat(snapshot.templateId()).isEqualTo("tpl-shield-base");
            assertThat(snapshot.itemType()).isEqualTo(ItemType.SHIELD);
            assertThat(snapshot.itemName()).isEqualTo("Escudo Rúnico de Examen");
            assertThat(snapshot.itemDescription()).isEqualTo("Absorbe fallos en parciales");
            assertThat(snapshot.iconShape()).isEqualTo(1);
            assertThat(snapshot.iconVariant()).isEqualTo("amber");
            assertThat(snapshot.itemConfiguration())
                    .contains("\"charges\":3")
                    .contains("\"applicable_challenges\":\"ALL\",\"usable_in_exams\":true")
                    .doesNotContain("multiplier", "duration_minutes", "attempts", "lives_granted");
        }

        @Test
        @DisplayName("Successfully copies PER_EXAM BOOST offer to goal reward item snapshot")
        void resolvesPerExamBoostOfferSuccessfully() {
            CourseCatalogOfferEntity offer = buildSampleBoostOffer(20L, COURSE_ID, BoostMode.PER_EXAM);
            when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 20L, COURSE_ID))
                    .thenReturn(Optional.of(offer));

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .sourceOfferId(20L)
                    .build();

            GoalRewardItemSnapshot snapshot = resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto);

            assertThat(snapshot.sourceOfferId()).isEqualTo(20L);
            assertThat(snapshot.templateId()).isEqualTo("tpl-boost-xp");
            assertThat(snapshot.itemType()).isEqualTo(ItemType.BOOST_XP);
            assertThat(snapshot.itemName()).isEqualTo("Poción de Experiencia");
            assertThat(snapshot.itemConfiguration())
                    .contains("\"multiplier\":1.5")
                    .contains("\"boost_mode\":\"PER_EXAM\"")
                    .contains("\"attempts\":2")
                    .contains("\"consumption_rule\":\"ALWAYS_CONSUME\"")
                    .doesNotContain("duration_minutes", "charges");
        }

        @Test
        @DisplayName("A boost copied from an offer keeps the offer's scope and exam eligibility")
        void copiesTheBoostOfferScopeAndExamEligibility() {
            CourseCatalogOfferEntity offer = buildSampleBoostOffer(21L, COURSE_ID, BoostMode.PER_EXAM);
            offer.setApplicableChallenges(ChallengeApplicability.PRACTICAL_ONLY);
            offer.setUsableInExams(false);
            when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 21L, COURSE_ID))
                    .thenReturn(Optional.of(offer));

            GoalRewardItemSnapshot snapshot = resolver.resolve(TestOrganizations.ORG_A, COURSE_ID,
                    GoalRewardItemDto.builder().sourceOfferId(21L).build());

            assertThat(snapshot.itemConfiguration())
                    .contains("\"applicable_challenges\":\"PRACTICAL_ONLY\"")
                    .contains("\"usable_in_exams\":false");
        }

        @Test
        @DisplayName("Throws 404 CatalogOfferNotFoundException when offer does not exist")
        void throws404WhenOfferNotFound() {
            when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 999L, COURSE_ID))
                    .thenReturn(Optional.empty());

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .sourceOfferId(999L)
                    .build();

            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto))
                    .isInstanceOf(CatalogOfferNotFoundException.class)
                    .hasMessageContaining("999");
        }

        @Test
        @DisplayName("Throws 404 CatalogOfferNotFoundException when offer belongs to another course")
        void throws404WhenOfferBelongsToAnotherCourse() {
            when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 10L, COURSE_ID))
                    .thenReturn(Optional.empty());

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .sourceOfferId(10L)
                    .build();

            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto))
                    .isInstanceOf(CatalogOfferNotFoundException.class)
                    .hasMessageContaining("10");
        }

        @Test
        @DisplayName("Throws 404 CatalogOfferNotFoundException when offer is soft-deleted")
        void throws404WhenOfferIsDeleted() {
            CourseCatalogOfferEntity deletedOffer = buildSampleShieldOffer(10L, COURSE_ID);
            deletedOffer.setDeleted(true);

            when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 10L, COURSE_ID))
                    .thenReturn(Optional.of(deletedOffer));

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .sourceOfferId(10L)
                    .build();

            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto))
                    .isInstanceOf(CatalogOfferNotFoundException.class)
                    .hasMessageContaining("10");
        }

        @Test
        @DisplayName("Throws 400 RewardItemTypeNotAllowedException when source offer is LIFE (D28)")
        void throws400WhenSourceOfferIsLife() {
            CourseCatalogOfferEntity lifeOffer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(30L)
                    .courseId(COURSE_ID)
                    .templateId("tpl-life")
                    .itemType(ItemType.LIFE)
                    .customName("Poción de Vida")
                    .livesGranted(1)
                    .active(true)
                    .deleted(false)
                    .build();

            when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 30L, COURSE_ID))
                    .thenReturn(Optional.of(lifeOffer));

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .sourceOfferId(30L)
                    .build();

            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto))
                    .isInstanceOf(RewardItemTypeNotAllowedException.class)
                    .hasMessageContaining("LIFE");
        }

        @Test
        @DisplayName("Throws 400 RewardItemTypeNotAllowedException when source offer is TTL boost (D28)")
        void throws400WhenSourceOfferIsTtlBoost() {
            CourseCatalogOfferEntity ttlOffer = buildSampleBoostOffer(40L, COURSE_ID, BoostMode.TTL);

            when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 40L, COURSE_ID))
                    .thenReturn(Optional.of(ttlOffer));

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .sourceOfferId(40L)
                    .build();

            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto))
                    .isInstanceOf(RewardItemTypeNotAllowedException.class)
                    .hasMessageContaining("PER_EXAM");
        }

        @Test
        @DisplayName("Editing or soft-deleting source offer after creating goal does not alter copy (DoD)")
        void modifyingOrDeletingSourceOfferDoesNotAffectGoalCopy() {
            CourseCatalogOfferEntity offer = buildSampleShieldOffer(10L, COURSE_ID);
            when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 10L, COURSE_ID))
                    .thenReturn(Optional.of(offer));

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .sourceOfferId(10L)
                    .build();

            GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .courseId(COURSE_ID)
                    .title("Meta comunitaria")
                    .build();

            // Resolve and apply snapshot to goal
            resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto).applyTo(goal);

            assertThat(goal.getSourceOfferId()).isEqualTo(10L);
            assertThat(goal.getItemName()).isEqualTo("Escudo Rúnico de Examen");
            assertThat(goal.getItemDescription()).isEqualTo("Absorbe fallos en parciales");
            assertThat(goal.getItemConfiguration()).contains("\"charges\":3");

            // Mutate the original catalog offer entity
            offer.setCustomName("Nombre Cambiado En Oferta");
            offer.setCustomDescription("Descripción cambiada");
            offer.setCharges(99);
            offer.setIconShape(4);
            offer.setIconVariant("azure");
            offer.setDeleted(true);
            offer.setActive(false);

            // Assert that the goal entity's copied fields are completely unchanged
            assertThat(goal.getSourceOfferId()).isEqualTo(10L);
            assertThat(goal.getItemName()).isEqualTo("Escudo Rúnico de Examen");
            assertThat(goal.getItemDescription()).isEqualTo("Absorbe fallos en parciales");
            assertThat(goal.getItemConfiguration()).contains("\"charges\":3");
            assertThat(goal.getItemConfiguration()).doesNotContain("99");
            assertThat(goal.getIconShape()).isEqualTo(1);
            assertThat(goal.getIconVariant()).isEqualTo("amber");
            assertThat(goal.getDeleted()).isNotEqualTo(Boolean.TRUE);
        }
    }

    @Nested
    @DisplayName("Resolving from base template (D27)")
    class BaseTemplateResolutionTests {

        @Test
        @DisplayName("Successfully curates SHIELD from base template with custom name and configuration")
        void resolvesShieldTemplateWithCustomParametersSuccessfully() {
            BaseTemplateEntity template = buildSampleShieldTemplate("tpl-shield-base");
            when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-shield-base"))
                    .thenReturn(Optional.of(template));

            OfferConfigurationRequestDto config = OfferConfigurationRequestDto.builder()
                    .charges(2)
                    .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                    .usableInExams(true)
                    .build();

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .templateId("tpl-shield-base")
                    .itemType(ItemType.SHIELD)
                    .customName("Escudo Práctico")
                    .customDescription("Protege solo en prácticos")
                    .configuration(config)
                    .build();

            GoalRewardItemSnapshot snapshot = resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto);

            assertThat(snapshot.sourceOfferId()).isNull();
            assertThat(snapshot.templateId()).isEqualTo("tpl-shield-base");
            assertThat(snapshot.itemType()).isEqualTo(ItemType.SHIELD);
            assertThat(snapshot.itemName()).isEqualTo("Escudo Práctico");
            assertThat(snapshot.itemDescription()).isEqualTo("Protege solo en prácticos");
            assertThat(snapshot.iconShape()).isEqualTo(2);
            assertThat(snapshot.iconVariant()).isEqualTo("default");
            assertThat(snapshot.itemConfiguration())
                    .contains("\"charges\":2")
                    .contains("\"applicable_challenges\":\"PRACTICAL_ONLY\",\"usable_in_exams\":true");
        }

        @Test
        @DisplayName("Uses the picked icon of a template item and rejects an invalid one")
        void usesThePickedIconOfATemplateItem() {
            BaseTemplateEntity template = buildSampleShieldTemplate("tpl-shield-base");
            when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-shield-base"))
                    .thenReturn(Optional.of(template));
            OfferConfigurationRequestDto config = OfferConfigurationRequestDto.builder()
                    .charges(2).applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build();
            GoalRewardItemDto.GoalRewardItemDtoBuilder base = GoalRewardItemDto.builder()
                    .templateId("tpl-shield-base").itemType(ItemType.SHIELD)
                    .customName("Escudo").customDescription("Desc").configuration(config);

            GoalRewardItemSnapshot snapshot = resolver.resolve(TestOrganizations.ORG_A, COURSE_ID,
                    base.iconShape(4).iconVariant("crimson").build());

            assertThat(snapshot.iconShape()).isEqualTo(4);
            assertThat(snapshot.iconVariant()).isEqualTo("crimson");
            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID,
                    base.iconShape(5).iconVariant("crimson").build()))
                    .isInstanceOf(GoalInvalidParametersException.class);
            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID,
                    base.iconShape(1).iconVariant("gold").build()))
                    .isInstanceOf(GoalInvalidParametersException.class);
        }

        @Test
        @DisplayName("Falls back to template defaults for name and description when omitted in DTO")
        void fallsBackToTemplateNameAndDescriptionWhenOmitted() {
            BaseTemplateEntity template = buildSampleShieldTemplate("tpl-shield-base");
            when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-shield-base"))
                    .thenReturn(Optional.of(template));

            OfferConfigurationRequestDto config = OfferConfigurationRequestDto.builder()
                    .charges(1)
                    .applicableChallenges(ChallengeApplicability.ALL)
                    .usableInExams(true)
                    .build();

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .templateId("tpl-shield-base")
                    .configuration(config)
                    .build();

            GoalRewardItemSnapshot snapshot = resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto);

            assertThat(snapshot.itemName()).isEqualTo("Escudo Base");
            assertThat(snapshot.itemDescription()).isEqualTo("Plantilla de escudo protector");
            assertThat(snapshot.itemType()).isEqualTo(ItemType.SHIELD);
        }

        @Test
        @DisplayName("Successfully curates PER_EXAM BOOST from template with valid configuration")
        void resolvesPerExamBoostFromTemplateSuccessfully() {
            BaseTemplateEntity template = buildSampleBoostTemplate("tpl-boost-coins");
            when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-boost-coins"))
                    .thenReturn(Optional.of(template));

            OfferConfigurationRequestDto config = OfferConfigurationRequestDto.builder()
                    .multiplier(new BigDecimal("2.50"))
                    .boostMode(BoostMode.PER_EXAM)
                    .attempts(4)
                    .consumptionRule(ConsumptionRule.CONSUME_ON_PASS_ONLY)
                    .build();

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .templateId("tpl-boost-coins")
                    .itemType(ItemType.BOOST_COINS)
                    .customName("Mega Monedas")
                    .configuration(config)
                    .build();

            GoalRewardItemSnapshot snapshot = resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto);

            assertThat(snapshot.templateId()).isEqualTo("tpl-boost-coins");
            assertThat(snapshot.itemType()).isEqualTo(ItemType.BOOST_COINS);
            assertThat(snapshot.itemName()).isEqualTo("Mega Monedas");
            assertThat(snapshot.iconShape()).isEqualTo(3);
            assertThat(snapshot.iconVariant()).isEqualTo("default");
            assertThat(snapshot.itemConfiguration())
                    .contains("\"multiplier\":2.5")
                    .contains("\"boost_mode\":\"PER_EXAM\"")
                    .contains("\"attempts\":4")
                    .contains("\"consumption_rule\":\"CONSUME_ON_PASS_ONLY\"")
                    .contains("\"applicable_challenges\":\"ALL\"")
                    .contains("\"usable_in_exams\":true");
        }

        @Test
        @DisplayName("A template boost keeps the scope and exam eligibility the professor chose")
        void keepsTheChosenBoostScopeFromTemplate() {
            BaseTemplateEntity template = buildSampleBoostTemplate("tpl-boost-coins");
            when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-boost-coins"))
                    .thenReturn(Optional.of(template));
            OfferConfigurationRequestDto config = OfferConfigurationRequestDto.builder()
                    .multiplier(new BigDecimal("1.50"))
                    .boostMode(BoostMode.PER_EXAM)
                    .attempts(2)
                    .consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                    .applicableChallenges(ChallengeApplicability.THEORETICAL_ONLY)
                    .usableInExams(false)
                    .build();

            GoalRewardItemSnapshot snapshot = resolver.resolve(TestOrganizations.ORG_A, COURSE_ID,
                    GoalRewardItemDto.builder().templateId("tpl-boost-coins").itemType(ItemType.BOOST_COINS)
                            .customName("Monedas teóricas").configuration(config).build());

            assertThat(snapshot.itemConfiguration())
                    .contains("\"applicable_challenges\":\"THEORETICAL_ONLY\"")
                    .contains("\"usable_in_exams\":false");
        }

        @Test
        @DisplayName("Throws 400 GoalInvalidParametersException when template is not found or inactive")
        void throws400WhenTemplateNotFoundOrInactive() {
            when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-missing"))
                    .thenReturn(Optional.empty());

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .templateId("tpl-missing")
                    .build();

            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto))
                    .isInstanceOf(GoalInvalidParametersException.class)
                    .satisfies(ex -> {
                        GoalInvalidParametersException gex = (GoalInvalidParametersException) ex;
                        assertThat(gex.getErrors()).anyMatch(e -> e.getField().equals("reward_item.template_id"));
                    });
        }

        @Test
        @DisplayName("Throws 400 GoalInvalidParametersException when itemType does not match template")
        void throws400WhenItemTypeDoesNotMatchTemplate() {
            BaseTemplateEntity template = buildSampleShieldTemplate("tpl-shield-base");
            when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-shield-base"))
                    .thenReturn(Optional.of(template));

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .templateId("tpl-shield-base")
                    .itemType(ItemType.BOOST_XP)
                    .build();

            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto))
                    .isInstanceOf(GoalInvalidParametersException.class)
                    .satisfies(ex -> {
                        GoalInvalidParametersException gex = (GoalInvalidParametersException) ex;
                        assertThat(gex.getErrors()).anyMatch(e -> e.getField().equals("reward_item.item_type"));
                    });
        }

        @Test
        @DisplayName("Throws 400 RewardItemTypeNotAllowedException when template is LIFE (D28)")
        void throws400WhenTemplateIsLife() {
            BaseTemplateEntity lifeTemplate = BaseTemplateEntity.builder()
                    .id(5L)
                    .templateId("tpl-life")
                    .itemType(ItemType.LIFE)
                    .name("Vida Base")
                    .active(true)
                    .deleted(false)
                    .build();

            when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-life"))
                    .thenReturn(Optional.of(lifeTemplate));

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .templateId("tpl-life")
                    .itemType(ItemType.LIFE)
                    .build();

            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto))
                    .isInstanceOf(RewardItemTypeNotAllowedException.class)
                    .hasMessageContaining("LIFE");
        }

        @Test
        @DisplayName("Throws 400 RewardItemTypeNotAllowedException when template boost has TTL mode (D28)")
        void throws400WhenTemplateBoostHasTtlMode() {
            BaseTemplateEntity boostTemplate = buildSampleBoostTemplate("tpl-boost-coins");
            when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-boost-coins"))
                    .thenReturn(Optional.of(boostTemplate));

            OfferConfigurationRequestDto config = OfferConfigurationRequestDto.builder()
                    .multiplier(new BigDecimal("1.50"))
                    .boostMode(BoostMode.TTL)
                    .durationMinutes(60)
                    .build();

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .templateId("tpl-boost-coins")
                    .configuration(config)
                    .build();

            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto))
                    .isInstanceOf(RewardItemTypeNotAllowedException.class)
                    .hasMessageContaining("PER_EXAM");
        }

        @Test
        @DisplayName("Throws 400 GoalInvalidParametersException when configuration object is null")
        void throws400WhenConfigurationIsNull() {
            BaseTemplateEntity template = buildSampleShieldTemplate("tpl-shield-base");
            when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-shield-base"))
                    .thenReturn(Optional.of(template));

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .templateId("tpl-shield-base")
                    .configuration(null)
                    .build();

            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto))
                    .isInstanceOf(GoalInvalidParametersException.class)
                    .satisfies(ex -> {
                        GoalInvalidParametersException gex = (GoalInvalidParametersException) ex;
                        assertThat(gex.getErrors()).anyMatch(e -> e.getField().equals("reward_item.configuration"));
                    });
        }

        @Test
        @DisplayName("Throws 400 GoalInvalidParametersException when SHIELD configuration is incomplete")
        void throws400WhenShieldConfigurationIsIncomplete() {
            BaseTemplateEntity template = buildSampleShieldTemplate("tpl-shield-base");
            when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-shield-base"))
                    .thenReturn(Optional.of(template));

            // Missing applicableChallenges
            OfferConfigurationRequestDto config = OfferConfigurationRequestDto.builder()
                    .charges(2)
                    .build();

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .templateId("tpl-shield-base")
                    .configuration(config)
                    .build();

            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto))
                    .isInstanceOf(GoalInvalidParametersException.class)
                    .satisfies(ex -> {
                        GoalInvalidParametersException gex = (GoalInvalidParametersException) ex;
                        assertThat(gex.getErrors())
                                .anyMatch(e -> e.getField().equals("reward_item.configuration.applicable_challenges"));
                    });
        }

        @Test
        @DisplayName("Throws 400 GoalInvalidParametersException when PER_EXAM boost is missing attempts or rule")
        void throws400WhenPerExamBoostIsIncomplete() {
            BaseTemplateEntity template = buildSampleBoostTemplate("tpl-boost-coins");
            when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-boost-coins"))
                    .thenReturn(Optional.of(template));

            // Missing attempts and consumptionRule
            OfferConfigurationRequestDto config = OfferConfigurationRequestDto.builder()
                    .multiplier(new BigDecimal("1.50"))
                    .boostMode(BoostMode.PER_EXAM)
                    .build();

            GoalRewardItemDto dto = GoalRewardItemDto.builder()
                    .templateId("tpl-boost-coins")
                    .configuration(config)
                    .build();

            assertThatThrownBy(() -> resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, dto))
                    .isInstanceOf(GoalInvalidParametersException.class)
                    .satisfies(ex -> {
                        GoalInvalidParametersException gex = (GoalInvalidParametersException) ex;
                        assertThat(gex.getErrors())
                                .anyMatch(e -> e.getField().equals("reward_item.configuration.attempts"))
                                .anyMatch(e -> e.getField().equals("reward_item.configuration.consumption_rule"));
                    });
        }
    }
}
