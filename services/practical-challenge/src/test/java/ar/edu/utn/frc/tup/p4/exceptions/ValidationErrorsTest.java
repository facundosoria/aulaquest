package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;

import org.junit.jupiter.api.Test;
import org.springframework.validation.FieldError;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ValidationErrorsTest {

    @Test
    void mapsEachConstraintFamilyToItsCodeAndParams() {
        List<ErrorFieldApi> fields = ValidationErrors.fields(ValidationFixtures.invalidBinding().getFieldErrors());

        assertThat(fields).hasSize(4);
        assertThat(byField(fields, "name").getCode()).isEqualTo("VALIDATION_REQUIRED");
        assertThat(byField(fields, "code").getCode()).isEqualTo("VALIDATION_TOO_SHORT");
        assertThat(byField(fields, "code").getParams()).containsEntry("min", 3).containsEntry("max", 10);
        assertThat(byField(fields, "quantity").getCode()).isEqualTo("VALIDATION_OUT_OF_RANGE");
        assertThat(byField(fields, "quantity").getParams()).containsEntry("min", 1L);
        assertThat(byField(fields, "email").getCode()).isEqualTo("VALIDATION_INVALID_FORMAT");
        assertThat(fields.toString()).doesNotContain("not-an-email");
    }

    @Test
    void anErrorThatIsNotABeanConstraintIsAnInvalidValue() {
        FieldError plain = new FieldError("body", "field", "secret", false, new String[] {"Custom"}, null, "x");

        List<ErrorFieldApi> fields = ValidationErrors.fields(List.of(plain));

        assertThat(fields).hasSize(1);
        assertThat(fields.get(0).getCode()).isEqualTo("VALIDATION_INVALID_VALUE");
        assertThat(fields.get(0).getParams()).isEmpty();
        assertThat(fields.toString()).doesNotContain("secret");
    }

    private static ErrorFieldApi byField(List<ErrorFieldApi> fields, String name) {
        return fields.stream().filter(field -> name.equals(field.getField())).findFirst().orElseThrow();
    }
}
