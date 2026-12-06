package ar.edu.utn.frc.tup.p4.assessment.adjustment.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Focused OpenAPI contract test verifying that SpringDoc publishes the criterion and dimension
 * grade-adjustment request, response, and error schemas in {@code snake_case}.
 */
@SpringBootTest(properties = {"springdoc.show-actuator=false"})
@AutoConfigureMockMvc
@SuppressWarnings("PMD.CommentSize")
class GradeAdjustmentOpenApiTest {

    private static final String ADJUSTMENTS_PATH =
            "/api/practical-challenge/assessment/attempts/{attemptId}/grade-adjustments";

    @Autowired
    private MockMvc mvc;

    @Value("${app.api.public-path}")
    private String publicPath;

    @Test
    void openApiDocumentsCriterionAndDimensionAdjustmentSchemasInSnakeCase() throws Exception {
        String schemas = "$.components.schemas.";
        mvc.perform(get(publicPath + "/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['" + ADJUSTMENTS_PATH + "'].get").exists())
                .andExpect(jsonPath("$.paths['" + ADJUSTMENTS_PATH + "'].post").exists())
                .andExpect(jsonPath(schemas + "CreateGradeAdjustmentRequest.properties.quality").exists())
                .andExpect(jsonPath(schemas + "CreateGradeAdjustmentRequest.properties.reason").exists())
                .andExpect(jsonPath(schemas + "CreateGradeAdjustmentRequest.properties.code_review_id").exists())
                .andExpect(jsonPath(schemas + "CreateGradeAdjustmentRequest.properties.minimums_waived").exists())
                .andExpect(jsonPath(schemas + "CreateGradeAdjustmentRequest.properties.criteria").exists())
                .andExpect(jsonPath(schemas + "CreateGradeAdjustmentRequest.properties.dimensions").exists())
                .andExpect(jsonPath(schemas + "CreateGradeAdjustmentRequest.properties.expected_revision").exists())
                .andExpect(jsonPath(schemas + "CreateGradeAdjustmentRequest.properties.expectedRevision")
                        .doesNotExist())
                .andExpect(jsonPath(schemas + "CriterionEdit.properties.criterion_id").exists())
                .andExpect(jsonPath(schemas + "CriterionEdit.properties.score").exists())
                .andExpect(jsonPath(schemas + "CriterionEdit.properties.criterionId").doesNotExist())
                .andExpect(jsonPath(schemas + "DimensionEdit.properties.dimension").exists())
                .andExpect(jsonPath(schemas + "DimensionEdit.properties.score").exists())
                .andExpect(jsonPath(schemas + "GradeAdjustmentResponse.properties.required_minimums_met").exists())
                .andExpect(jsonPath(schemas + "GradeAdjustmentResponse.properties.criteria_revision").exists())
                .andExpect(jsonPath(schemas + "GradeAdjustmentResponse.properties.criteria").exists())
                .andExpect(jsonPath(schemas + "GradeAdjustmentCriterionResponse.properties.kind.enum")
                        .value(hasItems("CRITERION", "DIMENSION")))
                .andExpect(jsonPath(schemas + "GradeAdjustmentCriterionResponse.properties.criterion_id").exists())
                .andExpect(jsonPath(schemas + "GradeAdjustmentCriterionResponse.properties.effective_weight").exists())
                .andExpect(jsonPath(schemas + "GradeAdjustmentCriterionResponse.properties.score").exists())
                .andExpect(jsonPath(schemas + "GradeAdjustmentCriterionResponse.properties.contribution").exists())
                .andExpect(jsonPath(schemas + "GradeAdjustmentCriterionResponse.properties.minimum").exists())
                .andExpect(jsonPath(schemas + "GradeAdjustmentCriterionResponse.properties.minimum_met").exists())
                .andExpect(jsonPath(schemas + "GradeAdjustmentCriterionResponse.properties.not_applicable").exists())
                .andExpect(jsonPath(schemas + "GradeAdjustmentCriterionResponse.properties.edited").exists())
                .andExpect(jsonPath(schemas + "GradeAdjustmentCriterionResponse.properties.capped").exists())
                .andExpect(jsonPath(schemas + "ErrorApi.properties.code.enum").value(hasItems(
                        "GRADE_ADJUSTMENT_CRITERIA_UNAVAILABLE",
                        "GRADE_ADJUSTMENT_STALE_REVISION",
                        "GRADE_ADJUSTMENT_CRITERIA_DISABLED")));
    }
}
