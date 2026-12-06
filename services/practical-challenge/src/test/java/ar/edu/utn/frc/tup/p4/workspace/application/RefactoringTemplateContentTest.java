package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RefactoringTemplateContentTest {

    private static final String MAIN = "src/main/java/ar/edu/utn/Main.java";

    private static final String POM = "pom.xml";

    private static final String README = "README.md";

    private static final String GRADING = "tests/grading.yml";

    private static final String HIDDEN = "tests/src/test/java/ar/edu/utn/hidden/RefactoringTest.java";

    private static final String POLICY = "tests/refactoring.yml";

    private static final String VALID_POLICY = """
            schema_version: 1
            type: REFACTORING
            behavior:
              require_all_regression_tests_pass: true
            maintainability:
              require_improvement: true
              complexity:
                min_improvement_pct: 10
              style:
                max_regression_pct: 0
            """;

    @Test
    void acceptsACompleteRefactoringTemplate() {
        assertThat(missing(complete())).isEmpty();
    }

    @Test
    void reportsTheMissingPolicyManifest() {
        List<WorkspaceFile> files = complete();
        files.removeIf(file -> POLICY.equals(file.path()));

        assertThat(missing(files)).containsExactly(POLICY);
    }

    @Test
    void reportsAnInvalidPolicyManifestWithItsPath() {
        List<WorkspaceFile> files = complete();
        files.removeIf(file -> POLICY.equals(file.path()));
        files.add(new WorkspaceFile(POLICY, VALID_POLICY.replace("type: REFACTORING", "type: BUG_FIXING")));

        assertThat(missing(files)).containsExactly(POLICY);
    }

    @Test
    void keepsTheRegressionSuiteRequirement() {
        List<WorkspaceFile> files = complete();
        files.removeIf(file -> HIDDEN.equals(file.path()));

        assertThat(missing(files)).anyMatch(entry -> entry.startsWith("tests/src/test/java/ar/edu/utn/hidden"));
    }

    @Test
    void theHiddenPolicyWinsOverAMainCopy() {
        List<WorkspaceFile> main = complete();
        main.removeIf(file -> POLICY.equals(file.path()));
        main.add(new WorkspaceFile(POLICY, VALID_POLICY.replace("type: REFACTORING", "type: BUG_FIXING")));
        List<WorkspaceFile> hidden = complete();

        assertThat(ChallengeTemplateContent.missing("", main, hidden, ChallengeType.REFACTORING)).isEmpty();
    }

    @Test
    void acceptsAnIntegrationTestSuffixUnderHidden() {
        List<WorkspaceFile> files = complete();
        files.removeIf(file -> HIDDEN.equals(file.path()));
        files.add(new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/FlowIT.java", "class FlowIT {}"));

        assertThat(missing(files)).isEmpty();
    }

    @Test
    void rejectsANonTestJavaFileUnderHidden() {
        List<WorkspaceFile> files = complete();
        files.removeIf(file -> HIDDEN.equals(file.path()));
        files.add(new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/Helper.java", "class Helper {}"));

        assertThat(missing(files)).anyMatch(entry -> entry.startsWith("tests/src/test/java/ar/edu/utn/hidden"));
    }

    @Test
    void algorithmTemplatesKeepTheirOwnRules() {
        assertThat(ChallengeTemplateContent.missing("", complete(), complete(),
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS)).doesNotContain(POLICY);
    }

    private static List<String> missing(List<WorkspaceFile> files) {
        return ChallengeTemplateContent.missing("", files, files, ChallengeType.REFACTORING);
    }

    private static List<WorkspaceFile> complete() {
        return new ArrayList<>(List.of(
                new WorkspaceFile(MAIN, "class Main {}"),
                new WorkspaceFile(POM, "<project/>"),
                new WorkspaceFile(README, "# Challenge"),
                new WorkspaceFile(GRADING, "version: 1"),
                new WorkspaceFile(HIDDEN, "class RefactoringTest {}"),
                new WorkspaceFile(POLICY, VALID_POLICY)));
    }
}
