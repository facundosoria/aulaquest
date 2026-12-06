package ar.edu.utn.frc.tup.p4.platform.config;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptBusinessException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptAlreadyReversedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotSettledException;
import ar.edu.utn.frc.tup.p4.shared.error.ReversalNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAuthoringEligibilityException;
import ar.edu.utn.frc.tup.p4.platform.web.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import java.util.List;
import java.util.UUID;
import org.springframework.mock.web.MockHttpServletRequest;
import tools.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.models.media.StringSchema;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** Verifies the OpenAPI documents every value of the problem {@code code} (issue #270, part 3). */
class ErrorCodeSchemaTest {

    @Test
    void effectiveReversalResponsesRetainSpecificDocumentedCodes() {
        UUID attempt = UUID.randomUUID();
        GlobalExceptionHandler handler = new GlobalExceptionHandler(new ProblemDetailsFactory(new ObjectMapper()));
        for (AttemptBusinessException failure : List.of(new AttemptAlreadyReversedException(attempt),
                new AttemptNotSettledException(attempt, "not settled"), new ReversalNotFoundException(attempt))) {
            String expected = "ENGINE_" + failure.getCode();
            var response = handler.handleAttemptBusiness(failure, new MockHttpServletRequest());
            assertThat(response.getBody().getProperties()).containsEntry("code", expected);
            assertThat(SpringDocConfig.errorCodeSchema().getEnum()).contains(expected);
        }
    }

    @Test
    void documentsPracticalPreflightAndPassthroughCodes() {
        assertThat(SpringDocConfig.errorCodeSchema().getEnum()).contains(
                PracticalAuthoringEligibilityException.GIT_NOT_CONFIGURED,
                PracticalAuthoringEligibilityException.COURSE_GIT_NOT_CONFIGURED,
                PracticalAuthoringEligibilityException.UNAVAILABLE_CODE,
                "PRACTICAL_STUDENT_GIT_NOT_CONFIGURED", "PRACTICAL_GIT_PROVIDER_RATE_LIMITED",
                "PRACTICAL_WORKSPACE_PROVISIONING");
    }

    @Test
    void theSchemaListsEveryEngineErrorCode() {
        StringSchema schema = SpringDocConfig.errorCodeSchema();

        assertThat(schema.getEnum())
                .containsExactlyElementsOf(Arrays.stream(EngineErrorCode.values()).map(Enum::name).toList());
    }

    @Test
    void theSchemaIsAString() {
        assertThat(SpringDocConfig.errorCodeSchema().getType()).isEqualTo("string");
    }

    @Test
    void theSchemaExplainsWhatTheCodesAreFor() {
        assertThat(SpringDocConfig.errorCodeSchema().getDescription())
                .contains("ENGINE_").contains("VALIDATION_").contains("errors[]");
    }

    @Test
    void theSchemaIsPublishedUnderAStableName() {
        assertThat(SpringDocConfig.ERROR_CODE_SCHEMA).isEqualTo("EngineErrorCode");
    }

    @Test
    void theSchemaIncludesTheFieldAndBusinessCodesOfThisPart() {
        assertThat(SpringDocConfig.errorCodeSchema().getEnum())
                .contains("VALIDATION_REQUIRED", "VALIDATION_OUT_OF_RANGE", "ENGINE_SCORE_ABOVE_MAXIMUM",
                        "ENGINE_PRACTICAL_CONTENT_UNCONFIRMED");
    }
}
