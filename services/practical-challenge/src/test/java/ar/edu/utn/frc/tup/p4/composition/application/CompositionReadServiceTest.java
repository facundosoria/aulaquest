package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The authoritative read of the composition of a challenge from its canonical refs. */
class CompositionReadServiceTest {

    private static final String MAIN = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);
    private static final UUID VERSION = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final CompositionLimits LIMITS = new CompositionLimits(6);

    private static String fixture(String name) {
        return CompositionParserTest.fixture(name);
    }

    private static CompositionReadService service(CanonicalTemplate template) {
        CompositionCapabilityService capabilities = new CompositionCapabilityService(
                definition -> Optional.empty(), LIMITS);
        return new CompositionReadService((challengeId, professorId) -> template,
                new CompositionValidationService(capabilities, LIMITS));
    }

    private static CanonicalTemplate at(WorkspaceFile... files) {
        return new CanonicalTemplate(new Baseline(VERSION, MAIN, TESTS), List.of(files));
    }

    @Test
    void aTemplateWithoutTheCompositionFileIsAbsentButKeepsItsBaseline() {
        CompositionReadResponse response = service(at(new WorkspaceFile("README.md", "x"))).read("c1", "p1");

        assertThat(response.status()).isEqualTo("ABSENT");
        assertThat(response.components()).isEmpty();
        assertThat(response.baseline().mainSha()).isEqualTo(MAIN);
        assertThat(response.baseline().testsSha()).isEqualTo(TESTS);
        assertThat(response.baseline().versionId()).isEqualTo(VERSION.toString());
        assertThat(response.challengeId()).isEqualTo("c1");
    }

    @Test
    void theReadAnswerCarriesTheWarningOfASelectedComponentThatDoesNotScore() {
        CompositionReadResponse response = service(at(
                new WorkspaceFile(".tpi/composition.json",
                        fixture("two-java-backends.json").replace("HTTP_SERVICE", "CONSOLE")),
                new WorkspaceFile("tests/composition-evaluation.json", "{\"composition_version\": 2, "
                        + "\"selected_components\": [\"api-a\"], \"components\": []}"))).read("c1", "p1");

        assertThat(response.publishable()).isTrue();
        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.warnings()).extracting(item -> item.code() + ":" + item.componentId())
                .containsExactly("COMPONENT_NOT_SCORED:api-a");
    }

    @Test
    void theReadAnswerReturnsTheNameTheTeacherGaveAComponent() throws Exception {
        String named = fixture("java-angular-v1-isomorphic.json")
                .replaceFirst("\"id\": \"api\",", "\"id\": \"api\", \"display_name\": \"API de alumnos\",");

        CompositionReadResponse response = service(at(new WorkspaceFile(".tpi/composition.json", named)))
                .read("c1", "p1");

        assertThat(response.components().get(0).displayName()).isEqualTo("API de alumnos");
        assertThat(response.components().get(1).displayName()).isNull();
        // On the wire the name is `display_name`, and a component without one does not carry the key.
        var json = new ObjectMapper().readTree(new ObjectMapper().writeValueAsString(response));
        assertThat(json.get("components").get(0).get("display_name").asText()).isEqualTo("API de alumnos");
        assertThat(json.get("components").get(1).has("display_name")).isFalse();
    }

    @Test
    void thePublicTopologyIsExposedComponentByComponent() {
        CompositionReadResponse response = service(at(
                new WorkspaceFile(".tpi/composition.json", fixture("java-angular-v1-isomorphic.json")))).read("c1", "p1");

        assertThat(response.status()).isEqualTo("PRESENT");
        assertThat(response.compositionSha256()).hasSize(64);
        assertThat(response.components()).extracting(view -> view.id()).containsExactly("api", "web");
        assertThat(response.components().get(0).visibleTests()).extracting(test -> test.path())
                .containsExactly("src/test/java");
        assertThat(response.components().get(1).root()).isEqualTo("frontend");
        assertThat(response.v1Projection().compatible()).isTrue();
    }

    @Test
    void theStackIdOfAComponentIsExposedAndAbsentOtherwise() throws Exception {
        String stacked = fixture("java-angular-v1-isomorphic.json").replaceFirst("\"tests\": \\[",
                "\"stack_id\": \"spring-boot\", \"tests\": [");
        com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();

        CompositionReadResponse with = service(at(new WorkspaceFile(".tpi/composition.json", stacked)))
                .read("c1", "p1");
        CompositionReadResponse without = service(at(new WorkspaceFile(".tpi/composition.json",
                fixture("java-angular-v1-isomorphic.json")))).read("c1", "p1");

        assertThat(with.components().get(0).stackId()).isEqualTo("spring-boot");
        assertThat(json.writeValueAsString(with.components().get(0))).contains("\"stack_id\":\"spring-boot\"");
        assertThat(json.writeValueAsString(without)).doesNotContain("stack_id");
        assertThat(with.v1Projection().compatible()).isFalse();
    }

    @Test
    void hiddenTestsAreOnlyCountedAndNeverNamed() throws Exception {
        CompositionReadResponse response = service(at(
                new WorkspaceFile(".tpi/composition.json", fixture("two-java-backends.json")),
                new WorkspaceFile("tests/composition-evaluation.json", fixture("two-java-backends.evaluation.json"))))
                .read("c1", "p1");

        assertThat(response.selectedComponents()).containsExactly("api-a", "api-b");
        var hidden = response.components().stream().filter(view -> view.id().equals("api-b")).findFirst().orElseThrow();
        assertThat(hidden.evaluation().selected()).isTrue();
        assertThat(hidden.evaluation().hiddenTestCount()).isEqualTo(1);
        String json = new ObjectMapper().writeValueAsString(response);
        assertThat(json).doesNotContain("SecretOrdersTest").doesNotContain("api-b-secret-orders")
                .doesNotContain("tests/components");
    }

    @Test
    void anUnreadableCompositionIsInvalidWithoutEchoingItsContent() throws Exception {
        CompositionReadResponse response = service(at(
                new WorkspaceFile(".tpi/composition.json", "{\"composition_version\": 2, \"secret_marker\": 1}")))
                .read("c1", "p1");

        assertThat(response.status()).isEqualTo("INVALID");
        assertThat(response.components()).isEmpty();
        assertThat(response.diagnostics()).extracting(item -> item.code()).contains("COMPOSITION_DOCUMENT_INVALID");
        assertThat(new ObjectMapper().writeValueAsString(response)).doesNotContain("secret_marker");
    }

    @Test
    void aTemplateServedFromTheSnapshotHasNoBaselineToSave() {
        CompositionReadResponse response = service(new CanonicalTemplate(null, List.of())).read("c1", "p1");

        assertThat(response.baseline()).isNull();
        assertThat(response.status()).isEqualTo("ABSENT");
    }

    @Test
    void anAbsentTestsBranchIsReportedAsNullNotAsAFakeSha() {
        CompositionReadResponse response = service(new CanonicalTemplate(new Baseline(null, MAIN, null),
                List.of())).read("c1", "p1");

        assertThat(response.baseline().testsSha()).isNull();
        assertThat(response.baseline().versionId()).isNull();
    }
}
