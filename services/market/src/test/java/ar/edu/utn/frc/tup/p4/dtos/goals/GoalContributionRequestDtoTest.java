package ar.edu.utn.frc.tup.p4.dtos.goals;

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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("GoalContributionRequestDto: bean validation and wire deserialization")
class GoalContributionRequestDtoTest {

    private static final String UUID_KEY = "9f8a84a3-7bf1-4e8c-9c3f-9189bfa8102d";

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

    private Set<ConstraintViolation<GoalContributionRequestDto>> validate(BigDecimal amount, String key) {
        return validator.validate(GoalContributionRequestDto.builder()
                .amount(amount)
                .idempotencyKey(key)
                .build());
    }

    @Test
    @DisplayName("Valid request has no constraint violations")
    void validRequestHasNoViolations() {
        assertThat(validate(new BigDecimal("200"), UUID_KEY)).isEmpty();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "-1"})
    @DisplayName("Missing, zero or negative amount is a violation on amount")
    void nonPositiveAmountIsRejected(String amount) {
        Set<ConstraintViolation<GoalContributionRequestDto>> violations =
                validate(amount == null ? null : new BigDecimal(amount), UUID_KEY);

        assertThat(violations).extracting(v -> v.getPropertyPath().toString()).containsExactly("amount");
    }

    @ParameterizedTest
    @ValueSource(strings = {"150.5", "0.01", "199.99", "99999999999"})
    @DisplayName("Amount with decimals or more than 10 digits is a violation on amount: coins are whole numbers")
    void fractionalOrOversizedAmountIsRejected(String amount) {
        assertThat(validate(new BigDecimal(amount), UUID_KEY))
                .extracting(v -> v.getPropertyPath().toString())
                .containsExactly("amount");
    }

    @ParameterizedTest
    @ValueSource(strings = {"200", "200.00", "9999999999"})
    @DisplayName("Whole amount is accepted, even with trailing zero decimals")
    void wholeAmountIsAccepted(String amount) {
        assertThat(validate(new BigDecimal(amount), UUID_KEY)).isEmpty();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    @DisplayName("Missing or blank idempotency key is a violation on idempotencyKey")
    void blankIdempotencyKeyIsRejected(String key) {
        assertThat(validate(BigDecimal.TEN, key))
                .extracting(v -> v.getPropertyPath().toString())
                .containsExactly("idempotencyKey");
    }

    @Test
    @DisplayName("Idempotency key longer than 100 characters is a violation on idempotencyKey")
    void tooLongIdempotencyKeyIsRejected() {
        assertThat(validate(BigDecimal.TEN, "k".repeat(101)))
                .extracting(v -> v.getPropertyPath().toString())
                .containsExactly("idempotencyKey");
        assertThat(validate(BigDecimal.TEN, "k".repeat(100))).isEmpty();
    }

    @Test
    @DisplayName("A non-UUID idempotency key is accepted, like the purchase request")
    void nonUuidIdempotencyKeyIsAccepted() {
        assertThat(validate(BigDecimal.TEN, "retry-1")).isEmpty();
    }

    @Test
    @DisplayName("Deserializes amount and idempotency_key from snake_case JSON")
    void deserializesSnakeCaseJson() throws Exception {
        GoalContributionRequestDto dto = mapper.readValue(
                "{\"amount\": 200, \"idempotency_key\": \"" + UUID_KEY + "\"}", GoalContributionRequestDto.class);

        assertThat(dto.amount()).isEqualByComparingTo("200");
        assertThat(dto.idempotencyKey()).isEqualTo(UUID_KEY);
    }
}
