package ar.edu.utn.frc.tup.p4.dtos.goals;

import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("GoalRewardItemDto: validations and wire serialization")
class GoalRewardItemDtoTest {

    private static ValidatorFactory factory;
    private static Validator validator;
    private final ObjectMapper mapper = RestWire.requestMapper();

    @BeforeAll
    static void setUpValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    @Test
    @DisplayName("Valid reward item with sourceOfferId has no violations")
    void validWithSourceOfferIdHasNoViolations() {
        GoalRewardItemDto dto = GoalRewardItemDto.builder()
                .sourceOfferId(10L)
                .build();

        Set<ConstraintViolation<GoalRewardItemDto>> violations = validator.validate(dto);
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("Valid reward item with template fields has no violations")
    void validWithTemplateFieldsHasNoViolations() {
        OfferConfigurationRequestDto config = OfferConfigurationRequestDto.builder()
                .charges(3)
                .build();

        GoalRewardItemDto dto = GoalRewardItemDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Rúnico")
                .customDescription("Protección")
                .configuration(config)
                .build();

        Set<ConstraintViolation<GoalRewardItemDto>> violations = validator.validate(dto);
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("Exactly one complete reward source must be provided")
    void rewardSourceMustBeCompleteAndUnambiguous() {
        assertThat(validator.validate(GoalRewardItemDto.builder().build()))
                .anyMatch(v -> v.getPropertyPath().toString().equals("specificationValid"));

        GoalRewardItemDto bothSources = GoalRewardItemDto.builder()
                .sourceOfferId(10L)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .customDescription("Protección")
                .configuration(OfferConfigurationRequestDto.builder().charges(2).build())
                .build();
        assertThat(validator.validate(bothSources))
                .anyMatch(v -> v.getPropertyPath().toString().equals("specificationValid"));

        GoalRewardItemDto incompleteTemplate = GoalRewardItemDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .build();
        assertThat(validator.validate(incompleteTemplate))
                .anyMatch(v -> v.getPropertyPath().toString().equals("specificationValid"));
    }

    @Test
    @DisplayName("sourceOfferId must be positive when provided")
    void sourceOfferIdMustBePositive() {
        GoalRewardItemDto zeroId = GoalRewardItemDto.builder()
                .sourceOfferId(0L)
                .build();
        assertThat(validator.validate(zeroId))
                .anyMatch(v -> v.getPropertyPath().toString().equals("sourceOfferId"));

        GoalRewardItemDto negativeId = GoalRewardItemDto.builder()
                .sourceOfferId(-5L)
                .build();
        assertThat(validator.validate(negativeId))
                .anyMatch(v -> v.getPropertyPath().toString().equals("sourceOfferId"));
    }

    @Test
    @DisplayName("String field length constraints on templateId, customName, and customDescription")
    void stringFieldConstraints() {
        GoalRewardItemDto longTemplate = GoalRewardItemDto.builder()
                .templateId("T".repeat(51))
                .build();
        assertThat(validator.validate(longTemplate))
                .anyMatch(v -> v.getPropertyPath().toString().equals("templateId"));

        GoalRewardItemDto longName = GoalRewardItemDto.builder()
                .customName("N".repeat(151))
                .build();
        assertThat(validator.validate(longName))
                .anyMatch(v -> v.getPropertyPath().toString().equals("customName"));

        GoalRewardItemDto longDesc = GoalRewardItemDto.builder()
                .customDescription("D".repeat(501))
                .build();
        assertThat(validator.validate(longDesc))
                .anyMatch(v -> v.getPropertyPath().toString().equals("customDescription"));
    }

    @Test
    @DisplayName("Nested configuration validation is triggered by @Valid")
    void nestedConfigurationValidation() {
        OfferConfigurationRequestDto invalidConfig = OfferConfigurationRequestDto.builder()
                .charges(-1) // @Positive violation
                .build();

        GoalRewardItemDto dto = GoalRewardItemDto.builder()
                .customName("Test Item")
                .configuration(invalidConfig)
                .build();

        Set<ConstraintViolation<GoalRewardItemDto>> violations = validator.validate(dto);
        assertThat(violations)
                .anyMatch(v -> v.getPropertyPath().toString().equals("configuration.charges"));
    }

    @Test
    @DisplayName("JSON round-trip serializes explicit snake_case names and deserializes accurately")
    void jsonRoundTrip() throws Exception {
        OfferConfigurationRequestDto config = OfferConfigurationRequestDto.builder()
                .charges(2)
                .build();

        GoalRewardItemDto dto = GoalRewardItemDto.builder()
                .sourceOfferId(42L)
                .templateId("tpl-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .customDescription("Desc")
                .configuration(config)
                .build();

        String json = mapper.writeValueAsString(dto);
        assertThat(json)
                .contains("\"source_offer_id\":42")
                .contains("\"template_id\":\"tpl-1\"")
                .contains("\"item_type\":\"SHIELD\"")
                .contains("\"custom_name\":\"Escudo\"")
                .contains("\"custom_description\":\"Desc\"")
                .contains("\"configuration\":")
                .doesNotContain("sourceOfferId", "templateId", "itemType", "customName", "customDescription");

        GoalRewardItemDto deserialized = mapper.readValue(json, GoalRewardItemDto.class);
        assertThat(deserialized.sourceOfferId()).isEqualTo(42L);
        assertThat(deserialized.templateId()).isEqualTo("tpl-1");
        assertThat(deserialized.itemType()).isEqualTo(ItemType.SHIELD);
        assertThat(deserialized.customName()).isEqualTo("Escudo");
        assertThat(deserialized.customDescription()).isEqualTo("Desc");
        assertThat(deserialized.configuration().getCharges()).isEqualTo(2);
    }

    @Test
    @DisplayName("The icon is written and read in snake_case; an offer request still validates with one")
    void iconIsReadAndWritten() throws Exception {
        GoalRewardItemDto dto = GoalRewardItemDto.builder()
                .sourceOfferId(42L)
                .iconShape(3)
                .iconVariant("amber")
                .build();

        assertThat(mapper.writeValueAsString(dto))
                .contains("\"icon_shape\":3")
                .contains("\"icon_variant\":\"amber\"");

        GoalRewardItemDto request = mapper.readValue(
                "{\"source_offer_id\":42,\"icon_shape\":9,\"icon_variant\":\"gold\"}", GoalRewardItemDto.class);
        assertThat(request.iconShape()).isEqualTo(9);
        assertThat(request.iconVariant()).isEqualTo("gold");
        assertThat(validator.validate(request)).isEmpty();
    }
}
