package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionWarning;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingSuites;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A selected component whose only suites select its starter hidden test, left
 * as it was generated, scores for any code: the composition verdict warns
 * {@code COMPONENT_STARTER_ONLY} next to {@code COMPONENT_NOT_SCORED}, never
 * blocks publishing, and stops warning once the starter or the suites change.
 */
class ComponentStarterOnlyWarningTest {

    private static final CompositionLimits LIMITS = new CompositionLimits(6, 2,
            CompositionLimits.DEFAULT_MAX_SELECTED_COMPONENTS);

    private static final String CODE = "COMPONENT_STARTER_ONLY";

    private static final String API = "{\"id\":\"api\",\"technology_id\":\"java\",\"runtime_ref\":\"java\","
            + "\"function\":\"BACKEND\",\"mode\":\"CONSOLE\",\"root\":\"components/api\","
            + "\"tasks\":[{\"id\":\"run\",\"kind\":\"RUN\"},{\"id\":\"test\",\"kind\":\"TEST\"}],"
            + "\"depends_on\":[],\"tests\":[]}";

    private static final String ADDED = API.replace("\"api\"", "\"java-backend\"")
            .replace("components/api", "components/java-backend");

    private static final String COMPOSITION = "{\"composition_version\":2,\"catalog_version\":1,\"components\":["
            + API + "," + ADDED + "]}";

    private static final String STARTER = "tests/components/java-backend/src/test/java/ar/edu/utn/hidden/"
            + "JavaBackendStarterTest.java";

    private static final String EVALUATION = "{\"composition_version\":2,\"selected_components\":[\"api\","
            + "\"java-backend\"],\"components\":[{\"component_id\":\"api\",\"source_root\":\"components/api\","
            + "\"hidden_tests\":[{\"id\":\"students\",\"task\":\"test\",\"path\":\"tests/components/api/src/test/"
            + "java/ar/edu/utn/hidden/StudentTest.java\"}]},{\"component_id\":\"java-backend\",\"source_root\":"
            + "\"components/java-backend\",\"hidden_tests\":[{\"id\":\"starter\",\"task\":\"test\",\"path\":\""
            + STARTER + "\"}]}]}";

    private static final String SUITES = """
            schemaVersion: 1
            profile: java21-junit
            suites:
              - id: students
                points: 100
                select: { classes: [ar.edu.utn.hidden.StudentTest] }
              - id: java-backend-starter
                name: "java-backend starter"
                points: 1
                visibility: score
                scoring: proportional
                select:
                  classes: ["ar.edu.utn.hidden.JavaBackendStarterTest"]
            """;

    private static final String MAP = "suite_to_component:\n  students: api\n"
            + "  java-backend-starter: java-backend\n";

    @Test
    void anUnchangedStarterThatIsTheOnlySuiteOfItsComponentWarnsWithoutBlocking() {
        CompositionReadResponse read = read(tree(generated(), SUITES + MAP));

        assertThat(read.publishable()).isTrue();
        assertThat(read.diagnostics()).isEmpty();
        assertThat(read.warnings()).extracting(CompositionWarning::code, CompositionWarning::componentId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(CODE, "java-backend"));
    }

    @Test
    void theStarterSavedWithWindowsLineEndingsIsStillTheGeneratedOne() {
        CompositionReadResponse read = read(tree(generated().replace("\n", "\r\n"), SUITES + MAP));

        assertThat(read.warnings()).extracting(CompositionWarning::code).containsExactly(CODE);
    }

    @Test
    void anEditedStarterNoLongerWarns() {
        String edited = generated().replace("assertTrue(true);", "assertTrue(new Main().works());");

        CompositionReadResponse read = read(tree(edited, SUITES + MAP));

        assertThat(read.warnings()).isEmpty();
    }

    @Test
    void anotherSuiteThatScoresTheComponentRemovesTheWarning() {
        String grading = SUITES + "  - id: own\n    points: 40\n"
                + "    select: { classes: [ar.edu.utn.hidden.OwnTest] }\n" + MAP + "  own: java-backend\n";
        List<WorkspaceFile> files = new ArrayList<>(tree(generated(), grading));
        files.add(new WorkspaceFile("tests/components/java-backend/src/test/java/ar/edu/utn/hidden/OwnTest.java",
                "class OwnTest {}"));

        assertThat(read(files).warnings()).isEmpty();
    }

    @Test
    void aStarterNoSuiteSelectsStaysNotScoredInsteadOfStarterOnly() {
        CompositionReadResponse read = read(tree(generated(), SUITES.substring(0, SUITES.indexOf("  - id: java"))
                + "suite_to_component:\n  students: api\n"));

        assertThat(read.warnings()).extracting(CompositionWarning::code).containsExactly("COMPONENT_NOT_SCORED");
    }

    private static String generated() {
        CompositionDocument document = CompositionParser.parsePublic(COMPOSITION.getBytes(StandardCharsets.UTF_8))
                .document();
        return ComponentStarterTests.of(document.components().get(1)).orElseThrow().file().content();
    }

    private static List<WorkspaceFile> tree(String starter, String grading) {
        return List.of(new WorkspaceFile(CompositionDocument.PATH, COMPOSITION),
                new WorkspaceFile(EvaluationDocument.PATH, EVALUATION),
                new WorkspaceFile("tests/grading.yml", grading),
                new WorkspaceFile("tests/components/api/src/test/java/ar/edu/utn/hidden/StudentTest.java",
                        "class StudentTest {}"),
                new WorkspaceFile(STARTER, starter));
    }

    private static CompositionReadResponse read(List<WorkspaceFile> files) {
        CompositionCapabilityService capabilities = new CompositionCapabilityService(definition -> Optional.empty(),
                LIMITS);
        CompositionValidationService validation = new CompositionValidationService(capabilities, LIMITS);
        validation.setScoringSuites(new GradingSuites());
        CanonicalTemplate template = new CanonicalTemplate(new Baseline(UUID.randomUUID(), "a".repeat(40),
                "b".repeat(40)), files);
        return new CompositionReadService((challengeId, professorId) -> template, validation).read("c1", "p1");
    }
}
