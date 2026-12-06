package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link BaseTemplateDataLoader}.
 */
@ExtendWith(MockitoExtension.class)
class BaseTemplateDataLoaderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String[] SEED_TEMPLATE_IDS =
            {"tpl-shield-base", "tpl-boost-xp", "tpl-boost-coins", "tpl-life-potion", "tpl-ai-credits",
                    "tpl-skin-robot-red", "tpl-skin-robot-silver", "tpl-skin-robot-gold"};

    @Mock
    private BaseTemplateRepository baseTemplateRepository;

    @Captor
    private ArgumentCaptor<List<BaseTemplateEntity>> savedCaptor;

    @Captor
    private ArgumentCaptor<Collection<String>> templateIdsCaptor;

    private BaseTemplateDataLoader loader;

    @BeforeEach
    void setUp() {
        loader = new BaseTemplateDataLoader(baseTemplateRepository, MAPPER);
        useSeed(new ClassPathResource("seed/base-templates.json"));
    }

    @Test
    @DisplayName("Empty repository: loads the four platform templates from the seed file")
    void loadsFourTemplatesWhenRepositoryIsEmpty() {
        givenExisting();

        loader.run();

        verify(baseTemplateRepository).saveAll(savedCaptor.capture());
        assertThat(savedCaptor.getValue())
                .extracting(BaseTemplateEntity::getItemType)
                .containsExactlyInAnyOrder(ItemType.SHIELD, ItemType.BOOST_XP, ItemType.BOOST_COINS, ItemType.LIFE, ItemType.AI_CREDITS,
                        ItemType.ROBOT_SKIN, ItemType.ROBOT_SKIN, ItemType.ROBOT_SKIN);
    }

    @Test
    @DisplayName("Existing templates are resolved with a single query for every seed templateId")
    void resolvesExistingTemplatesWithSingleQuery() {
        givenExisting();

        loader.run();

        verify(baseTemplateRepository).findByTemplateIdIn(templateIdsCaptor.capture());
        verify(baseTemplateRepository).saveAll(any());
        verifyNoMoreInteractions(baseTemplateRepository);
        assertThat(templateIdsCaptor.getValue())
                .containsExactlyInAnyOrder(SEED_TEMPLATE_IDS);
    }

    @Test
    @DisplayName("Every template already exists: nothing is saved")
    void savesNothingWhenAllTemplatesExist() {
        givenExisting(SEED_TEMPLATE_IDS);

        loader.run();

        verify(baseTemplateRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("Only one template is missing: only that one is saved")
    void savesOnlyMissingTemplates() {
        givenExisting("tpl-shield-base", "tpl-boost-xp", "tpl-boost-coins", "tpl-ai-credits",
                "tpl-skin-robot-red", "tpl-skin-robot-silver", "tpl-skin-robot-gold");

        loader.run();

        verify(baseTemplateRepository).saveAll(savedCaptor.capture());
        assertThat(savedCaptor.getValue())
                .extracting(BaseTemplateEntity::getTemplateId)
                .containsExactly("tpl-life-potion");
    }

    @Test
    @DisplayName("Seed file gives every template its display data and a default price")
    void seedFileDefinesDisplayDataForEachTemplate() {
        givenExisting();

        loader.run();

        verify(baseTemplateRepository).saveAll(savedCaptor.capture());
        assertThat(savedCaptor.getValue()).allSatisfy(template -> {
            assertThat(template.getName()).isNotBlank();
            assertThat(template.getDescription()).isNotBlank();
            assertThat(template.getIcon()).isNotBlank();
            assertThat(template.getDefaultCoinPrice()).isPositive();
        });
        assertThat(findByType(savedCaptor.getValue(), ItemType.LIFE).getIcon()).isEqualTo("heart-flask");
    }

    @Test
    @DisplayName("Seed boosts start for every challenge and usable in exams")
    void seedBoostsDefaultToAllChallengesAndExams() {
        givenExisting();

        loader.run();

        verify(baseTemplateRepository).saveAll(savedCaptor.capture());
        for (ItemType boost : List.of(ItemType.BOOST_XP, ItemType.BOOST_COINS)) {
            BaseTemplateEntity template = findByType(savedCaptor.getValue(), boost);
            assertThat(template.getDefaultApplicableChallenges()).isEqualTo(ChallengeApplicability.ALL);
            assertThat(template.isDefaultUsableInExams()).isTrue();
        }
    }

    @ParameterizedTest(name = "complete {0} template is accepted")
    @EnumSource(ItemType.class)
    @DisplayName("A template with every default its item type needs is accepted")
    void acceptsCompleteTemplateOfEachType(ItemType type) {
        useSeed(json(validTemplate("tpl-ok", type)));
        givenExisting();

        loader.run();

        verify(baseTemplateRepository).saveAll(any());
    }

    @ParameterizedTest(name = "{0} without {1} is rejected")
    @CsvSource({
            "SHIELD, defaultCharges",
            "SHIELD, defaultApplicableChallenges",
            "BOOST_XP, defaultMultiplier",
            "BOOST_XP, defaultBoostMode",
            "BOOST_XP, defaultDurationMinutes",
            "BOOST_XP, defaultApplicableChallenges",
            "BOOST_COINS, defaultApplicableChallenges",
            "BOOST_COINS, defaultAttempts",
            "BOOST_COINS, defaultConsumptionRule",
            "LIFE, defaultLivesGranted",
            "AI_CREDITS, defaultCreditsQuantity"
    })
    @DisplayName("A template missing a default required by its item type is rejected")
    void rejectsTemplateMissingTypeDefault(ItemType type, String field) {
        ObjectNode template = validTemplate("tpl-incomplete", type);
        template.remove(field);
        useSeed(json(template));

        assertThatThrownBy(() -> loader.run())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("tpl-incomplete")
                .hasMessageContaining("defaults required for " + type + " are missing")
                .hasMessageContaining(field);
        verify(baseTemplateRepository, never()).saveAll(any());
    }

    @ParameterizedTest(name = "{1} = {2} is rejected")
    @CsvSource({
            "SHIELD, defaultCoinPrice, -1",
            "SHIELD, defaultCoinPrice, 0",
            "SHIELD, defaultCharges, -2",
            "BOOST_XP, defaultDurationMinutes, 0",
            "BOOST_COINS, defaultAttempts, -3",
            "LIFE, defaultLivesGranted, 0"
    })
    @DisplayName("Zero or negative numeric defaults are rejected")
    void rejectsNonPositiveDefaults(ItemType type, String field, int value) {
        useSeed(json(validTemplate("tpl-bad", type).put(field, value)));

        assertThatThrownBy(() -> loader.run())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("tpl-bad")
                .hasMessageContaining(field + " must be greater than zero");
        verify(baseTemplateRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("AI credits default above the maximum is rejected")
    void rejectsCreditsQuantityAboveMaximum() {
        useSeed(json(validTemplate("tpl-too-many-credits", ItemType.AI_CREDITS)
                .put("defaultCreditsQuantity", CourseCatalogOfferEntity.MAX_CREDITS_QUANTITY + 10)));

        assertThatThrownBy(() -> loader.run())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("tpl-too-many-credits")
                .hasMessageContaining("defaultCreditsQuantity must be at most");
        verify(baseTemplateRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("Multiplier below x1.10 is rejected")
    void rejectsMultiplierBelowMinimum() {
        useSeed(json(validTemplate("tpl-weak-boost", ItemType.BOOST_XP)
                .put("defaultMultiplier", new BigDecimal("1.05"))));

        assertThatThrownBy(() -> loader.run())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("tpl-weak-boost")
                .hasMessageContaining("defaultMultiplier");
    }

    @Test
    @DisplayName("Multiplier of exactly x1.10 is accepted")
    void acceptsMinimumMultiplier() {
        useSeed(json(validTemplate("tpl-min-boost", ItemType.BOOST_XP)
                .put("defaultMultiplier", new BigDecimal("1.10"))));
        givenExisting();

        loader.run();

        verify(baseTemplateRepository).saveAll(any());
    }

    @Test
    @DisplayName("Duplicated templateId in the seed file is rejected")
    void rejectsDuplicatedTemplateId() {
        useSeed(json(validTemplate("tpl-dup", ItemType.LIFE), validTemplate("tpl-dup", ItemType.LIFE)));

        assertThatThrownBy(() -> loader.run())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("tpl-dup")
                .hasMessageContaining("duplicated");
    }

    @Test
    @DisplayName("Template without item type is rejected")
    void rejectsTemplateWithoutItemType() {
        ObjectNode template = validTemplate("tpl-no-type", ItemType.LIFE);
        template.remove("itemType");
        useSeed(json(template));

        assertThatThrownBy(() -> loader.run())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("itemType");
    }

    @Test
    @DisplayName("Template without default price is rejected")
    void rejectsTemplateWithoutDefaultPrice() {
        ObjectNode template = validTemplate("tpl-no-price", ItemType.LIFE);
        template.remove("defaultCoinPrice");
        useSeed(json(template));

        assertThatThrownBy(() -> loader.run())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("defaultCoinPrice");
    }

    @Test
    @DisplayName("Unreadable seed file fails fast")
    void failsWhenSeedFileIsMissing() {
        useSeed(new ClassPathResource("seed/does-not-exist.json"));

        assertThatThrownBy(() -> loader.run())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("does-not-exist.json");
    }

    private void useSeed(Resource resource) {
        ReflectionTestUtils.setField(loader, "seedResource", resource);
    }

    private void givenExisting(String... templateIds) {
        List<BaseTemplateEntity> existing = Arrays.stream(templateIds)
                .map(id -> BaseTemplateEntity.builder().templateId(id).build())
                .toList();
        when(baseTemplateRepository.findByTemplateIdIn(anyCollection())).thenReturn(existing);
    }

    /**
     * Builds a template that passes validation, so each test only breaks the rule it covers.
     */
    private static ObjectNode validTemplate(String templateId, ItemType type) {
        ObjectNode template = MAPPER.createObjectNode()
                .put("templateId", templateId)
                .put("itemType", type.name())
                .put("name", "Plantilla")
                .put("defaultCoinPrice", 10);
        switch (type) {
            case SHIELD -> template.put("defaultCharges", 2)
                    .put("defaultApplicableChallenges", "ALL");
            case BOOST_XP -> template.put("defaultMultiplier", new BigDecimal("1.50"))
                    .put("defaultBoostMode", "TTL")
                    .put("defaultDurationMinutes", 60)
                    .put("defaultApplicableChallenges", "ALL");
            case BOOST_COINS -> template.put("defaultMultiplier", new BigDecimal("2.00"))
                    .put("defaultBoostMode", "PER_EXAM")
                    .put("defaultAttempts", 3)
                    .put("defaultConsumptionRule", "ALWAYS_CONSUME")
                    .put("defaultApplicableChallenges", "ALL");
            case LIFE -> template.put("defaultLivesGranted", 1);
            case AI_CREDITS -> template.put("defaultCreditsQuantity", 50);
        }
        return template;
    }

    private static Resource json(ObjectNode... templates) {
        ArrayNode seed = MAPPER.createArrayNode();
        for (ObjectNode template : templates) {
            seed.add(template);
        }
        return new ByteArrayResource(seed.toString().getBytes(StandardCharsets.UTF_8), "inline seed");
    }

    private static BaseTemplateEntity findByType(List<BaseTemplateEntity> templates, ItemType type) {
        return templates.stream().filter(t -> t.getItemType() == type).findFirst().orElseThrow();
    }
}
