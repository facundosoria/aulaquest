package ar.edu.utn.frc.tup.p4.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import tools.jackson.databind.ObjectMapper;

/** Verifies the validation problems answer errors[] and codes as the common contract asks (issue #270). */
class ValidationErrorHandlingTest {

    private static final Object MESSAGE = new DefaultMessageSourceResolvable("message");

    private final GlobalExceptionHandler handler =
            new GlobalExceptionHandler(new ProblemDetailsFactory(mock(ObjectMapper.class)));
    private final HttpServletRequest request = request();

    // --- Domain validation -------------------------------------------------------------------

    @Test
    void aDomainFailureAnswersOneErrorsEntryForItsField() {
        ProblemDetail body = handler.handleValidation(
                ValidationException.outOfRange("size debe ser al menos 1", "size", 0, 1, 100), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "VALIDATION_ERROR");
        assertThat(errors(body)).singleElement().satisfies(entry -> {
            assertThat(entry).containsEntry("field", "size").containsEntry("code", "VALIDATION_OUT_OF_RANGE");
            assertThat(entry.get("params")).isEqualTo(Map.of("min", 1, "max", 100));
        });
    }

    @Test
    void aDomainFailureKeepsTheProblemParamsEmpty() {
        ProblemDetail body = handler.handleValidation(
                ValidationException.tooLong("search too long", "search", 301, 300), request).getBody();

        assertThat(body.getProperties().get("params")).isEqualTo(Map.of());
    }

    @Test
    void aRequiredDomainFieldTravelsWithItsWireName() {
        ProblemDetail body = handler.handleValidation(
                ValidationException.required("dueDate is required", "dueDate"), request).getBody();

        assertThat(errors(body)).singleElement().satisfies(entry ->
                assertThat(entry).containsEntry("field", "due_date").containsEntry("code", "VALIDATION_REQUIRED"));
    }

    @Test
    void aScoreAboveTheMaximumAnswersItsBusinessCodeAndMaximum() {
        ValidationException failure = ValidationException.business(EngineErrorCode.ENGINE_SCORE_ABOVE_MAXIMUM,
                "Score exceeds the challenge maximum of 100", "score", new BigDecimal("120"), Map.of("max", 100));

        ProblemDetail body = handler.handleValidation(failure, request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "ENGINE_SCORE_ABOVE_MAXIMUM");
        assertThat(body.getProperties().get("params")).isEqualTo(Map.of("max", 100));
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/validation-failed");
        assertThat(errors(body)).singleElement().satisfies(entry -> assertThat(entry).containsEntry("field", "score"));
    }

    @Test
    void anUnconfirmedPracticalContentAnswersItsBusinessCodeWithoutErrors() {
        ValidationException failure = ValidationException.business(
                EngineErrorCode.ENGINE_PRACTICAL_CONTENT_UNCONFIRMED, "Practical content must be confirmed by Tema 05",
                null, null, Map.of());

        ProblemDetail body = handler.handleValidation(failure, request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "ENGINE_PRACTICAL_CONTENT_UNCONFIRMED");
        assertThat(errors(body)).isEmpty();
    }

    @Test
    void aDomainFailureNeverEchoesTheRejectedValue() {
        ProblemDetail body = handler.handleValidation(
                ValidationException.invalidValue("dueDate must be in the future", "dueDate", "2020-01-01"), request)
                .getBody();

        assertThat(violations(body)).singleElement()
                .satisfies(violation -> assertThat(violation).containsEntry("rejected_value", null));
        assertThat(body.toString()).doesNotContain("2020-01-01");
    }

    @Test
    void aDomainFailureKeepsTheViolationsTheFrontendReads() {
        ProblemDetail body = handler.handleValidation(
                ValidationException.required("dueDate is required", "dueDate"), request).getBody();

        assertThat(violations(body)).singleElement().satisfies(violation ->
                assertThat(violation).containsKeys("field", "message", "code", "rejected_value"));
    }

    // --- Bean validation ---------------------------------------------------------------------

    @Test
    void everyInvalidBodyFieldAnswersItsOwnEntry() throws Exception {
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(new Body(null, null), "body");
        result.addError(new FieldError("body", "title", null, false, new String[] {"NotBlank"},
                new Object[] {MESSAGE}, "title is required"));
        result.addError(new FieldError("body", "maxScore", 5000, false, new String[] {"Max"},
                new Object[] {MESSAGE, 1000L}, "max_score must be at most 1000"));

        ProblemDetail problem = handler.handleFieldValidation(invalid(result), request).getBody();

        assertThat(problem.getProperties()).containsEntry("code", "VALIDATION_ERROR");
        assertThat(errors(problem)).hasSize(2);
        assertThat(errors(problem).get(0)).containsEntry("field", "title").containsEntry("code", "VALIDATION_REQUIRED");
        assertThat(errors(problem).get(1)).containsEntry("field", "max_score")
                .containsEntry("code", "VALIDATION_OUT_OF_RANGE");
        assertThat(errors(problem).get(1).get("params")).isEqualTo(Map.of("max", 1000L));
    }

    @Test
    void aGlobalBodyErrorAnswersAnInvalidValueEntry() throws Exception {
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(new Body(null, null), "body");
        result.addError(new ObjectError("body", "dates are inconsistent"));

        ProblemDetail problem = handler.handleFieldValidation(invalid(result), request).getBody();

        assertThat(errors(problem)).singleElement()
                .satisfies(entry -> assertThat(entry).containsEntry("code", "VALIDATION_INVALID_VALUE"));
    }

    @Test
    void aBodyFieldErrorNeverEchoesTheRejectedValue() throws Exception {
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(new Body(null, null), "body");
        result.addError(new FieldError("body", "maxScore", 5000, false, new String[] {"Max"},
                new Object[] {MESSAGE, 1000L}, "too high"));

        ProblemDetail problem = handler.handleFieldValidation(invalid(result), request).getBody();

        assertThat(violations(problem)).singleElement()
                .satisfies(violation -> assertThat(violation).containsEntry("rejected_value", null));
    }

    @Test
    void theViolationsAndTheErrorsDescribeTheSameFields() throws Exception {
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(new Body(null, null), "body");
        result.addError(new FieldError("body", "title", null, false, new String[] {"NotBlank"},
                new Object[] {MESSAGE}, "title is required"));

        ProblemDetail problem = handler.handleFieldValidation(invalid(result), request).getBody();

        assertThat(violations(problem).get(0).get("field")).isEqualTo(errors(problem).get(0).get("field"));
    }

    // --- Parameters and malformed requests ---------------------------------------------------

    @Test
    void aMissingRequestParameterAnswersARequiredEntry() {
        ProblemDetail body = handler.handleMalformedRequest(
                new MissingServletRequestParameterException("courseId", "UUID"), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "BAD_REQUEST");
        assertThat(errors(body)).singleElement().satisfies(entry ->
                assertThat(entry).containsEntry("field", "courseId").containsEntry("code", "VALIDATION_REQUIRED"));
    }

    @Test
    void anUnconvertibleRequestParameterAnswersAnInvalidFormatEntry() throws Exception {
        MethodParameter parameter = new MethodParameter(
                ValidationErrorHandlingTest.class.getDeclaredMethod("byId", UUID.class), 0);
        MethodArgumentTypeMismatchException mismatch = new MethodArgumentTypeMismatchException(
                "not-a-uuid", UUID.class, "challengeId", parameter, new IllegalArgumentException("bad"));

        ProblemDetail body = handler.handleMalformedRequest(mismatch, request).getBody();

        assertThat(errors(body)).singleElement().satisfies(entry -> assertThat(entry)
                .containsEntry("field", "challengeId").containsEntry("code", "VALIDATION_INVALID_FORMAT"));
        assertThat(body.toString()).doesNotContain("not-a-uuid");
    }

    @Test
    void anUnreadableBodyAnswersNoErrorsBecauseTheFieldIsUnknown() {
        ProblemDetail body = handler.handleMalformedRequest(
                new HttpMessageNotReadableException("Malformed", mock(HttpInputMessage.class)), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "BAD_REQUEST");
        assertThat(errors(body)).isEmpty();
    }

    @Test
    void aMethodConstraintWithoutResultsAnswersNoErrors() {
        HandlerMethodValidationException exception = mock(HandlerMethodValidationException.class);
        when(exception.isForReturnValue()).thenReturn(false);
        when(exception.getParameterValidationResults()).thenReturn(List.of());

        ProblemDetail body = handler.handleParameterValidation(exception, request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "VALIDATION_ERROR");
        assertThat(errors(body)).isEmpty();
    }

    // --- Helpers -----------------------------------------------------------------------------

    /** Request body used to resolve wire names; its fields mirror the challenge API. */
    record Body(
            String title,
            @JsonProperty("max_score")
            Integer maxScore) {
    }

    @SuppressWarnings("unused")
    private void byId(UUID challengeId) {
        // Target of the type-mismatch parameter.
    }

    @SuppressWarnings("unused")
    private void create(Body body) {
        // Target of the bean-validation parameter.
    }

    private MethodArgumentNotValidException invalid(BeanPropertyBindingResult result) throws Exception {
        MethodParameter parameter = new MethodParameter(
                ValidationErrorHandlingTest.class.getDeclaredMethod("create", Body.class), 0);
        return new MethodArgumentNotValidException(parameter, result);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> errors(ProblemDetail body) {
        return (List<Map<String, Object>>) body.getProperties().get("errors");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> violations(ProblemDetail body) {
        return (List<Map<String, Object>>) body.getProperties().get("violations");
    }

    private static HttpServletRequest request() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/engine-challenge/challenges");
        return request;
    }
}
