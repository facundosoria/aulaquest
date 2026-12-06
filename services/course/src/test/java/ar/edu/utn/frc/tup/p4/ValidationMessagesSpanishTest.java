package ar.edu.utn.frc.tup.p4;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the Spanish {@code ValidationMessages.properties} bundle: the messages of the constraints most used by
 * the API must not fall back to the English Hibernate defaults, and the accents and placeholders must survive the
 * read from the classpath (UTF-8).
 */
class ValidationMessagesSpanishTest {

    /** Factory kept open for the whole class so the bundle is read once. */
    private static ValidatorFactory factory;

    /** Validator built from the default factory. */
    private static Validator validator;

    @BeforeAll
    static void openTheValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeTheValidator() {
        factory.close();
    }

    @Test
    void translatesTheConstraintsTheApiUsesKeepingAccentsAndPlaceholders() {
        Set<String> messages = messagesOf(new Sample(null, "toolong", "not-an-email"));

        assertTrue(messages.contains("es obligatorio"), messages.toString());
        assertTrue(messages.contains("debe tener un tamaño entre 1 y 5"), messages.toString());
        assertTrue(messages.contains("debe ser una dirección de correo electrónico válida"),
                messages.toString());
    }

    private Set<String> messagesOf(Object bean) {
        return validator.validate(bean).stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.toSet());
    }

    /** Bean shaped to exercise the three constraints most used by the API in one pass. */
    static class Sample {

        /** Violates {@code @NotNull}. */
        @NotNull
        private final String required;

        /** Violates {@code @Size} (seven characters, max five). */
        @Size(min = 1, max = 5)
        private final String sized;

        /** Violates {@code @Email}. */
        @Email
        private final String email;

        Sample(String required, String sized, String email) {
            this.required = required;
            this.sized = sized;
            this.email = email;
        }
    }
}
