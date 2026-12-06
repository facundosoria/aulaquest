package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.VisibleTest;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ComponentVisibleTestsTest {

    private static Component component(String id, String technology, ExecutionFunction function, String root,
            List<VisibleTest> tests) {
        return new Component(id, technology, technology + "-rt", function,
                function == ExecutionFunction.FRONTEND ? ExecutionMode.BROWSER_DEV_SERVER : ExecutionMode.HTTP_SERVICE,
                root, List.of(), List.of(), tests, null, null);
    }

    private static CompositionDocument document(Component... components) {
        return new CompositionDocument(CompositionDocument.VERSION, 1, List.of(components));
    }

    @Test
    void aTypeScriptFrontendAdmitsItsOwnVisibleFolderAtAnyRoot() {
        CompositionDocument composition = document(
                component("web", "typescript", ExecutionFunction.FRONTEND, "probets", List.of()));

        assertThat(ComponentVisibleTests.admits(composition, "", "probets/visible/dom.test.ts")).isTrue();
        assertThat(ComponentVisibleTests.directories(composition, "")).containsExactly("probets/visible");
    }

    @Test
    void aSpringBootComponentAdmitsAnyPackageUnderItsPublicTestRoot() {
        CompositionDocument composition = document(
                component("probe1", "java", ExecutionFunction.BACKEND, "components/probe1", List.of()));

        assertThat(ComponentVisibleTests.admits(composition, "",
                "components/probe1/src/test/java/ar/edu/utn/visible/StudentServiceVisibleTest.java")).isTrue();
    }

    @Test
    void anAspNetComponentAdmitsACSharpTestUnderItsVisibleFolder() {
        CompositionDocument composition = document(
                component("probe2", "csharp", ExecutionFunction.BACKEND, "components/probe2", List.of()));

        assertThat(ComponentVisibleTests.admits(composition, "",
                "components/probe2/visible/StudentServiceTests.cs")).isTrue();
    }

    @Test
    void theComponentTechnologyDecidesWhichFilesAreTests() {
        CompositionDocument composition = document(
                component("web", "typescript", ExecutionFunction.FRONTEND, "components/web", List.of()));

        assertThat(ComponentVisibleTests.admits(composition, "", "components/web/visible/FooTest.java")).isFalse();
    }

    @Test
    void aTestOutsideEveryVisibleFolderIsNotAdmitted() {
        CompositionDocument composition = document(
                component("api", "java", ExecutionFunction.BACKEND, "components/api", List.of()),
                component("web", "typescript", ExecutionFunction.FRONTEND, "web", List.of()));

        assertThat(ComponentVisibleTests.admits(composition, "",
                "components/api/src/main/java/ar/edu/utn/FooTest.java")).isFalse();
        assertThat(ComponentVisibleTests.admits(composition, "", "web/tests/a.test.ts")).isFalse();
        assertThat(ComponentVisibleTests.admits(composition, "", "web/src/a.test.ts")).isFalse();
        assertThat(ComponentVisibleTests.admits(composition, "",
                "components/api/src/test/java/ar/edu/utn/hidden/LeakedTest.java")).isFalse();
    }

    @Test
    void aParentSegmentNeverClimbsOutOfTheVisibleFolder() {
        CompositionDocument composition = document(
                component("web", "typescript", ExecutionFunction.FRONTEND, "web", List.of()));

        assertThat(ComponentVisibleTests.admits(composition, "", "web/visible/../src/a.test.ts")).isFalse();
    }

    @Test
    void aBlankOrDotRootNeverAdmitsTheWholeRepository() {
        CompositionDocument composition = document(
                component("web", "typescript", ExecutionFunction.FRONTEND, ".", List.of()),
                component("odd", "typescript", ExecutionFunction.FRONTEND, " ", List.of()));

        assertThat(ComponentVisibleTests.admits(composition, "", "src/a.test.ts")).isFalse();
        assertThat(ComponentVisibleTests.admits(composition, "", "anywhere/a.test.ts")).isFalse();
        assertThat(ComponentVisibleTests.admits(composition, "", "visible/a.test.ts")).isTrue();
    }

    @Test
    void aDeclaredVisibleTestPathInsideTheRootIsAdmittedButNeverTheTestsTree() {
        CompositionDocument composition = document(
                component("api", "java", ExecutionFunction.BACKEND, "components/api", List.of(
                        new VisibleTest("unit", "test", "components/api/src/test/java/acme/visible"))),
                component("evil", "typescript", ExecutionFunction.FRONTEND, "web", List.of(
                        new VisibleTest("t", "test", "tests/hidden"),
                        new VisibleTest("u", "test", "other/visible"))));

        assertThat(ComponentVisibleTests.admits(composition, "",
                "components/api/src/test/java/acme/visible/AcmeTest.java")).isTrue();
        assertThat(ComponentVisibleTests.admits(composition, "", "tests/hidden/a.test.ts")).isFalse();
        assertThat(ComponentVisibleTests.admits(composition, "", "other/visible/a.test.ts")).isFalse();
    }

    @Test
    void aDeclaredPathThatIsTheRootItselfOrEscapesItNeverWidensTheVisibleFolder() {
        CompositionDocument composition = document(
                component("web", "typescript", ExecutionFunction.FRONTEND, "web", List.of(
                        new VisibleTest("root", "test", "web"),
                        new VisibleTest("dot", "test", "web/../other"),
                        new VisibleTest("abs", "test", "/web/src"))));

        assertThat(ComponentVisibleTests.admits(composition, "", "web/src/a.test.ts")).isFalse();
        assertThat(ComponentVisibleTests.admits(composition, "", "other/a.test.ts")).isFalse();
        assertThat(ComponentVisibleTests.directories(composition, "")).containsExactly("web/visible");
    }

    @Test
    void theEditorRootPrefixesEveryDirectory() {
        CompositionDocument composition = document(
                component("web", "typescript", ExecutionFunction.FRONTEND, "web", List.of()));

        assertThat(ComponentVisibleTests.admits(composition, "template", "template/web/visible/a.test.ts")).isTrue();
        assertThat(ComponentVisibleTests.admits(composition, "template", "web/visible/a.test.ts")).isFalse();
        assertThat(ComponentVisibleTests.directories(composition, "template")).containsExactly("template/web/visible");
    }

    @Test
    void noCompositionAdmitsNothing() {
        assertThat(ComponentVisibleTests.admits(null, "", "web/visible/a.test.ts")).isFalse();
        assertThat(ComponentVisibleTests.directories(null, "")).isEmpty();
    }
}
