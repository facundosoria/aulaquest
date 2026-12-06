package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ProblemResponsesTest {

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void aConflictIsLoggedWithItsReasonAndAnyOtherStatusIsNot() {
        ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger) LoggerFactory
                .getLogger(ProblemResponses.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(
                    new MockHttpServletRequest("POST", "/attempts")));
            ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_CHALLENGE_NOT_FOUND, "missing");
            ProblemResponses.coded(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_REPOSITORY_CONFLICT,
                    "The publication_id does not match the challenge snapshot");

            assertThat(appender.list).hasSize(1);
            assertThat(appender.list.get(0).getLevel()).isEqualTo(Level.WARN);
            assertThat(appender.list.get(0).getFormattedMessage()).contains("HTTP_409", "/attempts",
                    PracticalErrorCode.PRACTICAL_REPOSITORY_CONFLICT.code(),
                    "The publication_id does not match the challenge snapshot");
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    void codedProblemCarriesCodeTitleAndEmptyDefaults() {
        ResponseEntity<ErrorApi> response = ProblemResponses.coded(HttpStatus.NOT_FOUND,
                PracticalErrorCode.PRACTICAL_CHALLENGE_NOT_FOUND, "missing");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        ErrorApi body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getCode()).isEqualTo("PRACTICAL_CHALLENGE_NOT_FOUND");
        assertThat(body.getType()).isEqualTo("https://tpi.utn.frc/errors/challenge-not-found");
        assertThat(body.getTitle()).isEqualTo("Not Found").isEqualTo(body.getError());
        assertThat(body.getDetail()).isEqualTo("missing");
        assertThat(body.getParams()).isEmpty();
        assertThat(body.getErrors()).isEmpty();
    }

    @Test
    void codedProblemKeepsExplicitSlugParamsAndFieldErrors() {
        ErrorFieldApi field = ErrorFieldApi.builder().field("name").code("VALIDATION_REQUIRED").build();
        ErrorApi body = ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "provider-unavailable", "down", Map.of("dependency", "git-provider")).getBody();
        ErrorApi validation = ProblemResponses.body(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                "validation-error", "Bad Request", "invalid", Map.of(), List.of(field));

        assertThat(body).isNotNull();
        assertThat(body.getType()).isEqualTo("https://tpi.utn.frc/errors/provider-unavailable");
        assertThat(body.getCode()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(body.getParams()).containsEntry("dependency", "git-provider");
        assertThat(validation.getErrors()).containsExactly(field);
    }

    @Test
    void instanceIsTheBoundRequestUri() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/challenges/c-1");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        ErrorApi body = ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.NOT_FOUND, "nf", "x")
                .getBody();

        assertThat(body).isNotNull();
        assertThat(body.getInstance()).isEqualTo("/api/v1/challenges/c-1");
    }

    @Test
    void instanceIsNullWithoutARequest() {
        ErrorApi body = ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.NOT_FOUND, "nf", "x")
                .getBody();

        assertThat(body).isNotNull();
        assertThat(body.getInstance()).isNull();
        assertThat(ProblemResponses.currentInstance()).isNull();
    }

    @Test
    void legacyOverloadKeepsItsFieldsWithoutCode() {
        ErrorApi body = ProblemResponses.problem(HttpStatus.CONFLICT, "legacy-slug", "legacy message").getBody();

        assertThat(body).isNotNull();
        assertThat(body.getType()).isEqualTo("https://tpi.utn.frc/errors/legacy-slug");
        assertThat(body.getError()).isEqualTo("Conflict");
        assertThat(body.getMessage()).isEqualTo("legacy message");
        assertThat(body.getDetail()).isEqualTo("legacy message");
        assertThat(body.getStatus()).isEqualTo(409);
        assertThat(body.getCode()).isNull();
        assertThat(body.getParams()).isEmpty();
        assertThat(body.getErrors()).isEmpty();
    }

    @Test
    void aProblemWithoutSlugHasNeitherTypeNorDetail() {
        ErrorApi body = ProblemResponses.problem(HttpStatus.BAD_REQUEST, null, "no type").getBody();

        assertThat(body).isNotNull();
        assertThat(body.getType()).isNull();
        assertThat(body.getDetail()).isNull();
    }
}
