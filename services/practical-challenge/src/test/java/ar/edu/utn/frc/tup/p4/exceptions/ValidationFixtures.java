package ar.edu.utn.frc.tup.p4.exceptions;

import jakarta.validation.Validation;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.core.MethodParameter;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.validation.beanvalidation.SpringValidatorAdapter;
import org.springframework.web.bind.MethodArgumentNotValidException;

/** Builds real Bean Validation failures for the error contract tests. */
public final class ValidationFixtures {

    private ValidationFixtures() {
    }

    /**
     * Validates a body that breaks four different constraints.
     * @return the binding result produced by Bean Validation
     */
    public static BindingResult invalidBinding() {
        Body body = new Body(" ", "ab", 0, "not-an-email");
        BindingResult result = new BeanPropertyBindingResult(body, "body");
        new SpringValidatorAdapter(Validation.buildDefaultValidatorFactory().getValidator())
                .validate(body, result);
        return result;
    }

    /**
     * Wraps {@link #invalidBinding()} the way Spring reports it.
     * @return the validation exception
     * @throws NoSuchMethodException never, the fixture method exists
     */
    public static MethodArgumentNotValidException invalidBody() throws NoSuchMethodException {
        MethodParameter parameter = new MethodParameter(
                ValidationFixtures.class.getDeclaredMethod("endpoint", Body.class), 0);
        return new MethodArgumentNotValidException(parameter, invalidBinding());
    }

    static void endpoint(Body body) {
        // Only its signature is used, to build a MethodParameter.
    }

    /**
     * Request body with one invalid field per constraint family.
     * @param name must not be blank
     * @param code at least 3 characters
     * @param quantity at least 1
     * @param email a valid email
     */
    public record Body(@NotBlank String name, @Size(min = 3, max = 10) String code, @Min(1) int quantity,
            @Email String email) {
    }
}
