package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.corrections.BulkRectifyRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Negative;
import jakarta.validation.constraints.NegativeOrZero;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import jakarta.validation.metadata.ConstraintDescriptor;
import org.hibernate.validator.constraints.Length;
import org.hibernate.validator.constraints.CodePointLength;
import org.hibernate.validator.constraints.Range;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.beanvalidation.SpringValidatorAdapter;

import java.lang.annotation.Annotation;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * HU107-CA1 - issue #93: la traduccion de una violacion de Bean Validation al {@code errors[]} comun.
 *
 * <p>Se usa un {@link Validator} real sobre beans de prueba: lo que se afirma es el {@code code} y los
 * {@code params} que ve el front. Los arreglos quedan fuera a proposito (issue #11182: {@code sizeOf} los
 * mide como 0), por eso ningun bean de este test tiene un campo arreglo.</p>
 */
class ValidationErrorsTest {

    private static ValidatorFactory factory;

    private static Validator validator;

    @BeforeAll
    static void startValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void stopValidator() {
        factory.close();
    }

    private record SizedText(@Size(min = 2, max = 5) String value) { }

    private record SizedList(@Size(min = 2, max = 3) List<String> value) { }

    private record SizedMap(@Size(min = 2, max = 3) Map<String, String> value) { }

    private record OnlyMax(@Size(max = 3) String value) { }

    private record OnlyMin(@Size(min = 2) String value) { }

    private record LengthText(@Length(min = 2, max = 5) String value) { }

    private record Ranged(@Range(min = 1, max = 9) Integer value) { }

    private record AtLeast(@Min(5) Integer value) { }

    private record AtMost(@Max(9) Integer value) { }

    private record PositiveNumber(@Positive Integer value) { }

    private record PositiveOrZeroNumber(@PositiveOrZero Integer value) { }

    private record NegativeNumber(@Negative Integer value) { }

    private record NegativeOrZeroNumber(@NegativeOrZero Integer value) { }

    private record Digited(@Digits(integer = 2, fraction = 1) String value) { }

    private record Patterned(@Pattern(regexp = "[a-z]+") String value) { }

    private record Mail(@Email String value) { }

    private record Required(@NotNull Object value) { }

    private record Blank(@NotBlank String value) { }

    private record Empty(@NotEmpty List<String> value) { }

    private record NotTrue(@AssertTrue Boolean value) { }

    private record RuleMessage(@NotNull(message = "item.criterion.cloze.blanks_required") Object value) { }

    private record SizedRule(@Size(min = 2, max = 5, message = "item.statement.too_long") String value) { }

    private record CodePointRule(@CodePointLength(max = 2, message = "correction.reason.too_long") String value) { }

    private record NotARuleMessage(@NotNull(message = "Item.Criterion.Blanks") Object value) { }

    private static ConstraintViolation<Object> violationOf(final Object bean) {
        final Set<ConstraintViolation<Object>> violations = validator.validate(bean);
        assertThat(violations).hasSize(1);
        return violations.iterator().next();
    }

    private static FieldErrorApi errorOf(final Object bean) {
        return ValidationErrors.of("value", violationOf(bean));
    }

    private static void assertError(final FieldErrorApi error, final String code, final Map<String, Object> params) {
        assertThat(error.field()).isEqualTo("value");
        assertThat(error.code()).isEqualTo(code);
        assertThat(error.params()).containsExactlyInAnyOrderEntriesOf(params);
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · @Size(min,max) sobre String: corto es TOO_SHORT y largo TOO_LONG, con min y max")
    void sizeOnTextSeparatesTooShortFromTooLong() {
        assertError(errorOf(new SizedText("a")), ValidationErrors.TOO_SHORT, Map.of("min", 2L, "max", 5L));
        assertError(errorOf(new SizedText("abcdefg")), ValidationErrors.TOO_LONG, Map.of("min", 2L, "max", 5L));
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · @Size sobre List mide los elementos")
    void sizeOnListCountsElements() {
        assertError(errorOf(new SizedList(List.of("a"))), ValidationErrors.TOO_SHORT, Map.of("min", 2L, "max", 3L));
        assertError(errorOf(new SizedList(List.of("a", "b", "c", "d"))), ValidationErrors.TOO_LONG,
                Map.of("min", 2L, "max", 3L));
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · @Size sobre Map mide las entradas")
    void sizeOnMapCountsEntries() {
        assertError(errorOf(new SizedMap(Map.of("a", "1"))), ValidationErrors.TOO_SHORT,
                Map.of("min", 2L, "max", 3L));
        assertError(errorOf(new SizedMap(Map.of("a", "1", "b", "2", "c", "3", "d", "4"))), ValidationErrors.TOO_LONG,
                Map.of("min", 2L, "max", 3L));
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · sin piso solo viaja max, y sin tope solo viaja min")
    void sizeWithOneBoundOnlyReportsThatBound() {
        assertError(errorOf(new OnlyMax("abcd")), ValidationErrors.TOO_LONG, Map.of("max", 3L));
        assertError(errorOf(new OnlyMin("a")), ValidationErrors.TOO_SHORT, Map.of("min", 2L));
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · @Length se traduce igual que @Size")
    void lengthIsTranslatedLikeSize() {
        assertError(errorOf(new LengthText("a")), ValidationErrors.TOO_SHORT, Map.of("min", 2L, "max", 5L));
        assertError(errorOf(new LengthText("abcdefg")), ValidationErrors.TOO_LONG, Map.of("min", 2L, "max", 5L));
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · @Range, @Min y @Max son OUT_OF_RANGE con sus limites")
    void rangeMinAndMaxReportTheirBounds() {
        assertError(errorOf(new Ranged(10)), ValidationErrors.OUT_OF_RANGE, Map.of("min", 1L, "max", 9L));
        assertError(errorOf(new AtLeast(1)), ValidationErrors.OUT_OF_RANGE, Map.of("min", 5L));
        assertError(errorOf(new AtMost(10)), ValidationErrors.OUT_OF_RANGE, Map.of("max", 9L));
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · las anotaciones de signo son OUT_OF_RANGE sin params")
    void signAnnotationsAreOutOfRangeWithoutParams() {
        assertError(errorOf(new PositiveNumber(0)), ValidationErrors.OUT_OF_RANGE, Map.of());
        assertError(errorOf(new PositiveOrZeroNumber(-1)), ValidationErrors.OUT_OF_RANGE, Map.of());
        assertError(errorOf(new NegativeNumber(0)), ValidationErrors.OUT_OF_RANGE, Map.of());
        assertError(errorOf(new NegativeOrZeroNumber(1)), ValidationErrors.OUT_OF_RANGE, Map.of());
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · @Digits, @Pattern y @Email son INVALID_FORMAT sin params")
    void formatAnnotationsAreInvalidFormat() {
        assertError(errorOf(new Digited("123.4")), ValidationErrors.INVALID_FORMAT, Map.of());
        assertError(errorOf(new Patterned("ABC")), ValidationErrors.INVALID_FORMAT, Map.of());
        assertError(errorOf(new Mail("no-es-un-mail")), ValidationErrors.INVALID_FORMAT, Map.of());
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · @NotNull, @NotBlank y @NotEmpty son REQUIRED")
    void presenceAnnotationsAreRequired() {
        assertError(errorOf(new Required(null)), ValidationErrors.REQUIRED, Map.of());
        assertError(errorOf(new Blank(" ")), ValidationErrors.REQUIRED, Map.of());
        assertError(errorOf(new Empty(List.of())), ValidationErrors.REQUIRED, Map.of());
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · una anotacion sin traduccion propia es VALIDATION_INVALID_VALUE")
    void anUnmappedAnnotationIsInvalidValue() {
        assertError(errorOf(new NotTrue(false)), ValidationErrors.INVALID_VALUE, Map.of());
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · un mensaje que es un codigo de regla va en params.rule y el code sale del sufijo")
    void aRuleMessageGoesToParamsRule() {
        assertError(errorOf(new RuleMessage(null)), ValidationErrors.REQUIRED,
                Map.of("rule", "item.criterion.cloze.blanks_required"));
    }

    @Test
    @DisplayName("HU107-CA1 / etapa 2: una regla conserva los limites de la anotacion junto con params.rule")
    void aRuleKeepsItsBounds() {
        assertError(errorOf(new SizedRule("abcdef")), ValidationErrors.TOO_LONG,
                Map.of("rule", "item.statement.too_long", "min", 2L, "max", 5L));
        assertError(errorOf(new CodePointRule("😀😀😀")), ValidationErrors.TOO_LONG,
                Map.of("rule", "correction.reason.too_long", "max", 2L));
        assertThat(validator.validate(new CodePointRule("😀😀"))).isEmpty();
    }

    @Test
    @DisplayName("HU56 / etapa 2: la regla con prefijo de campo legado conserva rule y max sin cambiar message")
    void aLegacyPrefixedAnnotationKeepsItsRule() {
        final var request = new BulkRectifyRequest(null, null, null, null, null, "x".repeat(2001));
        final ConstraintViolation<Object> violation = violationOf(request);
        final FieldErrorApi error = ValidationErrors.of("reason", violation);
        assertThat(error.field()).isEqualTo("reason");
        assertThat(error.code()).isEqualTo(ValidationErrors.TOO_LONG);
        assertThat(error.params()).containsEntry("rule", "correction.reason.too_long").containsEntry("max", 2000L);
        assertThat(violation.getMessage()).isEqualTo("reason: correction.reason.too_long");
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · un mensaje con forma de texto no es una regla: manda la anotacion")
    void aMessageThatIsNotARuleFallsBackToTheAnnotation() {
        assertError(errorOf(new NotARuleMessage(null)), ValidationErrors.REQUIRED, Map.of());
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · una violacion sin mensaje se traduce por su anotacion")
    @SuppressWarnings("unchecked")
    void aViolationWithoutMessageIsTranslatedByItsAnnotation() {
        final ConstraintViolation<Object> real = violationOf(new Required(null));
        final ConstraintViolation<Object> noMessage = mock(ConstraintViolation.class);
        when(noMessage.getMessage()).thenReturn(null);
        when(noMessage.getConstraintDescriptor()).thenReturn((ConstraintDescriptor) real.getConstraintDescriptor());

        assertError(ValidationErrors.of("value", noMessage), ValidationErrors.REQUIRED, Map.of());
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · un descriptor sin min ni max cuenta ambos como 0")
    @SuppressWarnings("unchecked")
    void missingBoundAttributesCountAsZero() {
        final Annotation size = violationOf(new SizedText("a")).getConstraintDescriptor().getAnnotation();
        final ConstraintDescriptor<Annotation> descriptor = mock(ConstraintDescriptor.class);
        when(descriptor.getAnnotation()).thenReturn(size);
        when(descriptor.getAttributes()).thenReturn(Map.of());
        final ConstraintViolation<Object> violation = mock(ConstraintViolation.class);
        when(violation.getMessage()).thenReturn("texto largo");
        when(violation.getInvalidValue()).thenReturn("abc");
        when(violation.getConstraintDescriptor()).thenReturn((ConstraintDescriptor) descriptor);

        assertError(ValidationErrors.of("value", violation), ValidationErrors.TOO_LONG, Map.of("max", 0L));
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · un FieldError con violacion detras se traduce con el campo del binding")
    void aFieldErrorWithViolationIsTranslated() {
        final Patterned bean = new Patterned("ABC");
        final BeanPropertyBindingResult result = new BeanPropertyBindingResult(bean, "patterned");
        new SpringValidatorAdapter(validator).validate(bean, result);
        final FieldError fieldError = result.getFieldError("value");

        final FieldErrorApi error = ValidationErrors.of(fieldError);

        assertError(error, ValidationErrors.INVALID_FORMAT, Map.of());
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · un FieldError de binding sin violacion es VALIDATION_INVALID_VALUE")
    void aBindingFieldErrorWithoutViolationIsInvalidValue() {
        final FieldErrorApi error = ValidationErrors.of(new FieldError("patterned", "value", "no es un numero"));

        assertError(error, ValidationErrors.INVALID_VALUE, Map.of());
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · un error global sin violacion usa el nombre del objeto como campo")
    void aGlobalErrorUsesTheObjectNameAsField() {
        final FieldErrorApi error = ValidationErrors.of(new ObjectError("closure", "inconsistente"));

        assertThat(error.field()).isEqualTo("closure");
        assertThat(error.code()).isEqualTo(ValidationErrors.INVALID_VALUE);
        assertThat(error.params()).isEmpty();
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @DisplayName("HU107-CA1 · issue #93 · el code de una regla de pregunta sale de su sufijo o fragmento")
    @CsvSource({
        "item.criterion.cloze.blanks_required, VALIDATION_REQUIRED",
        "item.statement.required, VALIDATION_REQUIRED",
        "item.criterion.ordering.min_size, VALIDATION_TOO_SHORT",
        "item.criterion.multiple_choice.min_options, VALIDATION_TOO_SHORT",
        "item.statement.too_long, VALIDATION_TOO_LONG",
        "item.criterion.numeric.out_of_range, VALIDATION_OUT_OF_RANGE",
        "item.criterion.points_negative, VALIDATION_OUT_OF_RANGE",
        "item.criterion.points.must_be_positive, VALIDATION_OUT_OF_RANGE",
        "item.criterion.ordering.position.min, VALIDATION_OUT_OF_RANGE",
        "item.criterion.options.duplicate, VALIDATION_DUPLICATE",
        "item.payload.colliding_keys, VALIDATION_DUPLICATE",
        "item.payload.must_be_text, VALIDATION_INVALID_FORMAT",
        "item.payload.must_be_object, VALIDATION_INVALID_FORMAT",
        "item.payload.must_be_array, VALIDATION_INVALID_FORMAT",
        "item.payload.must_be_boolean, VALIDATION_INVALID_FORMAT",
        "item.criterion.zones.invalid_coordinates, VALIDATION_INVALID_FORMAT",
        "item.payload.image_url_invalid, VALIDATION_INVALID_FORMAT",
        "item.criterion.anything.else, VALIDATION_INVALID_VALUE"
    })
    void codeOfRuleFollowsTheRuleName(final String rule, final String expected) {
        assertThat(ValidationErrors.codeOfRule(rule)).isEqualTo(expected);
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · unknown(field) es VALIDATION_INVALID_VALUE sin params")
    void unknownIsInvalidValueWithoutParams() {
        final FieldErrorApi error = ValidationErrors.unknown("closes_at");

        assertThat(error.field()).isEqualTo("closes_at");
        assertThat(error.code()).isEqualTo(ValidationErrors.INVALID_VALUE);
        assertThat(error.params()).isEmpty();
    }
}
