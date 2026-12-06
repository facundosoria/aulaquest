package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.shared.security.IdentityHeaders;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.PersistenceException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.List;
import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.JDBCConnectionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@SpringJUnitWebConfig(classes = {GlobalExceptionHandlerTest.WebConfig.class, GlobalExceptionHandler.class,
        GlobalExceptionHandlerTest.ThrowingController.class})
class GlobalExceptionHandlerTest {

    private static final String PROBLEM_JSON = "application/problem+json";

    private static final String TYPE_BASE = "https://tpi.utn.frc/errors/";

    private MockMvc mvc;

    @BeforeEach
    void setUp(final WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void communityExceptionBecomesProblemJsonWithInstanceAndRequestId() throws Exception {
        mvc.perform(get("/test/not-found").header(IdentityHeaders.REQUEST_ID, "req-123"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(TYPE_BASE + "not-found"))
                .andExpect(jsonPath("$.title").value("Not found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Resource not found"))
                .andExpect(jsonPath("$.instance").value("/test/not-found"))
                .andExpect(jsonPath("$.requestId").value("req-123"));
    }

    @Test
    void requestIdFallsBackToTheMdcAndIsOmittedWhenAbsent() throws Exception {
        mvc.perform(get("/test/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.requestId").doesNotExist());
        MDC.put("requestId", "from-mdc");
        try {
            mvc.perform(get("/test/not-found"))
                    .andExpect(jsonPath("$.requestId").value("from-mdc"));
        } finally {
            MDC.remove("requestId");
        }
    }

    @Test
    void accessDeniedFromTheDomainIs403() throws Exception {
        mvc.perform(get("/test/access-denied"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.type", endsWith("/access-denied")));
    }

    @Test
    void springSecurityAccessDeniedExceptionThrownByHandlerIs403() throws Exception {
        mvc.perform(get("/test/security-denied"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.type", endsWith("/access-denied")));
    }

    @Test
    void responseStatusExceptionsAreLabelledByStatus() throws Exception {
        mvc.perform(get("/test/rse-not-found"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(TYPE_BASE + "not-found"))
                .andExpect(jsonPath("$.instance").value("/test/rse-not-found"));
        mvc.perform(get("/test/rse-conflict"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(TYPE_BASE + "conflict"))
                .andExpect(jsonPath("$.instance").value("/test/rse-conflict"));
        mvc.perform(get("/test/rse-forbidden"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(TYPE_BASE + "access-denied"))
                .andExpect(jsonPath("$.instance").value("/test/rse-forbidden"));
    }

    @Test
    void instanceNeverEchoesTheQueryString() throws Exception {
        mvc.perform(get("/test/not-found").param("token", "secret"))
                .andExpect(jsonPath("$.instance").value("/test/not-found"))
                .andExpect(content().string(not(containsString("secret"))));
    }

    @Test
    void serverBusinessErrorsAreLoggedAtWarn() throws Exception {
        final Logger logger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            mvc.perform(get("/test/unavailable").header(IdentityHeaders.REQUEST_ID, "req-503"))
                    .andExpect(status().isServiceUnavailable());
        } finally {
            logger.detachAppender(appender);
        }

        final List<ILoggingEvent> warnings = appender.list.stream()
                .filter(event -> event.getLevel() == Level.WARN).toList();
        assertEquals(1, warnings.size());
        final String message = warnings.get(0).getFormattedMessage();
        assertTrue(message.contains("GET") && message.contains("/test/unavailable")
                && message.contains("503") && message.contains("service-unavailable")
                && message.contains("req-503"), message);
    }

    @Test
    void invalidBodyIs422WithFieldErrors() throws Exception {
        mvc.perform(post("/test/validate").contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.type", endsWith("/validation-failed")))
                .andExpect(jsonPath("$.errors[0].field").value("title"))
                .andExpect(jsonPath("$.errors[0].message").value("must not be blank"));
    }

    @Test
    void requestBodyErrorsUseSnakeCaseConventionAndPreserveIndexedPaths() throws Exception {
        mvc.perform(post("/test/validate-field-paths").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"\",\"tags\":[\"\"]}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[*].field",
                        containsInAnyOrder("content_markdown", "tags[0]")));
    }

    @Test
    void serviceUnavailableCarriesRetryAfter() throws Exception {
        mvc.perform(get("/test/unavailable"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "30"))
                .andExpect(jsonPath("$.type", endsWith("/service-unavailable")));
        mvc.perform(get("/test/unavailable-no-hint"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().doesNotExist("Retry-After"));
    }

    @Test
    void unexpectedErrorIs500AndNeverLeaksTheMessage() throws Exception {
        mvc.perform(get("/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.type", endsWith("/internal-error")))
                .andExpect(jsonPath("$.detail").value("Unexpected error"))
                .andExpect(content().string(not(containsString("secret internal detail"))));
    }

    @Test
    void unmappedRouteIs404Problem() throws Exception {
        mvc.perform(get("/test/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.type", endsWith("/not-found")))
                .andExpect(jsonPath("$.instance").value("/test/does-not-exist"));
    }

    @Test
    void wrongMethodIs405WithAllowHeader() throws Exception {
        mvc.perform(post("/test/not-found").header(IdentityHeaders.REQUEST_ID, "req-9"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(header().exists("Allow"))
                .andExpect(jsonPath("$.type").value(TYPE_BASE + "method-not-allowed"))
                .andExpect(jsonPath("$.title").value("Method not allowed"))
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.instance").value("/test/not-found"))
                .andExpect(jsonPath("$.requestId").value("req-9"));
    }

    @Test
    void unsupportedContentTypeIs415() throws Exception {
        mvc.perform(post("/test/validate").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(header().exists("Accept"))
                .andExpect(jsonPath("$.type").value(TYPE_BASE + "unsupported-media-type"));
    }

    @Test
    void malformedJsonIs400() throws Exception {
        mvc.perform(post("/test/validate").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(TYPE_BASE + "bad-request"))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void invalidParameterIs422WithErrors() throws Exception {
        mvc.perform(get("/test/param").param("page", "0"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.type", endsWith("/validation-failed")))
                .andExpect(jsonPath("$.errors[0].field").value("page"))
                .andExpect(jsonPath("$.errors", not(empty())));
    }

    private static final String ISO_INSTANT = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z";

    @Test
    void everyProblemCarriesCodeParamsErrorsAndTimestampWithoutDroppingTheOldMembers() throws Exception {
        mvc.perform(get("/test/not-found").header(IdentityHeaders.REQUEST_ID, "req-1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.params", anEmptyMap()))
                .andExpect(jsonPath("$.errors", hasSize(0)))
                .andExpect(jsonPath("$.timestamp", matchesPattern(ISO_INSTANT)))
                .andExpect(jsonPath("$.type").value(TYPE_BASE + "not-found"))
                .andExpect(jsonPath("$.title").value("Not found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Resource not found"))
                .andExpect(jsonPath("$.instance").value("/test/not-found"))
                .andExpect(jsonPath("$.requestId").value("req-1"));
    }

    @ParameterizedTest
    @CsvSource({
        "read-only,409,COMMUNITY_READ_ONLY",
        "self-vote,422,COMMUNITY_SELF_VOTE",
        "challenge-not-found,422,COMMUNITY_CHALLENGE_NOT_FOUND",
        "challenge-not-published,422,COMMUNITY_CHALLENGE_NOT_PUBLISHED",
        "resolution-not-allowed-yet,403,COMMUNITY_RESOLUTION_NOT_ALLOWED_YET",
        "conflict,409,CONFLICT",
        "validation,422,VALIDATION_ERROR",
        "access-denied,403,FORBIDDEN",
        "not-found,404,NOT_FOUND"
    })
    void businessErrorsAnswerTheirOwnCode(final String name, final int httpStatus, final String code)
            throws Exception {
        mvc.perform(get("/test/business/" + name))
                .andExpect(status().is(httpStatus))
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.params", anEmptyMap()))
                .andExpect(jsonPath("$.errors", hasSize(0)))
                .andExpect(jsonPath("$.timestamp", matchesPattern(ISO_INSTANT)));
    }

    @Test
    void attachmentErrorsTellTheClientTheLimitAndTheAllowedTypes() throws Exception {
        mvc.perform(get("/test/business/attachment-too-large"))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.code").value("COMMUNITY_ATTACHMENT_TOO_LARGE"))
                .andExpect(jsonPath("$.params.max").value(5242880));
        mvc.perform(get("/test/business/attachment-type"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("COMMUNITY_ATTACHMENT_TYPE_NOT_ALLOWED"))
                .andExpect(jsonPath("$.params.allowed", containsInAnyOrder("image/png", "application/pdf")));
    }

    @Test
    void forumLimitAnswersItsOwnTypeAndTellsTheLimit() throws Exception {
        mvc.perform(get("/test/business/forum-limit"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(TYPE_BASE + "forum-limit-reached"))
                .andExpect(jsonPath("$.code").value("COMMUNITY_FORUM_LIMIT_REACHED"))
                .andExpect(jsonPath("$.params.max").value(50))
                .andExpect(jsonPath("$.errors", hasSize(0)));
    }

    @Test
    void dependencyFailuresNameTheDependency() throws Exception {
        mvc.perform(get("/test/unavailable-courses"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "30"))
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.params.dependency").value("courses"));
        mvc.perform(get("/test/unavailable"))
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.params", anEmptyMap()));
        mvc.perform(get("/test/business/bad-gateway"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.type").value(TYPE_BASE + "bad-gateway"))
                .andExpect(jsonPath("$.code").value("BAD_GATEWAY"))
                .andExpect(jsonPath("$.params.dependency").value("identity"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"create-transaction", "get-jdbc-connection", "resource-failure", "jpa-system",
        "hibernate-connection", "deep-cause"})
    void poolExhaustionAnswers503WithRetryAfterWhicheverWayItSurfaces(final String how) throws Exception {
        mvc.perform(get("/test/pool/" + how).header(IdentityHeaders.REQUEST_ID, "req-pool"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(header().string("Retry-After", "5"))
                .andExpect(jsonPath("$.type").value(TYPE_BASE + "service-unavailable"))
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.params.dependency").value("database"))
                .andExpect(jsonPath("$.instance").value("/test/pool/" + how))
                .andExpect(jsonPath("$.requestId").value("req-pool"))
                .andExpect(content().string(not(containsString("Hikari"))))
                .andExpect(content().string(not(containsString("JDBC"))))
                .andExpect(content().string(not(containsString("30000"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"data-integrity", "hibernate-constraint", "jpa-system-other",
        "create-transaction-other"})
    void otherPersistenceFailuresStayInternalErrors(final String how) throws Exception {
        mvc.perform(get("/test/pool/" + how))
                .andExpect(status().isInternalServerError())
                .andExpect(header().doesNotExist("Retry-After"))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value("Unexpected error"))
                .andExpect(content().string(not(containsString("duplicate key"))));
    }

    @Test
    void poolExhaustionIsLoggedAtWarnWithoutTheStackTrace() throws Exception {
        final Logger logger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            mvc.perform(get("/test/pool/create-transaction").header(IdentityHeaders.REQUEST_ID, "req-pool"))
                    .andExpect(status().isServiceUnavailable());
        } finally {
            logger.detachAppender(appender);
        }

        assertEquals(1, appender.list.size());
        final ILoggingEvent event = appender.list.get(0);
        assertEquals(Level.WARN, event.getLevel());
        assertEquals(null, event.getThrowableProxy());
        final String message = event.getFormattedMessage();
        assertTrue(message.contains("GET") && message.contains("/test/pool/create-transaction")
                && message.contains("req-pool"), message);
    }

    @Test
    void frameworkErrorsAnswerGenericCodes() throws Exception {
        mvc.perform(get("/test/does-not-exist"))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.errors", hasSize(0)));
        mvc.perform(post("/test/not-found"))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
        mvc.perform(post("/test/validate").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
        mvc.perform(post("/test/validate").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.timestamp", matchesPattern(ISO_INSTANT)));
        mvc.perform(get("/test/security-denied"))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(get("/test/rse-conflict"))
                .andExpect(jsonPath("$.code").value("CONFLICT"));
        mvc.perform(get("/test/rse-forbidden"))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void unexpectedErrorsAnswerInternalErrorWithoutLeakingTheCause() throws Exception {
        mvc.perform(get("/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.params", anEmptyMap()))
                .andExpect(jsonPath("$.errors", hasSize(0)))
                .andExpect(content().string(not(containsString("secret internal detail"))));
    }

    @Test
    void validationErrorsCarryAStableCodeAndParamsPerField() throws Exception {
        mvc.perform(post("/test/validate-codes").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"required\":\"\",\"tooLong\":\"abcdefgh\",\"tooShort\":\"a\","
                                + "\"low\":0,\"high\":11,\"formatted\":\"no digits\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors", hasSize(6)))
                .andExpect(jsonPath("$.errors[?(@.field=='required')].code").value("VALIDATION_REQUIRED"))
                .andExpect(jsonPath("$.errors[?(@.field=='too_long')].code").value("VALIDATION_TOO_LONG"))
                .andExpect(jsonPath("$.errors[?(@.field=='too_long')].params.max").value(5))
                .andExpect(jsonPath("$.errors[?(@.field=='too_short')].code").value("VALIDATION_TOO_SHORT"))
                .andExpect(jsonPath("$.errors[?(@.field=='too_short')].params.min").value(3))
                .andExpect(jsonPath("$.errors[?(@.field=='low')].code").value("VALIDATION_OUT_OF_RANGE"))
                .andExpect(jsonPath("$.errors[?(@.field=='low')].params.min").value(1))
                .andExpect(jsonPath("$.errors[?(@.field=='high')].code").value("VALIDATION_OUT_OF_RANGE"))
                .andExpect(jsonPath("$.errors[?(@.field=='high')].params.max").value(10))
                .andExpect(jsonPath("$.errors[?(@.field=='formatted')].code").value("VALIDATION_INVALID_FORMAT"))
                .andExpect(jsonPath("$.errors[?(@.field=='required')].message").value("must not be blank"));
    }

    @Test
    void validationErrorsNeverEchoTheValueTheClientSent() throws Exception {
        mvc.perform(post("/test/validate-codes").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"required\":\"ok\",\"tooLong\":\"super-secret-value\",\"tooShort\":\"abc\","
                                + "\"low\":5,\"high\":5,\"formatted\":\"12345\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().string(not(containsString("super-secret-value"))));
    }

    @Test
    void parameterValidationErrorsCarryCodeAndParams() throws Exception {
        mvc.perform(get("/test/param").param("page", "0"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("page"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_OUT_OF_RANGE"))
                .andExpect(jsonPath("$.errors[0].params.min").value(1));
    }

    /** Request body used to trigger bean validation. */
    record Payload(@NotBlank String title) {
    }

    /** One constraint of each kind, to check the code of each field error. */
    record CodesPayload(@NotBlank String required, @Size(max = 5) String tooLong, @Size(min = 3) String tooShort,
            @Min(1) int low, @Max(10) int high, @Pattern(regexp = "\\d+") String formatted) {
    }

    /** JSON aliases deliberately differ from the convention used in validation errors. */
    record FieldPathPayload(@JsonProperty("body") @NotBlank String contentMarkdown,
            List<@NotBlank String> tags) {
    }

    /** Enables MVC. */
    @Configuration
    @EnableWebMvc
    static class WebConfig {
    }

    /** Throws one failure per route. */
    @RestController
    static class ThrowingController {

        @GetMapping("/test/not-found")
        String notFound() {
            throw CommunityException.notFound("Post 7 does not exist");
        }

        @GetMapping("/test/access-denied")
        String accessDenied() {
            throw CommunityException.accessDenied("Not yours");
        }

        @GetMapping("/test/rse-not-found")
        String rseNotFound() {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        @GetMapping("/test/rse-conflict")
        String rseConflict() {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }

        @GetMapping("/test/rse-forbidden")
        String rseForbidden() {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }

        @GetMapping("/test/security-denied")
        String securityDenied() {
            throw new AccessDeniedException("denied");
        }

        @PostMapping("/test/validate")
        String validate(@Valid @RequestBody final Payload payload) {
            return payload.title();
        }

        @PostMapping("/test/validate-field-paths")
        String validateFieldPaths(@Valid @RequestBody final FieldPathPayload payload) {
            return payload.contentMarkdown();
        }

        @GetMapping("/test/unavailable")
        String unavailable() {
            throw CommunityException.serviceUnavailable("Users service is down", 30);
        }

        @GetMapping("/test/unavailable-no-hint")
        String unavailableNoHint() {
            throw CommunityException.serviceUnavailable("Users service is down", null);
        }

        @GetMapping("/test/param")
        String param(@RequestParam @Min(1) final int page) {
            return String.valueOf(page);
        }

        @PostMapping("/test/validate-codes")
        String validateCodes(@Valid @RequestBody final CodesPayload payload) {
            return payload.required();
        }

        @GetMapping("/test/unavailable-courses")
        String unavailableCourses() {
            throw CommunityException.serviceUnavailable("Courses is down", 30, "courses");
        }

        @GetMapping("/test/business/{name}")
        String business(@PathVariable final String name) {
            throw switch (name) {
                case "read-only" -> CommunityException.communityReadOnly("Archived");
                case "self-vote" -> CommunityException.selfVote("Own content");
                case "attachment-too-large" -> CommunityException.attachmentTooLarge("Too big", 5_242_880L);
                case "forum-limit" -> CommunityException.forumLimitReached("Too many forums", 50);
                case "attachment-type" -> CommunityException.attachmentTypeNotAllowed("Type",
                        List.of("image/png", "application/pdf"));
                case "challenge-not-found" -> CommunityException.challengeNotFound("No challenge");
                case "challenge-not-published" -> CommunityException.challengeNotPublished("Draft");
                case "resolution-not-allowed-yet" -> CommunityException.resolutionNotAllowedYet("Not yet");
                case "conflict" -> CommunityException.conflict("State");
                case "validation" -> CommunityException.validationFailed("Bad");
                case "access-denied" -> CommunityException.accessDenied("No");
                case "bad-gateway" -> CommunityException.badGateway("Unreadable", "identity");
                default -> CommunityException.notFound("Unknown");
            };
        }

        @GetMapping("/test/pool/{how}")
        String pool(@PathVariable final String how) {
            final SQLTransientConnectionException timeout = new SQLTransientConnectionException(
                    "HikariPool-1 - Connection is not available, request timed out after 30000ms.");
            throw switch (how) {
                case "create-transaction" -> new CannotCreateTransactionException(
                        "Could not open JPA EntityManager for transaction",
                        new JDBCConnectionException("Unable to acquire JDBC Connection", timeout));
                case "get-jdbc-connection" -> new CannotGetJdbcConnectionException(
                        "Failed to obtain JDBC Connection", timeout);
                case "resource-failure" -> new DataAccessResourceFailureException(
                        "Unable to acquire JDBC Connection", timeout);
                case "jpa-system" -> new JpaSystemException(
                        new PersistenceException("Unable to acquire JDBC Connection", timeout));
                case "hibernate-connection" -> new JDBCConnectionException(
                        "Unable to acquire JDBC Connection", timeout);
                case "deep-cause" -> new CannotCreateTransactionException("Could not open JPA EntityManager",
                        new IllegalStateException("wrapper", new RuntimeException("wrapper", timeout)));
                case "data-integrity" -> new DataIntegrityViolationException(
                        "duplicate key value violates unique constraint");
                case "hibernate-constraint" -> new ConstraintViolationException("duplicate key",
                        new SQLException("duplicate key"), "uk_x");
                case "jpa-system-other" -> new JpaSystemException(
                        new PersistenceException("duplicate key", new SQLException("duplicate key")));
                default -> new CannotCreateTransactionException("Could not open JPA EntityManager",
                        new SQLException("duplicate key", "08006"));
            };
        }

        @GetMapping("/test/boom")
        String boom() {
            throw new IllegalStateException("secret internal detail");
        }
    }
}
