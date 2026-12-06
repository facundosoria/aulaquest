package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentStarterTests.Starter;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.HiddenTest;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.TaskKind;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.SafeYaml;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class StarterSuitesTest {

    private static final String JAVA_GRADING = """
            # Grading of the challenge, written by the professor.
            schemaVersion: 1
            profile: java21-junit   # the base runner
            suites:
              - id: students
                name: Students   # keep me
                points: 60
                select: { classes: [ar.edu.utn.hidden.StudentTest] }
                scoring: proportional

            # a trailing comment of the professor
            suite_to_component:
              students: api
            """;

    @Test
    void appendsOneSuitePerStarterKeepingEveryOtherByte() {
        Optional<String> edited = StarterSuites.adding(JAVA_GRADING, List.of(javaStarter("java-backend")),
                Set.of("api", "java-backend"));

        assertThat(edited).contains("""
                # Grading of the challenge, written by the professor.
                schemaVersion: 1
                profile: java21-junit   # the base runner
                suites:
                  - id: students
                    name: Students   # keep me
                    points: 60
                    select: { classes: [ar.edu.utn.hidden.StudentTest] }
                    scoring: proportional
                  - id: java-backend-starter
                    name: "java-backend starter"
                    points: 1
                    visibility: score
                    scoring: proportional
                    select:
                      classes: ["ar.edu.utn.hidden.JavaBackendStarterTest"]

                # a trailing comment of the professor
                suite_to_component:
                  students: api
                """);
    }

    @Test
    void keepsTheLineEndingsOfTheFile() {
        String crlf = JAVA_GRADING.replace("\n", "\r\n");

        String edited = StarterSuites.adding(crlf, List.of(javaStarter("java-backend")),
                Set.of("java-backend")).orElseThrow();

        assertThat(edited).isEqualTo(StarterSuites.adding(JAVA_GRADING, List.of(javaStarter("java-backend")),
                Set.of("java-backend")).orElseThrow().replace("\n", "\r\n"));
    }

    /** A file with mixed line endings keeps the ending of every line it had; an added line takes its neighbour's. */
    @Test
    void keepsTheEndingOfEachLineOfAFileWithMixedLineEndings() {
        String mixed = "schemaVersion: 1\r\nprofile: java21-junit\nsuites:\r\n  - id: students\n    points: 60\r\n"
                + "    select: { classes: [ar.edu.utn.hidden.StudentTest] }\r\n# trailing\n";

        String edited = StarterSuites.adding(mixed, List.of(javaStarter("java-backend")),
                Set.of("java-backend")).orElseThrow();

        assertThat(edited).isEqualTo("schemaVersion: 1\r\nprofile: java21-junit\nsuites:\r\n  - id: students\n"
                + "    points: 60\r\n    select: { classes: [ar.edu.utn.hidden.StudentTest] }\r\n"
                + "  - id: java-backend-starter\r\n    name: \"java-backend starter\"\r\n    points: 1\r\n"
                + "    visibility: score\r\n    scoring: proportional\r\n    select:\r\n"
                + "      classes: [\"ar.edu.utn.hidden.JavaBackendStarterTest\"]\r\n# trailing\n");
    }

    @Test
    void aFileWithoutAFinalNewlineGetsNoneAfterTheAddedSuite() {
        String edited = StarterSuites.adding("schemaVersion: 1\nsuites:\n  - id: a\n    points: 1\n"
                + "    select: { classes: [ar.edu.utn.hidden.A] }", List.of(javaStarter("api")), Set.of("api"))
                .orElseThrow();

        assertThat(edited).startsWith("schemaVersion: 1\nsuites:\n  - id: a\n    points: 1\n"
                + "    select: { classes: [ar.edu.utn.hidden.A] }\n  - id: api-starter\n")
                .endsWith("      classes: [\"ar.edu.utn.hidden.ApiStarterTest\"]");
    }

    @Test
    void usesClassSelectorForJUnitAndMSTestAndPathSelectorInClassesForVitest() {
        assertThat(StarterSuites.selector(javaStarter("java-backend")))
                .contains("ar.edu.utn.hidden.JavaBackendStarterTest");
        assertThat(StarterSuites.selector(csharpStarter("csharp-backend")))
                .contains("Exercise.Hidden.CsharpBackendStarterTests");
        assertThat(StarterSuites.selector(javaScriptConsoleStarter("js-api")))
                .contains("hidden/js-api-starter.test.js");
        assertThat(StarterSuites.selector(typeScriptConsoleStarter("ts-api")))
                .contains("hidden/ts-api-starter.test.ts");
        assertThat(StarterSuites.selector(frontendStarter("web", "javascript")))
                .contains("tests/hidden/web-starter.test.js");
        assertThat(StarterSuites.selector(frontendStarter("web", "typescript")))
                .contains("tests/hidden/web-starter.test.ts");

        String edited = StarterSuites.adding("schemaVersion: 1\nsuites: []\n",
                List.of(frontendStarter("web", "javascript")), Set.of("web")).orElseThrow();
        assertThat(suites(edited)).singleElement().satisfies(suite -> assertThat(suite.get("select"))
                .isEqualTo(Map.of("classes", List.of("tests/hidden/web-starter.test.js"))));
        assertThat(edited).doesNotContain("files");
    }

    @Test
    void aStarterOutsideItsComponentFolderOrOfAnotherTechnologyHasNoSelector() {
        Component java = component("api", "java", ExecutionFunction.BACKEND, null);
        String path = "tests/components/api/hidden/api-starter.test.js";

        assertThat(StarterSuites.selector(new Starter(java, new WorkspaceFile(path, ""),
                new HiddenTest("starter", "test", path), List.of()))).isEmpty();
        assertThat(StarterSuites.selector(new Starter(java, new WorkspaceFile("tests/Other.java", ""),
                new HiddenTest("starter", "test", "tests/Other.java"), List.of()))).isEmpty();
    }

    @Test
    void neverReusesAnExistingOrRetiredId() {
        String grading = """
                schemaVersion: 1
                retiredIds: [API-STARTER-2]
                suites:
                - id: Api-Starter
                  points: 10
                  select:
                    classes: [ar.edu.utn.hidden.OtherTest]
                """;

        String edited = StarterSuites.adding(grading, List.of(javaStarter("api")), Set.of("api")).orElseThrow();

        assertThat(suites(edited)).extracting(suite -> (Object) suite.get("id")).containsExactly("Api-Starter", "api-starter-3");
        assertThat(edited).contains("\n- id: api-starter-3\n  name: \"api starter\"\n");
    }

    @Test
    void aStarterSomeSuiteAlreadySelectsGetsNoSecondSuite() {
        String grading = "schemaVersion: 1\nsuites:\n  - id: mine\n    points: 5\n"
                + "    select: { classes: [ar.edu.utn.hidden.ApiStarterTest] }\n";

        assertThat(StarterSuites.adding(grading, List.of(javaStarter("api"), javaStarter("api")), Set.of("api")))
                .isEmpty();
        assertThat(StarterSuites.adding(grading, List.of(), Set.of("api"))).isEmpty();
    }

    @Test
    void leavesTheFileAloneWhenTheEditDoesNotReadBack() {
        assertThat(StarterSuites.adding("{schemaVersion: 1, profile: java21-junit}\n",
                List.of(javaStarter("api")), Set.of("api"))).isEmpty();
        assertThat(StarterSuites.adding("schemaVersion: 1\nsuites: [{id: a, points: 1}]\n",
                List.of(javaStarter("api")), Set.of("api"))).isEmpty();
        assertThat(StarterSuites.adding("suites: [\n", List.of(javaStarter("api")), Set.of("api"))).isEmpty();
        assertThat(StarterSuites.adding(null, List.of(javaStarter("api")), Set.of("api"))).isEmpty();
    }

    /**
     * The read back compares documents, not text: an edit that keeps the YAML readable but changes another key,
     * drops or reorders a suite, or adds another one than expected is refused.
     */
    @Test
    void anEditReadsBackOnlyAsThePreviousDocumentWithTheAddedSuites() {
        String before = "schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: a\n    points: 1\n";
        Map<?, ?> parsed = (Map<?, ?>) SafeYaml.parse(before);
        String suite = "  - id: b\n    points: 1\n";
        Map<String, Object> added = new java.util.LinkedHashMap<>();
        added.put("id", "b");
        added.put("points", 1);

        assertThat(StarterSuites.readsBack(parsed, before + suite, List.of(added))).isTrue();
        assertThat(StarterSuites.readsBack(parsed, before.replace("java21-junit", "java21-spring") + suite,
                List.of(added))).as("another key changed").isFalse();
        assertThat(StarterSuites.readsBack(parsed, before, List.of(added))).as("the suite is missing").isFalse();
        assertThat(StarterSuites.readsBack(parsed, before.replace("id: a", "id: c") + suite, List.of(added)))
                .as("a professor suite changed").isFalse();
        assertThat(StarterSuites.readsBack(parsed, before + "  - [\n", List.of(added))).as("unreadable").isFalse();
        assertThat(StarterSuites.readsBack(parsed, before + suite + suite, List.of(added))).as("one suite too many")
                .isFalse();
    }

    @Test
    void addsTheSuitesKeyWhenTheFileHasNone() {
        String edited = StarterSuites.adding("schemaVersion: 1\nprofile: java21-junit", List.of(javaStarter("api")),
                Set.of("api")).orElseThrow();

        assertThat(edited).startsWith("schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: api-starter\n");
        assertThat(suites(edited)).hasSize(1);
    }

    @Test
    void pointsAreTheDefault() {
        String edited = StarterSuites.adding(JAVA_GRADING, List.of(javaStarter("java-backend")),
                Set.of("java-backend")).orElseThrow();

        Map<?, ?> added = suites(edited).get(1);
        assertThat(added.get("points")).isEqualTo(StarterSuites.DEFAULT_POINTS).isEqualTo(1);
        assertThat(added.get("visibility")).isEqualTo("score");
        assertThat(added.get("scoring")).isEqualTo("proportional");
        assertThat(added.get("name")).isEqualTo("java-backend starter");
        assertThat(suites(edited).get(0).get("points")).isEqualTo(60);
    }

    @Test
    void aSupportComponentGetsNoSuite() {
        assertThat(StarterSuites.adding(JAVA_GRADING, List.of(frontendStarter("web", "javascript")),
                Set.of("api"))).isEmpty();
    }

    @Test
    void aSuiteTheFoldersCannotMapKeepsTheTreeAlone() {
        Starter starter = javaStarter("api");
        String legacy = "schemaVersion: 1\nsuites:\n  - id: old\n    points: 10\n"
                + "    select: { classes: [ar.edu.utn.hidden.OldTest] }\n";
        List<WorkspaceFile> tree = List.of(evaluation("api"), new WorkspaceFile("tests/grading.yml", legacy),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/OldTest.java", "class OldTest {}"),
                starter.file());

        assertThat(StarterSuites.forTree(tree, List.of(starter))).isEmpty();
    }

    /**
     * When no folder holds the class of any suite, the starter's included, the folder rule maps nothing without
     * refusing: the added suite would belong to no component, so the file is left alone.
     */
    @Test
    void aSuiteNoFolderMapsIsNeverAdded() {
        Starter starter = javaStarter("api");
        String legacy = "schemaVersion: 1\nsuites:\n  - id: old\n    points: 10\n"
                + "    select: { classes: [ar.edu.utn.hidden.OldTest] }\n";
        List<WorkspaceFile> tree = List.of(evaluation("api"), new WorkspaceFile("tests/grading.yml", legacy),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/OldTest.java", "class OldTest {}"));

        assertThat(StarterSuites.adding(legacy, List.of(starter), Set.of("api"))).isPresent();
        assertThat(StarterSuites.forTree(tree, List.of(starter))).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("goldenCases")
    void theGoldenGradingFilesAreWhatThePreviewProposes(String golden, List<WorkspaceFile> tree, Starter starter)
            throws IOException {
        List<WorkspaceFile> withStarter = new ArrayList<>(tree);
        withStarter.add(starter.file());
        String withSuite = StarterSuites.forTree(withStarter, List.of(starter)).orElseThrow();
        withStarter.replaceAll(file -> "tests/grading.yml".equals(file.path())
                ? new WorkspaceFile(file.path(), withSuite) : file);

        String stored = SuiteToComponentDerivation.derive(withStarter).orElse(withSuite);

        assertThat(stored).isEqualTo(resource("/golden/starter-suites/" + golden + ".yml"));
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> goldenCases() {
        String csharpBase = """
                schemaVersion: 1
                profile: dotnet10-mstest
                suites:
                  - id: students
                    name: Students
                    points: 100
                    visibility: score
                    scoring: proportional
                    select:
                      classes: [Exercise.Hidden.StudentQueryTests]
                suite_to_component:
                  students: api
                """;
        String javaBase = """
                schemaVersion: 1
                profile: java21-junit
                suites:
                  - id: students
                    name: Students
                    points: 100
                    visibility: score
                    scoring: proportional
                    select:
                      classes: [ar.edu.utn.hidden.StudentQueryTest]
                suite_to_component:
                  students: api
                """;
        WorkspaceFile csharpTest = new WorkspaceFile("tests/components/api/hidden/StudentQueryTests.cs",
                "namespace Exercise.Hidden;\n\n[TestClass]\npublic class StudentQueryTests { }\n");
        WorkspaceFile javaTest = new WorkspaceFile(
                "tests/components/api/src/test/java/ar/edu/utn/hidden/StudentQueryTest.java",
                "package ar.edu.utn.hidden;\n\nclass StudentQueryTest { }\n");
        return Stream.of(
                org.junit.jupiter.params.provider.Arguments.of("csharp-aspnet-plus-java-spring-boot",
                        tree(csharpBase, csharpTest, "api", "java-backend"), javaStarter("java-backend")),
                org.junit.jupiter.params.provider.Arguments.of("java-spring-boot-plus-javascript-console",
                        tree(javaBase, javaTest, "api", "js-console"), javaScriptConsoleStarter("js-console")),
                org.junit.jupiter.params.provider.Arguments.of("csharp-aspnet-plus-javascript-frontend",
                        tree(csharpBase, csharpTest, "api", "web"), frontendStarter("web", "javascript")),
                org.junit.jupiter.params.provider.Arguments.of("java-spring-boot-plus-csharp-aspnet",
                        tree(javaBase, javaTest, "api", "csharp-backend"), csharpStarter("csharp-backend")));
    }

    private static List<WorkspaceFile> tree(String grading, WorkspaceFile baseTest, String... selected) {
        return List.of(evaluation(selected), new WorkspaceFile("tests/grading.yml", grading), baseTest);
    }

    private static WorkspaceFile evaluation(String... selected) {
        return new WorkspaceFile("tests/composition-evaluation.json", "{\"composition_version\":2,"
                + "\"selected_components\":[\"" + String.join("\",\"", selected) + "\"],\"components\":[]}");
    }

    private static String resource(String name) throws IOException {
        try (InputStream in = StarterSuitesTest.class.getResourceAsStream(name)) {
            assertThat(in).as(name).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<?, ?>> suites(String yaml) {
        return (List<Map<?, ?>>) ((Map<?, ?>) SafeYaml.parse(yaml)).get("suites");
    }

    private static Component component(String id, String technology, ExecutionFunction function, String stackId) {
        ExecutionMode mode = function == ExecutionFunction.FRONTEND ? ExecutionMode.BROWSER_DEV_SERVER
                : ExecutionMode.CONSOLE;
        return new Component(id, technology, technology, function, mode, "components/" + id,
                List.of(new Task("run", TaskKind.RUN), new Task("test", TaskKind.TEST)), List.of(), List.of(),
                stackId, null);
    }

    private static Starter javaStarter(String id) {
        return ComponentStarterTests.of(component(id, "java", ExecutionFunction.BACKEND, null)).orElseThrow();
    }

    private static Starter javaScriptConsoleStarter(String id) {
        return ComponentStarterTests.of(component(id, "javascript", ExecutionFunction.BACKEND, null)).orElseThrow();
    }

    private static Starter frontendStarter(String id, String technology) {
        return ComponentStarterTests.of(component(id, technology, ExecutionFunction.FRONTEND, "vite-react"))
                .orElseThrow();
    }

    // C# and TypeScript console starters are built here with the naming of the parallel unit that adds them.
    private static Starter csharpStarter(String id) {
        String pascal = pascal(id);
        String path = "tests/components/" + id + "/hidden/" + pascal + "StarterTests.cs";
        return new Starter(component(id, "csharp", ExecutionFunction.BACKEND, null), new WorkspaceFile(path,
                "namespace Exercise.Hidden;\n\n[TestClass]\npublic class " + pascal + "StarterTests { }\n"),
                new HiddenTest("starter", "test", path), List.of());
    }

    private static String pascal(String id) {
        StringBuilder name = new StringBuilder();
        for (String part : id.split("-")) {
            name.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return name.toString();
    }

    private static Starter typeScriptConsoleStarter(String id) {
        String path = "tests/components/" + id + "/hidden/" + id + "-starter.test.ts";
        return new Starter(component(id, "typescript", ExecutionFunction.BACKEND, null),
                new WorkspaceFile(path, "test('x', () => {});\n"), new HiddenTest("starter", "test", path),
                List.of());
    }
}
