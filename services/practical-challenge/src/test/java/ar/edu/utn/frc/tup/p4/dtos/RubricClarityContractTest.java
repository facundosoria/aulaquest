package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricCodec;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.services.CriteriaRubricSupport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La claridad de las respuestas de la rúbrica: {@code correctness_minimum} repite el valor de
 * {@code correctness_threshold} sin quitarlo, y el motivo de un criterio parcial o que no aplica viaja con cada
 * criterio que usa el editor.
 */
class RubricClarityContractTest {

    private final ObjectMapper json = new ObjectMapper();

    private final CriteriaCatalog catalog = new CriteriaConfiguration().criteriaCatalog();

    private final CriteriaRubricSupport support = new CriteriaRubricSupport(null, new RubricCodec(), catalog);

    @Test
    void theCorrectionRubricRepeatsTheThresholdUnderTheNameThatSaysWhatItIs() throws Exception {
        JsonNode body = json.readTree(json.writeValueAsString(new CorrectionRubricResponse("custom", "intro", 1,
                "profile", 2, 60.0, new EvaluationRubricResponse.Weights(60, 0, 0, 0), List.of())));

        assertThat(body.get("correctness_threshold").asDouble()).isEqualTo(60.0);
        assertThat(body.get("correctness_minimum").asDouble()).isEqualTo(60.0);
    }

    @Test
    void theEvaluationRubricRepeatsItToo() throws Exception {
        JsonNode body = json.readTree(json.writeValueAsString(new EvaluationRubricResponse("custom", null, "p", 1,
                "intro", 1, ProgrammingLanguage.JAVA, 50.0, new EvaluationRubricResponse.Weights(50, 0, 0, 0), List.of(),
                List.of(), List.of(), null, null, null)));

        assertThat(body.get("correctness_threshold").asDouble()).isEqualTo(50.0);
        assertThat(body.get("correctness_minimum").asDouble()).isEqualTo(50.0);
    }

    @Test
    void aResponseReadBackIgnoresTheDerivedField() throws Exception {
        String written = json.writeValueAsString(new CorrectionRubricResponse("custom", "intro", 1, "profile", 2,
                60.0, new EvaluationRubricResponse.Weights(60, 0, 0, 0), List.of()));

        CorrectionRubricResponse read = json.readValue(written, CorrectionRubricResponse.class);

        assertThat(read.correctnessThreshold()).isEqualTo(60.0);
        assertThat(read.correctnessMinimum()).isEqualTo(60.0);
    }

    @Test
    void aPartialCriterionCarriesWhatItLeavesOutAndAFullOneCarriesNothing() throws Exception {
        RubricDocument document = new RubricDocument(1, ProgrammingLanguage.JAVASCRIPT, null,
                new RubricDocument.Criteria(40, PendingPolicy.HOLD, List.of(
                        new RubricDocument.Item("no_dead_code", true, Importance.MEDIUM, null, Map.of()),
                        new RubricDocument.Item("clear_naming", true, Importance.MEDIUM, null, Map.of()))));

        String partial = support.applicabilityReason(document.criteria().items().get(0), document);
        String full = support.applicabilityReason(document.criteria().items().get(1), document);

        assertThat(partial).isEqualTo("Sólo imports, variables y funciones de nivel superior sin uso");
        assertThat(full).isEmpty();
        JsonNode shown = json.readTree(json.writeValueAsString(new RubricValidationResponse.Item("no_dead_code", true,
                "PARTIAL", BigDecimal.TEN, BigDecimal.TEN, partial)));
        JsonNode fullShown = json.readTree(json.writeValueAsString(new RubricValidationResponse.Item("clear_naming",
                true, "APPLICABLE", BigDecimal.TEN, BigDecimal.TEN, full)));
        assertThat(shown.get("applicability_reason").asText()).isEqualTo(partial);
        assertThat(fullShown.has("applicability_reason")).isFalse();
    }

    @Test
    void aCriterionThatDoesNotApplyExplainsWhy() {
        RubricDocument document = new RubricDocument(1, ProgrammingLanguage.JAVA, null,
                new RubricDocument.Criteria(40, PendingPolicy.HOLD, List.of(
                        new RubricDocument.Item("sql_no_select_star", true, Importance.MEDIUM, null, Map.of()))));

        assertThat(support.applicabilityReason(document.criteria().items().getFirst(), document))
                .contains("consultas SQL");
    }

    @Test
    void theViewOfAStoredRubricShowsTheReasonOfEachItem() {
        RubricDocument document = new RubricDocument(1, ProgrammingLanguage.JAVASCRIPT, null,
                new RubricDocument.Criteria(40, PendingPolicy.HOLD, List.of(
                        new RubricDocument.Item("error_handling", true, Importance.MEDIUM, null, Map.of()))));

        CriteriaView view = support.viewOf(document, null);

        assertThat(view.items().getFirst().applicabilityReason()).isEqualTo("Sólo catch vacíos y throw de un texto");
    }
}
