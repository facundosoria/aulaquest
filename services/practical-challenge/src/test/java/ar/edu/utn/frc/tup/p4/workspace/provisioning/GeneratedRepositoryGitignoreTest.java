package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The root ignore file of a generated repository must keep the rules of both templates, always ignore the npm
 * build output of a frontend and never grow on a retried provisioning run.
 */
class GeneratedRepositoryGitignoreTest {

    private static final String STACK_GITIGNORE = "target/\n*.class\n";

    private static final String FRONTEND_GITIGNORE = "# Frontend\nnode_modules/\ndist/\ncoverage/\n";

    private static final String FRONTEND_PACKAGE = "frontend/package.json";

    @Test
    void aComposedAngularStackRootIgnoresFrontendBuildOutput() {
        List<WorkspaceFile> current = List.of(
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile(FRONTEND_PACKAGE, "{}"),
                new WorkspaceFile(".gitignore", STACK_GITIGNORE));

        List<WorkspaceFile> additions = GeneratedRepositoryGitignore.composedRoot(current, FRONTEND_GITIGNORE,
                ProgrammingLanguage.JAVA, true);

        String root = contentOf(additions, ".gitignore");
        assertThat(rules(root)).contains("target/", "*.class", "# Frontend", "node_modules/", "dist/",
                "coverage/", ".angular/");
        assertThat(rules(root)).doesNotHaveDuplicates();
        assertThat(contentOf(additions, "components/api/.gitignore")).isEqualTo(STACK_GITIGNORE);
        assertThat(GeneratedRepositoryGitignore.completeRoot(withRoot(current, root))).isEmpty();
    }

    @Test
    void completingOnlyTheDependenciesAddsNoBuildFolderRules() {
        List<WorkspaceFile> files = List.of(
                new WorkspaceFile("frontend/package.json", "{}"),
                new WorkspaceFile(".gitignore", "target/\n"));

        Optional<WorkspaceFile> completed = GeneratedRepositoryGitignore.completeNodeModules(files);

        assertThat(completed).isPresent();
        assertThat(completed.get().content()).isEqualTo("target/\nnode_modules/\n");
        assertThat(GeneratedRepositoryGitignore.completeNodeModules(withRoot(files, completed.get().content())))
                .isEmpty();
        assertThat(GeneratedRepositoryGitignore.completeNodeModules(List.of(new WorkspaceFile("pom.xml", ""))))
                .isEmpty();
    }

    @Test
    void aTemplateWithoutNodeModulesIsCompleted() {
        List<WorkspaceFile> files = List.of(
                new WorkspaceFile("package.json", "{}"),
                new WorkspaceFile(".gitignore", "target/\n"));

        Optional<WorkspaceFile> completed = GeneratedRepositoryGitignore.completeRoot(files);

        assertThat(completed).isPresent();
        assertThat(completed.get().path()).isEqualTo(".gitignore");
        assertThat(completed.get().content()).startsWith("target/\n");
        assertThat(rules(completed.get().content())).contains("node_modules/", ".angular/", "dist/")
                .doesNotHaveDuplicates();
        assertThat(GeneratedRepositoryGitignore.completeRoot(withRoot(files, completed.get().content()))).isEmpty();
    }

    @Test
    void aRepositoryWithoutPackageJsonGetsNoNpmRules() {
        assertThat(GeneratedRepositoryGitignore.completeRoot(List.of(
                new WorkspaceFile("README.md", "# Exercise"),
                new WorkspaceFile(".gitignore", "target/\n")))).isEmpty();
        assertThat(GeneratedRepositoryGitignore.completeRoot(List.of())).isEmpty();
        assertThat(GeneratedRepositoryGitignore.completeRoot(List.of(
                new WorkspaceFile("node_modules/dep/package.json", "{}")))).isEmpty();
        assertThat(GeneratedRepositoryGitignore.completeRoot(null)).isEmpty();
    }

    @Test
    void aSecondProvisioningRunDoesNotDuplicateLines() {
        List<WorkspaceFile> current = List.of(
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile(FRONTEND_PACKAGE, "{}"),
                new WorkspaceFile(".gitignore", STACK_GITIGNORE));
        List<WorkspaceFile> first = GeneratedRepositoryGitignore.composedRoot(current, FRONTEND_GITIGNORE,
                ProgrammingLanguage.JAVA, true);
        String root = contentOf(first, ".gitignore");

        List<WorkspaceFile> afterFirstRun = apply(current, first);
        List<WorkspaceFile> second = GeneratedRepositoryGitignore.composedRoot(afterFirstRun,
                FRONTEND_GITIGNORE, ProgrammingLanguage.JAVA, true);

        assertThat(second).isEmpty();
        assertThat(GeneratedRepositoryGitignore.completeRoot(afterFirstRun)).isEmpty();
        assertThat(rules(root)).doesNotHaveDuplicates();
        assertThat(contentOf(afterFirstRun, ".gitignore")).isEqualTo(root);
    }

    @Test
    void aCSharpComposedRootIgnoresBinAndObjInsteadOfTarget() {
        List<WorkspaceFile> additions = GeneratedRepositoryGitignore.composedRoot(
                List.of(new WorkspaceFile(".gitignore", "**/bin/\n**/obj/\n")), FRONTEND_GITIGNORE,
                ProgrammingLanguage.CSHARP, true);

        assertThat(rules(contentOf(additions, ".gitignore"))).contains("bin/", "obj/", "node_modules/",
                ".angular/", "dist/").doesNotHaveDuplicates().doesNotContain("target/");
    }

    @Test
    void aComposedRootWithoutNpmFrontendOnlyAddsBackendRules() {
        List<WorkspaceFile> additions = GeneratedRepositoryGitignore.composedRoot(
                List.of(new WorkspaceFile("app.csproj", "<Project/>")), null,
                ProgrammingLanguage.CSHARP, false);

        assertThat(rules(contentOf(additions, ".gitignore"))).containsExactly("bin/", "obj/");
        assertThat(additions).hasSize(1);
    }

    @Test
    void anExistingRootGitignoreIsCompletedNotOverwritten() {
        List<WorkspaceFile> files = List.of(
                new WorkspaceFile(FRONTEND_PACKAGE, "{}"),
                new WorkspaceFile(".gitignore", "# Keep this comment\ntarget/\n\ncoverage/\n"));

        String completed = GeneratedRepositoryGitignore.completeRoot(files).orElseThrow().content();

        assertThat(completed).startsWith("# Keep this comment\ntarget/\n\ncoverage/\n");
        assertThat(rules(completed)).contains("node_modules/", ".angular/", "dist/").doesNotHaveDuplicates();
    }

    @Test
    void aGitignoreInThePackageFolderAlreadyCoversNodeModules() {
        assertThat(GeneratedRepositoryGitignore.completeRoot(List.of(
                new WorkspaceFile(FRONTEND_PACKAGE, "{}"),
                new WorkspaceFile("frontend/.gitignore", "node_modules/\n")))).isEmpty();
    }

    @Test
    void aRuleOfAnAncestorGitignoreCoversANestedPackage() {
        assertThat(GeneratedRepositoryGitignore.completeRoot(List.of(
                new WorkspaceFile("frontend/apps/web/package.json", "{}"),
                new WorkspaceFile("frontend/.gitignore", "**/node_modules/\n")))).isEmpty();
    }

    @Test
    void aRootAnchoredRuleDoesNotCoverANestedPackage() {
        assertThat(GeneratedRepositoryGitignore.completeRoot(List.of(
                new WorkspaceFile(FRONTEND_PACKAGE, "{}"),
                new WorkspaceFile(".gitignore", "/node_modules/\n")))).isPresent();
    }

    @Test
    void aNegatedRuleDoesNotCoverNodeModules() {
        assertThat(GeneratedRepositoryGitignore.completeRoot(List.of(
                new WorkspaceFile("package.json", "{}"),
                new WorkspaceFile(".gitignore", "!node_modules/\n")))).isPresent();
    }

    @Test
    void aCrlfRootGitignoreKeepsItsLineEndingsOnRetry() {
        List<WorkspaceFile> current = List.of(
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile(".gitignore", "**/bin/\r\n**/obj/\r\n"));
        List<WorkspaceFile> first = GeneratedRepositoryGitignore.composedRoot(current, FRONTEND_GITIGNORE,
                ProgrammingLanguage.CSHARP, true);
        String root = contentOf(first, ".gitignore");

        assertThat(root).contains("\r\n").doesNotContain("\n\n");
        List<WorkspaceFile> afterFirstRun = apply(current, first);
        assertThat(GeneratedRepositoryGitignore.composedRoot(afterFirstRun, FRONTEND_GITIGNORE,
                ProgrammingLanguage.CSHARP, true)).isEmpty();
    }

    @Test
    void hasPackageJsonIgnoresDependencyFolders() {
        assertThat(GeneratedRepositoryGitignore.hasPackageJson(List.of(
                new WorkspaceFile(FRONTEND_PACKAGE, "{}")))).isTrue();
        assertThat(GeneratedRepositoryGitignore.hasPackageJson(List.of(
                new WorkspaceFile("node_modules/dep/package.json", "{}")))).isFalse();
        assertThat(GeneratedRepositoryGitignore.hasPackageJson(null)).isFalse();
    }

    private static String contentOf(List<WorkspaceFile> files, String path) {
        return files.stream().filter(file -> path.equals(file.path())).map(WorkspaceFile::content)
                .findFirst().orElse(null);
    }

    private static List<WorkspaceFile> withRoot(List<WorkspaceFile> files, String content) {
        return apply(files, List.of(new WorkspaceFile(".gitignore", content)));
    }

    private static List<WorkspaceFile> apply(List<WorkspaceFile> files, List<WorkspaceFile> additions) {
        Map<String, String> tree = new LinkedHashMap<>();
        files.forEach(file -> tree.put(file.path(), file.content()));
        additions.forEach(file -> tree.put(file.path(), file.content()));
        List<WorkspaceFile> result = new ArrayList<>();
        tree.forEach((path, content) -> result.add(new WorkspaceFile(path, content)));
        return result;
    }

    private static List<String> rules(String content) {
        return content.lines().map(String::trim).filter(line -> !line.isEmpty()).toList();
    }
}
