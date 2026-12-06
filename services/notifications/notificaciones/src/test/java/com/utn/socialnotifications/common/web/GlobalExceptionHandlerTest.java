package com.utn.socialnotifications.common.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.support.WireMockMvc;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Common error contract: every 4xx/5xx leaves as problem+json with {@code code}, {@code params},
 * {@code errors} and {@code timestamp}, whatever produced it.
 */
class GlobalExceptionHandlerTest {

    private static final String ISO_UTC = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z";

    private static final UUID EVENT_ID = UUID.fromString("7d1f0c2e-1111-4a5b-9c3d-000000000001");

    private final MockMvc mvc = WireMockMvc.standalone(new ProbeController())
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void businessErrorCarriesCodeParamsAndLegacyFields() throws Exception {
        mvc.perform(get("/probe/mail").header("X-Request-Id", "req-1"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_MAIL_NOT_FOUND"))
                .andExpect(jsonPath("$.params.eventId").value(EVENT_ID.toString()))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.type").value(ErrorTypes.MAIL_NOT_FOUND.toString()))
                .andExpect(jsonPath("$.title").value("Mail not found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.instance").value("/probe/mail"))
                .andExpect(jsonPath("$.requestId").value("req-1"))
                .andExpect(jsonPath("$.timestamp").value(matchesPattern(ISO_UTC)))
                .andExpect(jsonPath("$.detail").value(not(containsString(EVENT_ID.toString()))));
    }

    @Test
    void organizationContextErrorUsesItsDeclaredErrorType() {
        ApiException exception = ApiException.organizationContextRequired();

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
        assertEquals(ErrorTypes.ORGANIZATION_CONTEXT_REQUIRED, exception.getType());
        assertEquals(NotificationsErrorCode.ORGANIZATION_CONTEXT_REQUIRED, exception.getCode());
    }

    @Test
    void unexpectedErrorIs500WithoutInternals() throws Exception {
        mvc.perform(get("/probe/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."))
                .andExpect(content().string(not(containsString("s3cr3t"))))
                .andExpect(content().string(not(containsString("IllegalStateException"))))
                .andExpect(jsonPath("$.requestId").doesNotExist());
    }

    @Test
    void illegalArgumentIsNoLonger400() throws Exception {
        mvc.perform(get("/probe/iae"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }

    @Test
    void annotatedExceptionKeepsItsStatus() throws Exception {
        mvc.perform(get("/probe/teapot"))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void unmappedIntegrityViolationIsConflictWithoutDatabaseDetails() throws Exception {
        mvc.perform(get("/probe/integrity"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(content().string(not(containsString("uk_secret"))));
    }

    @Test
    void bodyValidationListsEveryFieldInSnakeCase() throws Exception {
        mvc.perform(post("/probe/body").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"first_name\":\" \",\"nick_name\":\"abcdefgh\",\"short_code\":\"a\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.type").value(ErrorTypes.VALIDATION.toString()))
                .andExpect(jsonPath("$.errors.length()").value(3))
                .andExpect(jsonPath("$.errors[?(@.field=='first_name')].code").value(hasItem("VALIDATION_REQUIRED")))
                .andExpect(jsonPath("$.errors[?(@.field=='nick_name')].code").value(hasItem("VALIDATION_TOO_LONG")))
                .andExpect(jsonPath("$.errors[?(@.field=='nick_name')].params.max").value(hasItem(5)))
                .andExpect(jsonPath("$.errors[?(@.field=='short_code')].code").value(hasItem("VALIDATION_TOO_SHORT")))
                .andExpect(jsonPath("$.errors[?(@.field=='short_code')].params.min").value(hasItem(2)))
                .andExpect(content().string(not(containsString("abcdefgh"))));
    }

    @Test
    void unreadableBodyIsValidationError() throws Exception {
        mvc.perform(post("/probe/body").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail").value("The request body is not valid JSON."));
    }

    @Test
    void missingParameterIsRequiredFieldError() throws Exception {
        mvc.perform(get("/probe/param"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("limit"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"));
    }

    @Test
    void wrongParameterTypeIsInvalidFormat() throws Exception {
        mvc.perform(get("/probe/param").param("limit", "many"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("limit"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_INVALID_FORMAT"))
                .andExpect(content().string(not(containsString("many"))));
    }

    @Test
    void parameterOutOfRangeIsOutOfRange() throws Exception {
        mvc.perform(get("/probe/param").param("limit", "500"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("limit"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_OUT_OF_RANGE"));
    }

    @Test
    void missingHeaderIsRequiredFieldError() throws Exception {
        mvc.perform(get("/probe/header"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("X-User-Id"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"));
    }

    @Test
    void wrongVerbIs405WithAllowedMethods() throws Exception {
        mvc.perform(post("/probe/mail"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().exists("Allow"))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.params.method").value("POST"))
                .andExpect(jsonPath("$.params.allowed").value(hasItem("GET")));
    }

    @Test
    void unsupportedContentTypeIs415() throws Exception {
        mvc.perform(post("/probe/body").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void unsatisfiableAcceptIs406() throws Exception {
        mvc.perform(get("/probe/json").accept(MediaType.IMAGE_PNG))
                .andExpect(status().isNotAcceptable());
    }

    @Test
    void unknownRouteIsRouteNotFound() throws Exception {
        mvc.perform(get("/probe/nothing-here"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"))
                .andExpect(jsonPath("$.type").value(ErrorTypes.ROUTE_NOT_FOUND.toString()));
    }

    @Test
    void methodSecurityDenialForAnonymousIs401() throws Exception {
        mvc.perform(get("/probe/denied"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.type").value(ErrorTypes.NOT_AUTHENTICATED.toString()));
    }

    @Test
    void methodSecurityDenialForKnownUserIs403() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("u1", null, List.of()));
        mvc.perform(get("/probe/denied"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.type").value(ErrorTypes.ACCESS_DENIED.toString()));
    }

    @Test
    void missingIdentityHeaderStays400WithFieldError() throws Exception {
        mvc.perform(get("/probe/identity"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("X-User-Id"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"))
                .andExpect(jsonPath("$.params").isEmpty())
                .andExpect(jsonPath("$.reason").doesNotExist());
    }

    @Test
    void apiExceptionExposesFields() {
        ApiException exception = ApiException.mailNotFound(EVENT_ID);
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
        assertEquals(NotificationsErrorCode.NOTIFICATIONS_MAIL_NOT_FOUND, exception.getCode());
        assertEquals(ErrorTypes.MAIL_NOT_FOUND, exception.getType());
        assertEquals(EVENT_ID.toString(), exception.getParams().get("eventId"));
    }

    @Test
    void everyCodeStatusMatchesItsFactory() {
        assertEquals(HttpStatus.CONFLICT, ApiException.triggerAlreadyExists("t1").getStatus());
        assertEquals("t1", ApiException.triggerAlreadyExists("t1").getParams().get("triggerId"));
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, ApiException.invalidTemplateReference("tpl").getStatus());
        assertEquals(NotificationsErrorCode.NOTIFICATIONS_INVALID_TEMPLATE_REFERENCE,
                ApiException.invalidTemplateReference("tpl").getCode());
        assertEquals("tpl", ApiException.invalidTemplateReference("tpl").getParams().get("templateId"));
    }

    @Test
    void errorTypesPointToErrorCatalog() {
        assertEquals(URI.create("https://tpi.utn.frc/errors/validation"), ErrorTypes.VALIDATION);
        assertEquals(URI.create("https://tpi.utn.frc/errors/not-authenticated"), ErrorTypes.NOT_AUTHENTICATED);
        assertEquals(URI.create("https://tpi.utn.frc/errors/access-denied"), ErrorTypes.ACCESS_DENIED);
        assertEquals(URI.create("https://tpi.utn.frc/errors/route-not-found"), ErrorTypes.ROUTE_NOT_FOUND);
        assertEquals(URI.create("https://tpi.utn.frc/errors/mail-not-found"), ErrorTypes.MAIL_NOT_FOUND);
    }

    /** Body with one constraint of each kind the contract maps. */
    record ProbeBody(@NotBlank String firstName, @Size(max = 5) String nickName, @Size(min = 2) String shortCode) {
    }

    /** Status declared on the exception class. */
    @ResponseStatus(HttpStatus.GONE)
    static final class GoneException extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    @RestController
    static class ProbeController {

        @GetMapping("/probe/mail")
        String mail() {
            throw ApiException.mailNotFound(EVENT_ID);
        }

        @GetMapping("/probe/boom")
        String boom() {
            throw new IllegalStateException("password s3cr3t leaked");
        }

        @GetMapping("/probe/iae")
        String iae() {
            throw new IllegalArgumentException("bad");
        }

        @GetMapping("/probe/teapot")
        String teapot() {
            throw new GoneException();
        }

        @GetMapping("/probe/integrity")
        String integrity() {
            throw new DataIntegrityViolationException("duplicate key uk_secret");
        }

        @PostMapping(path = "/probe/body", consumes = MediaType.APPLICATION_JSON_VALUE)
        String body(@Valid @RequestBody final ProbeBody body) {
            return "ok";
        }

        @GetMapping("/probe/param")
        String param(@RequestParam("limit") @Min(1) @Max(50) final int limit) {
            return "ok";
        }

        @GetMapping("/probe/header")
        String header(@RequestHeader("X-User-Id") final String userId) {
            return userId;
        }

        @GetMapping(path = "/probe/json", produces = MediaType.APPLICATION_JSON_VALUE)
        String json() {
            return "{}";
        }

        @GetMapping("/probe/denied")
        String denied() {
            throw new AccessDeniedException("no");
        }

        @GetMapping("/probe/identity")
        String identity() {
            throw ApiException.missingUserIdentity();
        }
    }
}
