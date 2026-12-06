package ar.edu.utn.frc.tup.p4.publication.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.publication.domain.PublicationDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.List;

import org.junit.jupiter.api.Test;

class HiddenTestsLayoutCheckTest {

    private static final String VALID = "package a; class T { @org.junit.jupiter.api.Test void ok() {} }";
    private static final String BROKEN = "package a;\nclass T {\n  @org.junit.jupiter.api.Test void \"Calculator sum\"() {}\n}";

    @Test
    void aHiddenJavaTestThatIsNotValidJavaIsRefusedWithItsPathAndLine() {
        List<PublicationDiagnostic> problems = HiddenTestsLayoutCheck.problems(
                List.of(new WorkspaceFile("tests/src/test/java/a/T.java", BROKEN)));

        assertThat(problems).singleElement().satisfies(problem -> {
            assertThat(problem.code()).isEqualTo("HIDDEN_TEST_SYNTAX_ERROR");
            assertThat(problem.message()).contains("tests/src/test/java/a/T.java").contains("line 3")
                    .doesNotContain("Calculator sum");
        });
    }

    @Test
    void validHiddenTestsAndTheReferenceSolutionAreAccepted() {
        assertThat(HiddenTestsLayoutCheck.problems(List.of(
                new WorkspaceFile("tests/src/test/java/a/T.java", VALID),
                new WorkspaceFile("tests/reference/a/Solution.java", "not java at all")))).isEmpty();
    }

    @Test
    void aComposedTemplateRefusesAHiddenTestOutsideTheComponents() {
        List<PublicationDiagnostic> problems = HiddenTestsLayoutCheck.problems(List.of(
                new WorkspaceFile("tests/composition-evaluation.json", "{}"),
                new WorkspaceFile("tests/components/api/src/test/java/a/Starter.java", VALID),
                new WorkspaceFile("tests/src/test/java/a/StudentPrefixHiddenTest.java", VALID)));

        assertThat(problems).extracting(PublicationDiagnostic::code).containsExactly("HIDDEN_TEST_OUTSIDE_COMPONENT");
        assertThat(problems.get(0).message()).contains("tests/src/test/java/a/StudentPrefixHiddenTest.java");
    }

    @Test
    void aClassicTemplateKeepsItsHiddenTestsUnderTestsSrc() {
        assertThat(HiddenTestsLayoutCheck.problems(List.of(
                new WorkspaceFile("tests/src/test/java/a/T.java", VALID)))).isEmpty();
    }

    private static final String EVALUATION = "{\"composition_version\": 2, \"selected_components\": [\"api\"], "
            + "\"components\": []}";

    @Test
    void aComposedCSharpTemplateRefusesThePrivateProjectLeftUnderTestsHidden() {
        List<PublicationDiagnostic> problems = HiddenTestsLayoutCheck.problems(List.of(
                new WorkspaceFile("tests/composition-evaluation.json", EVALUATION),
                new WorkspaceFile("tests/hidden/HiddenTests.csproj", "<Project/>"),
                new WorkspaceFile("tests/hidden/packages.lock.json", "{}"),
                new WorkspaceFile("tests/hidden/AdditionTests.cs", "class T {}"),
                new WorkspaceFile("tests/reference/Solution.cs", "class S {}")));

        assertThat(problems).extracting(PublicationDiagnostic::code)
                .containsOnly("HIDDEN_TEST_OUTSIDE_COMPONENT").hasSize(3);
        assertThat(problems).extracting(PublicationDiagnostic::message)
                .anyMatch(message -> message.contains("tests/hidden/AdditionTests.cs"));
    }

    @Test
    void aComposedCSharpTemplateWithItsProjectUnderTheComponentIsAccepted() {
        assertThat(HiddenTestsLayoutCheck.problems(List.of(
                new WorkspaceFile("tests/composition-evaluation.json", EVALUATION),
                new WorkspaceFile("tests/components/api/hidden/HiddenTests.csproj", "<Project/>"),
                new WorkspaceFile("tests/components/api/hidden/packages.lock.json", "{}"),
                new WorkspaceFile("tests/components/api/hidden/AdditionTests.cs", "class T {}")))).isEmpty();
    }

    @Test
    void aClassicCSharpTemplateKeepsItsPrivateProjectUnderTestsHidden() {
        assertThat(HiddenTestsLayoutCheck.problems(List.of(
                new WorkspaceFile("tests/hidden/HiddenTests.csproj", "<Project/>"),
                new WorkspaceFile("tests/hidden/AdditionTests.cs", "class T {}")))).isEmpty();
    }
}
