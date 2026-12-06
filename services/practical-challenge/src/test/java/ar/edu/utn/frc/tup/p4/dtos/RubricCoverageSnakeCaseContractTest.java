package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricCodec;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Las claves nuevas de la cobertura de rúbricas viajan en snake_case: los componentes de un desafío, el motivo y el
 * componente de cada criterio, la revisión de aplicabilidad del plan y los campos de componente de un ítem de la
 * rúbrica. Es la red de contrato de los DTO agregados en esta ampliación.
 */
class RubricCoverageSnakeCaseContractTest {

    private static final Pattern SNAKE_CASE = Pattern.compile("^[a-z][a-z0-9]*(_[a-z0-9]+)*$");

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void theComponentsOfAChallengeUseSnakeCaseKeys() throws Exception {
        ChallengeComponentsResponse response = new ChallengeComponentsResponse("c", List.of(
                new ChallengeComponentsResponse.Component("api", "java", "BACKEND", "components/api", "JAVA",
                        List.of(new ChallengeComponentsResponse.Criterion("clear_naming", "Nombres", "PARTIAL",
                                "Sólo una parte")))));

        JsonNode tree = json.readTree(json.writeValueAsString(response));

        assertThat(keys(tree)).allMatch(key -> SNAKE_CASE.matcher(key).matches());
        assertThat(tree.get("components").get(0).has("technology_id")).isTrue();
        assertThat(tree.get("components").get(0).get("criteria").get(0).has("reason")).isTrue();
    }

    @Test
    void theCriteriaViewCarriesTheComponentAndTheReasonInSnakeCase() throws Exception {
        CriteriaView.Item item = new CriteriaView.Item("clear_naming__web", "Nombres claros", true, "MEDIUM", null,
                Map.of(), "PARTIAL", BigDecimal.TEN, BigDecimal.ONE, "web", "TYPESCRIPT", "Sólo una parte");

        JsonNode tree = json.readTree(json.writeValueAsString(item));

        assertThat(keys(tree)).allMatch(key -> SNAKE_CASE.matcher(key).matches());
        assertThat(tree.get("component").asText()).isEqualTo("web");
        assertThat(tree.get("component_language").asText()).isEqualTo("TYPESCRIPT");
        assertThat(tree.get("applicability_reason").asText()).isEqualTo("Sólo una parte");
    }

    @Test
    void theValidationResponseCarriesTheReasonInSnakeCase() throws Exception {
        JsonNode tree = json.readTree(json.writeValueAsString(new RubricValidationResponse.Item("no_dead_code", true,
                "PARTIAL", BigDecimal.TEN, BigDecimal.ONE, "Sólo imports")));

        assertThat(keys(tree)).allMatch(key -> SNAKE_CASE.matcher(key).matches());
        assertThat(tree.has("applicability_reason")).isTrue();
    }

    @Test
    void theRevisionOfAPlanIsWrittenInSnakeCaseAndOmittedWhenTheDocumentIsOlderThanTheField() throws Exception {
        GradingPlanDocument.Item item = new GradingPlanDocument.Item("naming", GradingPlan.Source.DETERMINISTIC,
                GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "clear_naming", BigDecimal.valueOf(100), 1, null,
                new GradingPlanDocument.Configuration("Nombres", "Nombres claros", Map.of()));
        GradingPlanDocument stored = new GradingPlanDocument(1, ProgrammingLanguage.JAVA, BigDecimal.valueOf(60),
                List.of(item), List.of());
        GradingPlanDocument current = new GradingPlanDocument(1, ProgrammingLanguage.JAVA, BigDecimal.valueOf(60),
                List.of(item), List.of(), null, 2);

        JsonNode old = json.readTree(json.writeValueAsString(stored));
        JsonNode written = json.readTree(json.writeValueAsString(current));

        assertThat(old.has("applicability_revision")).isFalse();
        assertThat(written.get("applicability_revision").asInt()).isEqualTo(2);
        assertThat(keys(written)).allMatch(key -> SNAKE_CASE.matcher(key).matches());
    }

    @Test
    void theItemsOfARubricWriteTheComponentInSnakeCase() {
        RubricCodec codec = new RubricCodec();
        RubricDocument.Criteria criteria = new RubricDocument.Criteria(40, PendingPolicy.HOLD, List.of(
                new RubricDocument.Item("clear_naming", true, Importance.MEDIUM, null, Map.of(), "web", "components/web",
                        ProgrammingLanguage.TYPESCRIPT)), 2);

        Map<String, Object> tree = codec.criteriaTree(criteria);

        @SuppressWarnings("unchecked")
        Map<String, Object> item = (Map<String, Object>) ((List<Object>) tree.get("items")).getFirst();
        assertThat(tree).containsKey("applicability_revision");
        assertThat(item).containsKeys("component", "component_root", "component_language");
        assertThat(item.keySet()).allMatch(key -> SNAKE_CASE.matcher(key).matches());
    }

    private static List<String> keys(JsonNode node) {
        List<String> found = new ArrayList<>();
        node.fieldNames().forEachRemaining(found::add);
        node.forEach(child -> {
            if (child.isContainerNode()) {
                found.addAll(keys(child));
            }
        });
        return found;
    }
}
