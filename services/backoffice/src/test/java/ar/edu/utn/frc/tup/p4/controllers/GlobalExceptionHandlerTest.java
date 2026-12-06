package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ExternalServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Payload;
import jakarta.validation.Valid;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.ExceptionHandlerMethodResolver;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import java.net.URI;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Unit tests for GlobalExceptionHandler.
 */
@Tag("unit")
public class GlobalExceptionHandlerTest {

    private GlobalExceptionHandler exceptionHandler;

    @BeforeEach
    void setUp() {
        exceptionHandler = new GlobalExceptionHandler();
    }

    @org.junit.jupiter.api.AfterEach
    void tearDown() {
        org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
    }

    private void assertErrorApi(ResponseEntity<ProblemDetail> response, HttpStatus status, String message) {
        assertEquals(status, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(status.value(), response.getBody().getStatus());
        assertEquals(status.getReasonPhrase(), response.getBody().getProperties().get("error"));
        assertEquals(message, response.getBody().getDetail());
        assertEquals(message, response.getBody().getProperties().get("message"));
        assertNotNull(response.getBody().getProperties().get("timestamp"));
        assertNotNull(response.getBody().getProperties().get("code"));
        assertNotNull(response.getBody().getProperties().get("params"));
        assertNotNull(response.getBody().getProperties().get("errors"));
    }

    @Test
    @DisplayName("handleValidationExceptions returns 400 with concatenated messages")
    public void handleValidationExceptions_withFieldErrors_returnsBadRequest() {
        // GIVEN
        MethodArgumentNotValidException ex = mock(MethodArgumentNotValidException.class);
        BindingResult bindingResult = mock(BindingResult.class);
        FieldError fieldError = new FieldError("objectName", "key", "key is required");
        when(ex.getBindingResult()).thenReturn(bindingResult);
        when(bindingResult.getAllErrors()).thenReturn(List.of(fieldError));

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleValidationExceptions(ex);

        // THEN
        assertErrorApi(response, HttpStatus.BAD_REQUEST, "key is required");
    }

    @Test
    @DisplayName("handleValidationExceptions returns 400 with a default message when there are no field errors")
    public void handleValidationExceptions_withoutFieldErrors_returnsDefaultMessage() {
        // GIVEN
        MethodArgumentNotValidException ex = mock(MethodArgumentNotValidException.class);
        BindingResult bindingResult = mock(BindingResult.class);
        when(ex.getBindingResult()).thenReturn(bindingResult);
        when(bindingResult.getAllErrors()).thenReturn(Collections.emptyList());

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleValidationExceptions(ex);

        // THEN
        assertErrorApi(response, HttpStatus.BAD_REQUEST, "Request validation failed");
    }

    @Test
    @DisplayName("handleValidationExceptions hides Spring's conversion text on binding failures")
    public void handleValidationExceptions_bindingFailure_returnsFieldNameWithoutValue() {
        // GIVEN
        MethodArgumentNotValidException ex = mock(MethodArgumentNotValidException.class);
        BindingResult bindingResult = mock(BindingResult.class);
        FieldError bindingFailure = new FieldError("auditQueryDto", "from", "not-a-date", true,
                new String[] {"typeMismatch"}, null, "Failed to convert property value of type String");
        when(ex.getBindingResult()).thenReturn(bindingResult);
        when(bindingResult.getAllErrors()).thenReturn(List.of(bindingFailure));

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleValidationExceptions(ex);

        // THEN
        assertErrorApi(response, HttpStatus.BAD_REQUEST, "Parameter from has an invalid format");
    }

    @Test
    @DisplayName("handleValidationExceptions maps a class-level constraint over HTTP to an item with null field")
    public void handleValidationExceptions_classLevelConstraintOverHttp_returnsNullFieldError() throws Exception {
        // GIVEN
        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new ClassValidationTestController())
                .setControllerAdvice(exceptionHandler)
                .build();

        // WHEN
        ResultActions result = mockMvc.perform(post("/test/ranges")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"min\": 10, \"max\": 5}"));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail").value("min must be less than or equal to max"))
                .andExpect(jsonPath("$.message").value("min must be less than or equal to max"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value(nullValue()))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_INVALID_VALUE"))
                .andExpect(jsonPath("$.errors[0].params").isMap());
    }

    @Test
    @DisplayName("handleValidationExceptions falls back to the default message when an ObjectError has no message")
    public void handleValidationExceptions_globalErrorWithoutMessage_fallsBackToDefaultMessage() {
        // GIVEN
        MethodArgumentNotValidException ex = mock(MethodArgumentNotValidException.class);
        BindingResult bindingResult = mock(BindingResult.class);
        ObjectError globalError = new ObjectError("rangeRequest", (String) null);
        when(ex.getBindingResult()).thenReturn(bindingResult);
        when(bindingResult.getAllErrors()).thenReturn(List.of(globalError));

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleValidationExceptions(ex);

        // THEN
        assertErrorApi(response, HttpStatus.BAD_REQUEST, "Request validation failed");
    }

    @Test
    @DisplayName("handleConstraintViolation returns 400 with the violation message")
    public void handleConstraintViolation_violatedConstraint_returnsBadRequest() {
        // GIVEN
        ConstraintViolationException ex = new ConstraintViolationException("Value out of the allowed range", null);

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleConstraintViolation(ex);

        // THEN
        assertErrorApi(response, HttpStatus.BAD_REQUEST, "Value out of the allowed range");
    }

    @Test
    @DisplayName("handleBadRequestExceptions returns 400 with the exception message")
    public void handleBadRequestExceptions_illegalArgument_returnsBadRequest() {
        // GIVEN
        IllegalArgumentException ex = new IllegalArgumentException("Unknown parameter: PAR-99");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleBadRequestExceptions(ex);

        // THEN
        assertErrorApi(response, HttpStatus.BAD_REQUEST, "Unknown parameter: PAR-99");
    }

    @Test
    @DisplayName("Spring routes IllegalStateException to the catch-all (500), not to the bad-request handler")
    public void resolveMethod_illegalStateException_resolvesToGeneralHandler() {
        // GIVEN
        ExceptionHandlerMethodResolver resolver = new ExceptionHandlerMethodResolver(GlobalExceptionHandler.class);

        // WHEN
        Method resolved = resolver.resolveMethod(new IllegalStateException("Broken internal state"));

        // THEN
        assertNotNull(resolved);
        assertEquals("handleGeneralException", resolved.getName());
    }

    @Test
    @DisplayName("handleAccessDenied returns 403 with the same message as the security edge")
    public void handleAccessDenied_insufficientPermissions_returnsForbidden() {
        // GIVEN
        AccessDeniedException ex = new AccessDeniedException("Access is denied");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleAccessDenied(ex);

        // THEN
        assertErrorApi(response, HttpStatus.FORBIDDEN, "Access denied: insufficient permissions");
    }

    @Test
    @DisplayName("handleNotFound returns 404 with the exception message")
    public void handleNotFound_missingElement_returnsNotFound() {
        // GIVEN
        NoSuchElementException ex = new NoSuchElementException("Parameter PAR-01 not found");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleNotFound(ex);

        // THEN
        assertErrorApi(response, HttpStatus.NOT_FOUND, "Parameter PAR-01 not found");
    }

    @Test
    @DisplayName("handleNotFound returns 404 with a default message when there is none")
    public void handleNotFound_withoutMessage_returnsDefaultMessage() {
        // GIVEN
        NoSuchElementException ex = new NoSuchElementException();

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleNotFound(ex);

        // THEN
        assertErrorApi(response, HttpStatus.NOT_FOUND, "Resource not found");
    }

    @Test
    @DisplayName("handleParameterNotFound returns 404 with the domain message")
    public void handleParameterNotFound_missingKey_returnsNotFound() {
        // GIVEN
        ParameterNotFoundException ex = new ParameterNotFoundException("PAR-99");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleParameterNotFound(ex);

        // THEN
        // The handler forwards the domain message as is; its wording belongs to S1.
        assertErrorApi(response, HttpStatus.NOT_FOUND, ex.getMessage());
        assertTrue(response.getBody().getDetail().contains("PAR-99"));
    }

    @Test
    @DisplayName("handleInvalidParameterValue returns 400 with the domain message")
    public void handleInvalidParameterValue_valueOutOfRange_returnsBadRequest() {
        // GIVEN
        InvalidParameterValueException ex =
                new InvalidParameterValueException("PAR-04 must be a percentage between 0 and 100");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleInvalidParameterValue(ex);

        // THEN
        assertErrorApi(response, HttpStatus.BAD_REQUEST, "PAR-04 must be a percentage between 0 and 100");
    }

    @Test
    @DisplayName("handleResponseStatusException returns the configured status and reason")
    public void handleResponseStatusException_withReason_returnsStatusAndReason() {
        // GIVEN
        ResponseStatusException ex = new ResponseStatusException(HttpStatus.CONFLICT, "Parameter version conflict");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleResponseStatusException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.CONFLICT, "Parameter version conflict");
    }

    @Test
    @DisplayName("handleResponseStatusException never leaks the nested cause when there is no reason")
    public void handleResponseStatusException_withoutReason_returnsReasonPhraseOnly() {
        // GIVEN
        ResponseStatusException ex = new ResponseStatusException(HttpStatus.BAD_GATEWAY, null,
                new IllegalStateException("org.postgresql.util.PSQLException: connection reset"));

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleResponseStatusException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.BAD_GATEWAY, "Bad Gateway");
        assertFalse(response.getBody().getDetail().contains("PSQLException"));
    }

    @Test
    @DisplayName("handleGeneralException returns 500 without leaking the stack trace")
    public void handleGeneralException_unexpectedError_returnsSafeInternalServerError() {
        // GIVEN
        NullPointerException ex = new NullPointerException("Null reference inside service");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleGeneralException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.INTERNAL_SERVER_ERROR, "An internal server error occurred");
    }

    @Test
    @DisplayName("handleBackofficeException maps ResourceNotFoundException to 404 with its reason")
    public void handleBackofficeException_resourceNotFound_returns404WithReason() {
        // GIVEN
        ResourceNotFoundException ex = new ResourceNotFoundException("The requested resource does not exist");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleBackofficeException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.NOT_FOUND, "The requested resource does not exist");
    }

    @Test
    @DisplayName("handleBackofficeException maps BusinessConflictException to 409 with its reason")
    public void handleBackofficeException_businessConflict_returns409WithReason() {
        // GIVEN
        BusinessConflictException ex = new BusinessConflictException("The resource already exists");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleBackofficeException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.CONFLICT, "The resource already exists");
    }

    @Test
    @DisplayName("handleBackofficeException maps BusinessRuleViolationException to 422 with its reason")
    public void handleBackofficeException_businessRuleViolation_returns422WithReason() {
        // GIVEN
        BusinessRuleViolationException ex = new BusinessRuleViolationException("The business rule is not met");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleBackofficeException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.UNPROCESSABLE_CONTENT, "The business rule is not met");
    }

    @Test
    @DisplayName("handleBackofficeException maps ExternalServiceUnavailableException to 503 without the cause")
    public void handleBackofficeException_externalServiceUnavailable_returns503WithReason() {
        // GIVEN
        ExternalServiceUnavailableException ex = new ExternalServiceUnavailableException(
                "The external service is not available", new IllegalStateException("connection refused"));

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleBackofficeException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.SERVICE_UNAVAILABLE, "The external service is not available");
    }

    @Test
    @DisplayName("handleBackofficeException keeps the status of a generic BackofficeException")
    public void handleBackofficeException_genericStatus_keepsStatusAndReason() {
        // GIVEN
        BackofficeException ex = new BackofficeException(HttpStatus.TOO_MANY_REQUESTS, "Too many requests");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleBackofficeException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.TOO_MANY_REQUESTS, "Too many requests");
    }

    @Test
    @DisplayName("handleBackofficeException falls back to the reason phrase when there is no reason")
    public void handleBackofficeException_withoutReason_usesReasonPhrase() {
        // GIVEN
        BackofficeException ex = new BackofficeException(HttpStatus.BAD_REQUEST, null);

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleBackofficeException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.BAD_REQUEST, "Bad Request");
    }

    @Test
    @DisplayName("organization-required is an application/problem+json 403 with the canonical type")
    public void handleBackofficeException_organizationRequired_returnsCanonicalProblem() {
        // GIVEN
        BackofficeException exception = new BackofficeException(HttpStatus.FORBIDDEN,
                BackofficeErrorCode.ORGANIZATION_REQUIRED, Map.of(), "Organization context is required");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleBackofficeException(exception);

        // THEN
        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, response.getHeaders().getContentType());
        assertEquals(URI.create("https://tpi.utn.frc/errors/organization-required"), response.getBody().getType());
    }

    @Test
    @DisplayName("organization-mismatch is an application/problem+json 403 with the canonical type")
    public void handleBackofficeException_organizationMismatch_returnsCanonicalProblem() {
        // GIVEN
        BackofficeException exception = new BackofficeException(HttpStatus.FORBIDDEN,
                BackofficeErrorCode.ORGANIZATION_MISMATCH, Map.of(), "organization_id does not match");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleBackofficeException(exception);

        // THEN
        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, response.getHeaders().getContentType());
        assertEquals(URI.create("https://tpi.utn.frc/errors/organization-mismatch"), response.getBody().getType());
    }

    @Test
    @DisplayName("Spring resolves BackofficeException subclasses to the explicit handler")
    public void resolveMethod_backofficeException_prefersExplicitHandler() {
        // GIVEN
        ExceptionHandlerMethodResolver resolver = new ExceptionHandlerMethodResolver(GlobalExceptionHandler.class);

        // WHEN
        Method resolved = resolver.resolveMethod(new ResourceNotFoundException("Missing"));

        // THEN
        assertNotNull(resolved);
        assertEquals("handleBackofficeException", resolved.getName());
    }

    @Test
    @DisplayName("Spring keeps resolving a plain ResponseStatusException to its own handler")
    public void resolveMethod_plainResponseStatusException_keepsGenericHandler() {
        // GIVEN
        ExceptionHandlerMethodResolver resolver = new ExceptionHandlerMethodResolver(GlobalExceptionHandler.class);

        // WHEN
        Method resolved = resolver.resolveMethod(new ResponseStatusException(HttpStatus.CONFLICT, "Conflict"));

        // THEN
        assertNotNull(resolved);
        assertEquals("handleResponseStatusException", resolved.getName());
    }

    @Test
    @DisplayName("Spring resolves the HTTP protocol errors to their handler instead of the catch-all")
    public void resolveMethod_protocolErrors_useProtocolHandler() {
        // GIVEN
        ExceptionHandlerMethodResolver resolver = new ExceptionHandlerMethodResolver(GlobalExceptionHandler.class);

        // WHEN
        Method noResource = resolver.resolveMethod(new NoResourceFoundException(HttpMethod.GET, "/missing", "missing"));
        Method method = resolver.resolveMethod(new HttpRequestMethodNotSupportedException("POST"));

        // THEN
        assertEquals("handleProtocolException", noResource.getName());
        assertEquals("handleProtocolException", method.getName());
    }

    @Test
    @DisplayName("handleProtocolException answers 404 for a route that does not exist")
    public void handleProtocolException_noResource_returns404() {
        // GIVEN
        NoResourceFoundException ex = new NoResourceFoundException(HttpMethod.GET, "/api/backoffice/missing", "missing");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleProtocolException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.NOT_FOUND, "Resource not found");
    }

    @Test
    @DisplayName("handleProtocolException answers 404 when no handler matches the request")
    public void handleProtocolException_noHandler_returns404() {
        // GIVEN
        NoHandlerFoundException ex = new NoHandlerFoundException("GET", "/api/backoffice/missing", new HttpHeaders());

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleProtocolException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.NOT_FOUND, "Resource not found");
    }

    @Test
    @DisplayName("handleProtocolException answers 405 with the Allow header of the resource")
    public void handleProtocolException_methodNotSupported_returns405WithAllowHeader() {
        // GIVEN
        HttpRequestMethodNotSupportedException ex =
                new HttpRequestMethodNotSupportedException("POST", List.of("GET"));

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleProtocolException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.METHOD_NOT_ALLOWED,
                "HTTP method POST is not supported by this resource");
        assertEquals("GET", response.getHeaders().getFirst(HttpHeaders.ALLOW));
    }

    @Test
    @DisplayName("handleProtocolException answers 415 for an unsupported content type")
    public void handleProtocolException_mediaTypeNotSupported_returns415() {
        // GIVEN
        HttpMediaTypeNotSupportedException ex =
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON));

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleProtocolException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Content type is not supported");
    }

    @Test
    @DisplayName("handleRequestBindingException answers 400 naming the missing header")
    public void handleRequestBindingException_missingHeader_returns400WithHeaderName() {
        // GIVEN
        MissingRequestHeaderException ex =
                new MissingRequestHeaderException("Idempotency-Key", mock(MethodParameter.class));

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleRequestBindingException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.BAD_REQUEST, "Missing required header Idempotency-Key");
        assertEquals(List.of(Map.of("field", "Idempotency-Key", "code", "VALIDATION_REQUIRED",
                "params", Map.of())), response.getBody().getProperties().get("errors"));
    }

    @Test
    @DisplayName("handleRequestBindingException answers 400 naming the missing parameter")
    public void handleRequestBindingException_missingParameter_returns400WithParameterName() {
        // GIVEN
        MissingServletRequestParameterException ex = new MissingServletRequestParameterException("limit", "Integer");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleRequestBindingException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.BAD_REQUEST, "Missing required parameter limit");
        assertEquals(List.of(Map.of("field", "limit", "code", "VALIDATION_REQUIRED",
                "params", Map.of())), response.getBody().getProperties().get("errors"));
    }

    @Test
    @DisplayName("handleRequestBindingException answers 400 without echoing the unconvertible value")
    public void handleRequestBindingException_typeMismatch_returns400WithoutValue() {
        // GIVEN
        MethodArgumentTypeMismatchException ex = new MethodArgumentTypeMismatchException(
                "not-a-date", LocalDateTime.class, "from", mock(MethodParameter.class),
                new IllegalArgumentException("parse error"));

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleRequestBindingException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.BAD_REQUEST, "Parameter from has an invalid format");
        assertFalse(response.getBody().getDetail().contains("not-a-date"));
        assertEquals(List.of(Map.of("field", "from", "code", "VALIDATION_INVALID_FORMAT",
                "params", Map.of())), response.getBody().getProperties().get("errors"));
    }

    @Test
    @DisplayName("handleRequestBindingException answers 400 for a malformed request body")
    public void handleRequestBindingException_unreadableBody_returns400() {
        // GIVEN
        HttpMessageNotReadableException ex =
                new HttpMessageNotReadableException("JSON parse error", mock(HttpInputMessage.class));

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleRequestBindingException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.BAD_REQUEST, "The request body is missing or malformed");
        assertEquals(List.of(), response.getBody().getProperties().get("errors"));
    }

    @Test
    @DisplayName("handleValidationExceptions joins several field errors with a semicolon")
    public void handleValidationExceptions_multipleFieldErrors_joinsWithSemicolon() {
        // GIVEN
        MethodArgumentNotValidException ex = mock(MethodArgumentNotValidException.class);
        BindingResult bindingResult = mock(BindingResult.class);
        when(ex.getBindingResult()).thenReturn(bindingResult);
        when(bindingResult.getAllErrors()).thenReturn(List.of(
                new FieldError("objectName", "key", "key is required"),
                new FieldError("objectName", "value", "value is required")));

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleValidationExceptions(ex);

        // THEN
        assertErrorApi(response, HttpStatus.BAD_REQUEST, "key is required; value is required");
    }

    @Test
    @DisplayName("handleBadRequestExceptions returns 400 with a null message when the exception carries none")
    public void handleBadRequestExceptions_withoutMessage_returnsNullMessage() {
        // GIVEN
        IllegalArgumentException ex = new IllegalArgumentException();

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleBadRequestExceptions(ex);

        // THEN
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertNotNull(response.getBody());
        assertNull(response.getBody().getDetail());
    }

    @Test
    @DisplayName("handleProtocolException answers a defensive 404 when the exception is not an ErrorResponse")
    public void handleProtocolException_notErrorResponse_fallsBackToNotFound() {
        // GIVEN
        // Spring only routes the four protocol errors here, all ErrorResponse;
        // this direct call pins the defensive default of the method.
        IllegalStateException ex = new IllegalStateException("not a protocol error");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleProtocolException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.NOT_FOUND, "Resource not found");
        assertNull(response.getHeaders().getFirst(HttpHeaders.ALLOW));
    }

    @Test
    @DisplayName("handleProtocolException falls back to a 400 that keeps the generic upstream message "
            + "(incoherent status and message)")
    public void handleProtocolException_unresolvableStatus_fallsBackToBadRequestWithInheritedMessage() {
        // GIVEN
        // Caveat: when the status cannot be resolved the method answers BAD_REQUEST
        // but the body still carries the generic "Resource not found" message, so the
        // 400 does not encode a coherent message.
        UnknownStatusErrorResponse ex = new UnknownStatusErrorResponse();

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleProtocolException(ex);

        // THEN the fallback status is 400 while the message keeps the upstream text
        assertErrorApi(response, HttpStatus.BAD_REQUEST, "Resource not found");
    }

    @Test
    @DisplayName("handleBackofficeException falls back to 500 when the status cannot be resolved")
    public void handleBackofficeException_unresolvableStatus_fallsBackToInternalServerError() {
        // GIVEN
        UnknownStatusBackofficeException ex =
                new UnknownStatusBackofficeException("The gateway answered 599");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleBackofficeException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.INTERNAL_SERVER_ERROR, "The gateway answered 599");
    }

    @Test
    @DisplayName("handleResponseStatusException falls back to 500 when the status cannot be resolved")
    public void handleResponseStatusException_unresolvableStatus_fallsBackToInternalServerError() {
        // GIVEN
        ResponseStatusException ex =
                new ResponseStatusException(HttpStatusCode.valueOf(599), "Unknown status");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleResponseStatusException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.INTERNAL_SERVER_ERROR, "Unknown status");
    }

    @Test
    @DisplayName("handlePermissionDenied returns 403 FORBIDDEN with FORBIDDEN error code")
    public void handlePermissionDenied_accessDenied_returnsForbidden() {
        // GIVEN
        ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException ex =
                new ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException();

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handlePermissionDenied(ex);

        // THEN
        assertErrorApi(response, HttpStatus.FORBIDDEN, "Access denied: insufficient permissions");
        assertEquals(BackofficeErrorCode.FORBIDDEN.name(), response.getBody().getProperties().get("code"));
    }

    @Test
    @DisplayName("handleProtocolException with HttpMediaTypeNotAcceptableException returns 406 NOT_ACCEPTABLE with NOT_ACCEPTABLE code")
    public void handleProtocolException_mediaTypeNotAcceptable_returnsNotAcceptable() {
        // GIVEN
        org.springframework.web.HttpMediaTypeNotAcceptableException ex =
                new org.springframework.web.HttpMediaTypeNotAcceptableException("Not acceptable");

        // WHEN
        ResponseEntity<ProblemDetail> response = exceptionHandler.handleProtocolException(ex);

        // THEN
        assertErrorApi(response, HttpStatus.NOT_ACCEPTABLE, "Requested media type is not acceptable");
        assertEquals(BackofficeErrorCode.NOT_ACCEPTABLE.name(), response.getBody().getProperties().get("code"));
    }

    @Test
    @DisplayName("resolveInstanceUri returns about:blank when request URI is invalid URI")
    public void resolveInstanceUri_invalidUri_returnsAboutBlank() {
        // GIVEN
        org.springframework.mock.web.MockHttpServletRequest request =
                new org.springframework.mock.web.MockHttpServletRequest();
        request.setRequestURI("http://invalid uri with spaces");
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(request));

        // WHEN
        ResponseEntity<ProblemDetail> response =
                exceptionHandler.handleBadRequestExceptions(new IllegalArgumentException("test"));

        // THEN
        assertNotNull(response.getBody());
        assertEquals(URI.create("about:blank"), response.getBody().getInstance());
        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getBody().getStatus());
        assertEquals("test", response.getBody().getDetail());
    }

    /** ErrorResponse with a non-standard status code HttpStatus cannot resolve. */
    private static final class UnknownStatusErrorResponse extends RuntimeException implements ErrorResponse {

        @Override
        public HttpStatusCode getStatusCode() {
            return HttpStatusCode.valueOf(599);
        }

        @Override
        public ProblemDetail getBody() {
            return null;
        }
    }

    /** Backoffice exception with a non-standard status code HttpStatus cannot resolve. */
    private static final class UnknownStatusBackofficeException extends BackofficeException {

        UnknownStatusBackofficeException(String message) {
            super(HttpStatus.BAD_REQUEST, message);
        }

        @Override
        public HttpStatusCode getStatusCode() {
            return HttpStatusCode.valueOf(599);
        }
    }

    /** Class-level constraint used to exercise ObjectError handling over HTTP. */
    @Target(ElementType.TYPE)
    @Retention(RetentionPolicy.RUNTIME)
    @Constraint(validatedBy = ValidRangeValidator.class)
    private @interface ValidRange {

        String message() default "min must be less than or equal to max";

        Class<?>[] groups() default {};

        Class<? extends Payload>[] payload() default {};
    }

    /** Validator for {@link ValidRange}. */
    public static final class ValidRangeValidator implements ConstraintValidator<ValidRange, RangeRequestDto> {

        @Override
        public boolean isValid(RangeRequestDto value, ConstraintValidatorContext context) {
            return value == null || value.min() <= value.max();
        }
    }

    /** DTO validated at the class level. */
    @ValidRange
    private record RangeRequestDto(int min, int max) {
    }

    /** Minimal controller used to trigger a real class-level Bean Validation failure over HTTP. */
    @RestController
    private static final class ClassValidationTestController {

        @PostMapping("/test/ranges")
        public ResponseEntity<Void> createRange(@Valid @RequestBody RangeRequestDto body) {
            return ResponseEntity.ok().build();
        }
    }
}
