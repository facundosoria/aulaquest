package ar.edu.utn.frc.tup.p4.bugfix.domain;

import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DraftSnapshotTest {

    private static final WorkspaceFile MAIN = new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}");
    private static final WorkspaceFile PACKAGE_TESTS = new WorkspaceFile(
            "src/main/java/com/acme/tests/Util.java", "class Util {}");
    private static final WorkspaceFile VISIBLE = new WorkspaceFile(
            "src/test/java/ar/edu/utn/visible/MainVisibleTest.java", "class MainVisibleTest {}");
    private static final WorkspaceFile HIDDEN = new WorkspaceFile(
            "tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java", "class MainHiddenTest {}");
    private static final WorkspaceFile GRADING = new WorkspaceFile("tests/grading.yml", "version: 1");

    @Test
    void splitsAFilesByRole() {
        DraftSnapshot draft = DraftSnapshot.of(List.of(MAIN, PACKAGE_TESTS, VISIBLE, HIDDEN, GRADING));

        assertThat(draft.production()).containsExactly(MAIN, PACKAGE_TESTS);
        assertThat(draft.visibleTests()).containsExactly(VISIBLE);
        assertThat(draft.privateTests()).containsExactly(HIDDEN, GRADING);
        assertThat(draft.privateClasses()).containsExactly("ar.edu.utn.hidden.MainHiddenTest");
        assertThat(draft.problems()).isEmpty();
    }

    @Test
    void namesWhatIsMissing() {
        assertThat(DraftSnapshot.of(List.of(VISIBLE)).problems()).hasSize(3)
                .anyMatch(problem -> problem.contains("production Java"))
                .anyMatch(problem -> problem.contains("private test"))
                .anyMatch(problem -> problem.contains("tests/grading.yml"));
        assertThat(DraftSnapshot.of(List.of(MAIN, HIDDEN, new WorkspaceFile("tests/grading.yml", " "))).problems())
                .containsExactly("tests/grading.yml");
    }

    @Test
    void flagsTestSourcesOutsideTheMavenTestTree() {
        DraftSnapshot draft = DraftSnapshot.of(List.of(MAIN, HIDDEN, GRADING,
                new WorkspaceFile("src/main/java/ar/edu/utn/StrayTest.java", "class StrayTest {}")));

        assertThat(draft.problems()).containsExactly(
                "test source outside src/test/java: src/main/java/ar/edu/utn/StrayTest.java");
    }

    @Test
    void digestIsStableAcrossOrderAndSeparatorsButSeesEveryEdit() {
        String digest = DraftSnapshot.digestOf(List.of(MAIN, VISIBLE, HIDDEN, GRADING));

        assertThat(DraftSnapshot.digestOf(List.of(GRADING, HIDDEN, VISIBLE, MAIN))).isEqualTo(digest);
        assertThat(DraftSnapshot.digestOf(List.of(MAIN, VISIBLE, HIDDEN,
                new WorkspaceFile("tests\\grading.yml", "version: 1")))).isEqualTo(digest);
        assertThat(DraftSnapshot.digestOf(List.of(MAIN, VISIBLE, HIDDEN,
                new WorkspaceFile("tests/grading.yml", "version: 2")))).isNotEqualTo(digest);
    }

    @Test
    void recognizesPrivateCasesByClass() {
        List<String> privateClasses = List.of("ar.edu.utn.hidden.MainHiddenTest");

        assertThat(DraftSnapshot.isPrivateCase("ar.edu.utn.hidden.MainHiddenTest#fails", privateClasses)).isTrue();
        assertThat(DraftSnapshot.isPrivateCase("MainHiddenTest#fails", privateClasses)).isTrue();
        assertThat(DraftSnapshot.isPrivateCase("ar.edu.utn.hidden.MainHiddenTest$Nested#fails", privateClasses))
                .isTrue();
        assertThat(DraftSnapshot.isPrivateCase("ar.edu.utn.visible.MainVisibleTest#fails", privateClasses)).isFalse();
    }

    private static final WorkspaceFile COMPONENT_TEST = new WorkspaceFile(
            "components/api/src/test/java/ar/edu/utn/visible/ApiTest.java", "class ApiTest {}");

    private static WorkspaceFile composition(String id, String root, boolean stacked) {
        String stack = stacked ? ",\"stack_id\":\"spring-boot\"" : "";
        return new WorkspaceFile(".tpi/composition.json", "{\"composition_version\":2,\"catalog_version\":1,"
                + "\"components\":[{\"id\":\"" + id + "\",\"technology_id\":\"java\",\"runtime_ref\":\"java\","
                + "\"function\":\"BACKEND\",\"mode\":\"HTTP_SERVICE\",\"root\":\"" + root + "\","
                + "\"tasks\":[{\"id\":\"test\",\"kind\":\"TEST\"}],\"depends_on\":[],\"tests\":[]" + stack + "}]}");
    }

    @Test
    void acceptsTestsUnderTheRootOfADeclaredStackComponent() {
        DraftSnapshot draft = DraftSnapshot.of(List.of(composition("api", "components/api", true), COMPONENT_TEST,
                new WorkspaceFile("components/api/src/main/java/ar/edu/utn/App.java", "class App {}")));

        assertThat(draft.misplacedTests()).isEmpty();
    }

    @Test
    void rejectsComponentTestsWithoutADeclaration() {
        assertThat(DraftSnapshot.of(List.of(COMPONENT_TEST)).misplacedTests()).containsExactly(COMPONENT_TEST.path());
    }

    @Test
    void rejectsTestsOfAnotherComponentThanTheDeclaredOne() {
        DraftSnapshot draft = DraftSnapshot.of(List.of(composition("web", "components/web", true), COMPONENT_TEST));

        assertThat(draft.misplacedTests()).containsExactly(COMPONENT_TEST.path());
    }

    @Test
    void acceptsTheVisibleTestsOfADeclaredComponentWhateverItsRootOrStack() {
        assertThat(DraftSnapshot.of(List.of(composition("api", "components/api", false), COMPONENT_TEST))
                .misplacedTests()).isEmpty();
        WorkspaceFile serviceTest = new WorkspaceFile("services/api/src/test/java/ar/edu/utn/visible/ApiTest.java",
                "class ApiTest {}");
        assertThat(DraftSnapshot.of(List.of(composition("api", "services/api", true), serviceTest))
                .misplacedTests()).isEmpty();
        assertThat(DraftSnapshot.of(List.of(composition("api", "services/api", true), COMPONENT_TEST))
                .misplacedTests()).containsExactly(COMPONENT_TEST.path());
    }

    @Test
    void rejectsTestsWhenTheCompositionIsNotReadable() {
        DraftSnapshot draft = DraftSnapshot.of(List.of(new WorkspaceFile(".tpi/composition.json", "{"),
                COMPONENT_TEST));

        assertThat(draft.misplacedTests()).containsExactly(COMPONENT_TEST.path());
    }

    @Test
    void acceptsAPrivateReferenceSolutionWithoutTreatingItAsATest() {
        WorkspaceFile reference = new WorkspaceFile("tests/reference/ar/edu/utn/student/StudentService.java",
                "class StudentService {}");
        DraftSnapshot draft = DraftSnapshot.of(List.of(composition("api", "components/api", true), COMPONENT_TEST,
                reference));

        assertThat(draft.misplacedTests()).isEmpty();
        assertThat(draft.privateTests()).containsExactly(reference);
    }

    @Test
    void keepsRejectingTestsOutsideTheTestTreeOfTheComponent() {
        DraftSnapshot draft = DraftSnapshot.of(List.of(composition("api", "components/api", true),
                new WorkspaceFile("components/api/other/FooTest.java", "x")));

        assertThat(draft.misplacedTests()).containsExactly("components/api/other/FooTest.java");
    }

    private static DraftSnapshot withComponent(WorkspaceFile... files) {
        List<WorkspaceFile> all = new java.util.ArrayList<>();
        all.add(composition("api", "components/api", true));
        all.addAll(List.of(files));
        return DraftSnapshot.of(all);
    }

    @Test
    void readsBackslashSeparatorsOfAComponentTestLikeSlashes() {
        DraftSnapshot draft = withComponent(new WorkspaceFile(
                "components\\api\\src\\test\\java\\ar\\edu\\utn\\visible\\FooTest.java", "class FooTest {}"));

        assertThat(draft.misplacedTests()).isEmpty();
        assertThat(draft.visibleTests()).extracting(WorkspaceFile::path)
                .containsExactly("components/api/src/test/java/ar/edu/utn/visible/FooTest.java");
    }

    @Test
    void doesNotAcceptAFolderThatOnlyLooksLikeTheDeclaredRoot() {
        for (String lookalike : List.of("components/api2/src/test/java/FooTest.java",
                "components/api-v2/src/test/java/FooTest.java", "components/ap/src/test/java/FooTest.java",
                "xcomponents/api/src/test/java/FooTest.java")) {
            assertThat(withComponent(new WorkspaceFile(lookalike, "x")).misplacedTests())
                    .as(lookalike).containsExactly(lookalike);
        }
    }

    @Test
    void doesNotAcceptADifferentCaseOfTheDeclaredRoot() {
        WorkspaceFile upperCase = new WorkspaceFile("Components/api/src/test/java/FooTest.java", "x");

        assertThat(withComponent(upperCase).misplacedTests()).containsExactly(upperCase.path());
    }

    @Test
    void rejectsParentSegmentsEvenInsideTheDeclaredRoot() {
        for (String traversal : List.of(
                "components/api/src/test/java/../../../../x/FooTest.java",
                "components/api/src/test/java/ar/../../../../../tests/src/test/java/ar/edu/utn/hidden/X.java",
                "components/api/src/test/java/..\\..\\FooTest.java")) {
            assertThat(withComponent(new WorkspaceFile(traversal, "x")).misplacedTests())
                    .as(traversal).hasSize(1);
        }
    }

    @Test
    void rejectsParentSegmentsInsideTheCanonicalTreesToo() {
        DraftSnapshot draft = DraftSnapshot.of(List.of(
                new WorkspaceFile("src/test/java/../../escape/FooTest.java", "x"),
                new WorkspaceFile("tests/src/test/java/../../../escape/HiddenTest.java", "x")));

        assertThat(draft.misplacedTests()).hasSize(2);
    }

    @Test
    void ignoresFilesThatAreNotJavaSourcesWhenLookingForMisplacedTests() {
        DraftSnapshot draft = withComponent(
                new WorkspaceFile("components/api/src/test/resources/application-test.properties", "a=b"),
                new WorkspaceFile("components/api/other/notes.txt", "x"));

        assertThat(draft.misplacedTests()).isEmpty();
    }

    @Test
    void doesNotAcceptARootThatIsNestedOrWritesATrailingSlash() {
        WorkspaceFile nested = new WorkspaceFile("components/api/sub/src/test/java/FooTest.java", "x");
        for (String root : List.of("components/api/", "components/api/sub", "./components/api")) {
            DraftSnapshot draft = DraftSnapshot.of(List.of(composition("api", root, true), nested,
                    COMPONENT_TEST));

            assertThat(draft.misplacedTests()).as(root).contains(COMPONENT_TEST.path());
            if (!"components/api/sub".equals(root)) {
                assertThat(draft.misplacedTests()).as(root).contains(nested.path());
            }
        }
    }

    @Test
    void aCompleteComposedDraftReportsNoProblem() {
        DraftSnapshot draft = withComponent(
                new WorkspaceFile("components/api/src/main/java/ar/edu/utn/App.java", "class App {}"),
                COMPONENT_TEST, HIDDEN, GRADING);

        assertThat(draft.problems()).isEmpty();
        assertThat(draft.misplacedTests()).isEmpty();
        assertThat(draft.privateClasses()).containsExactly("ar.edu.utn.hidden.MainHiddenTest");
    }

    @Test
    void aComposedDraftStillNamesWhatIsMissing() {
        DraftSnapshot draft = withComponent(COMPONENT_TEST);

        assertThat(draft.problems()).contains("at least one production Java source", "tests/grading.yml")
                .anyMatch(problem -> problem.contains("at least one private test"));
    }

    @Test
    void theDigestSeesAComponentTestEditAndIgnoresSeparators() {
        WorkspaceFile slash = new WorkspaceFile("components/api/src/test/java/FooTest.java", "class A {}");
        WorkspaceFile backslash = new WorkspaceFile("components\\api\\src\\test\\java\\FooTest.java", "class A {}");
        WorkspaceFile edited = new WorkspaceFile("components/api/src/test/java/FooTest.java", "class B {}");

        assertThat(withComponent(slash).digest()).isEqualTo(withComponent(backslash).digest());
        assertThat(withComponent(slash).digest()).isNotEqualTo(withComponent(edited).digest());
    }

    private static final WorkspaceFile COMPONENT_HIDDEN = new WorkspaceFile(
            "tests/components/api/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java", "class H {}");

    @Test
    void acceptsAndNamesThePrivateTestsOfADeclaredStackComponent() {
        DraftSnapshot draft = DraftSnapshot.of(List.of(composition("api", "components/api", true), COMPONENT_TEST,
                new WorkspaceFile("components/api/src/main/java/ar/edu/utn/App.java", "class App {}"),
                COMPONENT_HIDDEN, GRADING));

        assertThat(draft.misplacedTests()).isEmpty();
        assertThat(draft.privateClasses()).containsExactly("ar.edu.utn.hidden.StudentPrefixHiddenTest");
        assertThat(draft.problems()).isEmpty();
    }

    @Test
    void rejectsPrivateComponentTestsWithoutADeclaredStackComponent() {
        assertThat(DraftSnapshot.of(List.of(COMPONENT_HIDDEN, GRADING)).misplacedTests())
                .containsExactly(COMPONENT_HIDDEN.path());
        assertThat(DraftSnapshot.of(List.of(composition("web", "components/web", true), COMPONENT_HIDDEN))
                .misplacedTests()).containsExactly(COMPONENT_HIDDEN.path());
    }

    @Test
    void keepsRejectingPrivateTestsOutsideTheTestTreeOfTheComponent() {
        WorkspaceFile stray = new WorkspaceFile("tests/components/api/other/FooTest.java", "x");
        assertThat(DraftSnapshot.of(List.of(composition("api", "components/api", true), stray)).misplacedTests())
                .containsExactly(stray.path());
    }
}
