package ar.edu.utn.frc.tup.p4.configs;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Startup validation of {@link AccountingClientProperties} (US-6268 T01 review).
 */
class AccountingClientPropertiesTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    @DisplayName("Defaults are valid: mock client, 2000/3000 ms")
    void defaultsAreValid() {
        assertThat(validator.validate(new AccountingClientProperties())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    @DisplayName("A non-positive timeout (0 would mean wait forever) is rejected")
    void rejectsNonPositiveTimeouts(int timeout) {
        AccountingClientProperties properties = new AccountingClientProperties();
        properties.setConnectTimeoutMs(timeout);
        properties.setReadTimeoutMs(timeout);

        Set<ConstraintViolation<AccountingClientProperties>> violations = validator.validate(properties);

        assertThat(violations).extracting(v -> v.getPropertyPath().toString())
                .containsExactlyInAnyOrder("connectTimeoutMs", "readTimeoutMs");
    }

    @ParameterizedTest
    @ValueSource(strings = {"gatway", "GATEWAY", "real", ""})
    @DisplayName("An unknown client selector is rejected instead of silently registering no bean")
    void rejectsUnknownClient(String client) {
        AccountingClientProperties properties = new AccountingClientProperties();
        properties.setClient(client);

        assertThat(validator.validate(properties)).extracting(v -> v.getPropertyPath().toString())
                .containsExactly("client");
    }

    @ParameterizedTest
    @ValueSource(strings = {"mock", "gateway"})
    @DisplayName("mock and gateway are accepted")
    void acceptsKnownClients(String client) {
        AccountingClientProperties properties = new AccountingClientProperties();
        properties.setClient(client);

        assertThat(validator.validate(properties)).isEmpty();
    }
}
