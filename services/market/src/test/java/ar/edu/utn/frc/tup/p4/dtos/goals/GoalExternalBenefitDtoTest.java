package ar.edu.utn.frc.tup.p4.dtos.goals;

import ar.edu.utn.frc.tup.p4.support.RestWire;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("GoalExternalBenefitDto: validations and wire serialization")
class GoalExternalBenefitDtoTest {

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
    @DisplayName("Valid external benefit dto has no constraint violations")
    void validDtoHasNoViolations() {
        GoalExternalBenefitDto dto = GoalExternalBenefitDto.builder()
                .title("Puntos extra en examen")
                .description("Otorga 1 punto extra a la nota final")
                .build();

        Set<ConstraintViolation<GoalExternalBenefitDto>> violations = validator.validate(dto);
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("Title is mandatory and cannot be blank or exceed 150 characters")
    void titleConstraints() {
        GoalExternalBenefitDto nullTitle = GoalExternalBenefitDto.builder()
                .title(null)
                .build();
        assertThat(validator.validate(nullTitle))
                .anyMatch(v -> v.getPropertyPath().toString().equals("title"));

        GoalExternalBenefitDto blankTitle = GoalExternalBenefitDto.builder()
                .title("   ")
                .build();
        assertThat(validator.validate(blankTitle))
                .anyMatch(v -> v.getPropertyPath().toString().equals("title"));

        GoalExternalBenefitDto longTitle = GoalExternalBenefitDto.builder()
                .title("A".repeat(151))
                .build();
        assertThat(validator.validate(longTitle))
                .anyMatch(v -> v.getPropertyPath().toString().equals("title"));

        GoalExternalBenefitDto maxTitle = GoalExternalBenefitDto.builder()
                .title("A".repeat(150))
                .build();
        assertThat(validator.validate(maxTitle)).isEmpty();
    }

    @Test
    @DisplayName("Description cannot exceed 500 characters")
    void descriptionConstraints() {
        GoalExternalBenefitDto longDesc = GoalExternalBenefitDto.builder()
                .title("Valid Title")
                .description("D".repeat(501))
                .build();
        assertThat(validator.validate(longDesc))
                .anyMatch(v -> v.getPropertyPath().toString().equals("description"));

        GoalExternalBenefitDto maxDesc = GoalExternalBenefitDto.builder()
                .title("Valid Title")
                .description("D".repeat(500))
                .build();
        assertThat(validator.validate(maxDesc)).isEmpty();
    }

    @Test
    @DisplayName("JSON round-trip serializes and deserializes correctly")
    void jsonRoundTrip() throws Exception {
        GoalExternalBenefitDto dto = new GoalExternalBenefitDto("Beneficio", "Detalle", "chest");

        String json = mapper.writeValueAsString(dto);
        assertThat(json).contains("\"title\":\"Beneficio\"", "\"description\":\"Detalle\"", "\"icon\":\"chest\"");

        GoalExternalBenefitDto deserialized = mapper.readValue(json, GoalExternalBenefitDto.class);
        assertThat(deserialized).isEqualTo(dto);
    }

    @ParameterizedTest
    @ValueSource(strings = {"shield", "heart", "xp", "xp-boost", "coins-boost", "coin", "ai-token", "chest",
            "chest-cheap", "chest-iron", "chest-emerald", "chest-coins", "chest-hearts", "fire", "trophy"})
    @DisplayName("Every allowed icon passes validation")
    void allowedIconsAreValid(String icon) {
        GoalExternalBenefitDto dto = GoalExternalBenefitDto.builder().title("Titulo").icon(icon).build();
        assertThat(validator.validate(dto)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown", "Trophy", "chest-", "xp-boost2", "", " trophy"})
    @DisplayName("Any other icon is rejected on the icon property")
    void invalidIconIsRejected(String icon) {
        GoalExternalBenefitDto dto = GoalExternalBenefitDto.builder().title("Titulo").icon(icon).build();
        assertThat(validator.validate(dto))
                .anyMatch(v -> v.getPropertyPath().toString().equals("icon"));
    }

    @Test
    @DisplayName("Null or absent icon is valid and deserializes to null")
    void nullIconIsValid() throws Exception {
        GoalExternalBenefitDto dto = mapper.readValue("{\"title\":\"Beneficio\"}", GoalExternalBenefitDto.class);
        assertThat(dto.icon()).isNull();
        assertThat(validator.validate(dto)).isEmpty();
    }

    @Test
    @DisplayName("Icon pattern keys match the swagger allowable values exactly")
    void iconPatternMatchesSwaggerAllowableValues() throws Exception {
        Schema schema = GoalExternalBenefitDto.class.getDeclaredField("icon").getAnnotation(Schema.class);
        List<String> patternKeys = List.of(GoalExternalBenefitDto.ICON_PATTERN.split("\\|"));
        List<String> swaggerKeys = List.of(schema.allowableValues());

        assertThat(patternKeys).doesNotHaveDuplicates();
        assertThat(swaggerKeys).doesNotHaveDuplicates();
        assertThat(patternKeys).hasSameSizeAs(swaggerKeys).containsExactlyInAnyOrderElementsOf(swaggerKeys);
    }
}
