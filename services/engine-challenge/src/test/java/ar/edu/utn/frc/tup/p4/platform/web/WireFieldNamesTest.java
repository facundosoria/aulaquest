package ar.edu.utn.frc.tup.p4.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Verifies that validation errors expose contract names instead of Java names. */
class WireFieldNamesTest {

    @Test
    void usesTheExplicitRecordWireNameAndPreservesIndexedPaths() {
        assertThat(WireFieldNames.of(RequestBody.class, "approvalThreshold[0].maxScore"))
                .isEqualTo("approval_threshold[0].max_score");
    }

    @Test
    void keepsSingleWordRecordPropertiesUnchanged() {
        assertThat(WireFieldNames.of(RequestBody.class, "title"))
                .isEqualTo("title");
    }

    @Test
    void fallsBackToSnakeCaseForUnknownProperties() {
        assertThat(WireFieldNames.of(RequestBody.class, "unknownField.childValue"))
                .isEqualTo("unknown_field.child_value");
    }

    @Test
    void handlesNullAndAcronymBoundariesWithoutInventingValues() {
        assertThat(WireFieldNames.snakeCase(null)).isNull();
        assertThat(WireFieldNames.snakeCase("requestID")).isEqualTo("request_id");
        assertThat(WireFieldNames.snakeCase("maxScore2Value")).isEqualTo("max_score2_value");
    }

    @Test
    void rewritesOnlyMessagesThatStartWithTheJavaFieldName() {
        assertThat(WireFieldNames.message(
                "approvalThreshold must be positive",
                "approvalThreshold",
                "approval_threshold"))
                .isEqualTo("approval_threshold must be positive");
        assertThat(WireFieldNames.message(
                "must be positive", "approvalThreshold", "approval_threshold"))
                .isEqualTo("must be positive");
        assertThat(WireFieldNames.message(null, "approvalThreshold", "approval_threshold"))
                .isNull();
    }

    @Test
    void fallsBackToSnakeCaseWhenThePathStartsWithoutAProperty() {
        assertThat(WireFieldNames.of(RequestBody.class, "[0].maxScore"))
                .isEqualTo("[0].max_score");
        assertThat(WireFieldNames.of(RequestBody.class, "")).isEmpty();
    }

    @Test
    void namesPlainClassPropertiesTheWayJacksonReadsThem() {
        assertThat(WireFieldNames.of(PlainBody.class, "approvalThreshold"))
                .isEqualTo("approval_threshold");
        assertThat(WireFieldNames.of(PlainBody.class, "missingProperty"))
                .isEqualTo("missing_property");
    }

    private record RequestBody(
            @JsonProperty("approval_threshold") BigDecimal approvalThreshold,
            String title) {
    }

    /** A plain bean, so the non-record lookup path is exercised too. */
    private static class PlainBody {
        @JsonProperty("approval_threshold")
        private BigDecimal approvalThreshold;

        BigDecimal getApprovalThreshold() {
            return approvalThreshold;
        }
    }
}
