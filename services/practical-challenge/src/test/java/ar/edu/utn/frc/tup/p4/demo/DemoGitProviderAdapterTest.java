package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateWorkspaceCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The demo Git behaves like Git where attempts depend on it: a sha is a frozen
 * snapshot and a branch is a pointer to its latest sha.
 */
class DemoGitProviderAdapterTest {

    private static final String ROOT = "template";

    @Test
    void sanitizesTheDemoJavaScriptTemplateWithoutLosingItsHiddenTests() {
        WorkspaceRepository template = git.createTemplateRepository(course,
                new CreateTemplateCommand("demo://git/base-template-javascript", "demo-org", "js-template", ROOT));
        git.ensureBranch(course, template.httpUrl(), "tests", "main");
        var sanitizer = new ar.edu.utn.frc.tup.p4.workspace.application.TemplateProvisioningSanitizer(
                new ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties());

        var sanitized = sanitizer.sanitize(git, course, template.httpUrl(), () -> true);

        assertThat(git.getRepositoryFiles(course, template.httpUrl(), sanitized.mainSha()))
                .extracting(WorkspaceFile::path).contains("src/index.js")
                .doesNotContain("tests/hidden/index.spec.js");
        assertThat(git.getRepositoryFiles(course, template.httpUrl(), sanitized.testsSha()))
                .extracting(WorkspaceFile::path).contains("tests/hidden/index.spec.js");
        assertThat(git.resolveRef(course, template.httpUrl(), "main").commitSha()).isEqualTo(sanitized.mainSha());
    }

    @Test
    void resolvesBranchesAndKeepsTheImmutableCommitAfterTheBranchAdvances() {
        WorkspaceRepository template = git.createTemplateRepository(course,
                new CreateTemplateCommand("base", "demo-org", "resolved-template", "template"));
        var initial = git.resolveRef(course, template.httpUrl(), "main");
        git.ensureBranch(course, template.httpUrl(), "tests", initial.commitSha());
        CommitResult changed = commitTo(template.httpUrl(), "main", "updated starter");

        assertThat(initial.commitSha()).isEqualTo(template.headCommitSha());
        assertThat(git.resolveRef(course, template.httpUrl(), "tests")).isEqualTo(initial);
        assertThat(git.resolveRef(course, template.httpUrl(), initial.commitSha())).isEqualTo(initial);
        assertThat(git.resolveRef(course, template.httpUrl(), "main").commitSha()).isEqualTo(changed.commitSha());
        assertThat(git.resolveRef(course, template.httpUrl(), "main").treeSha()).isNotEqualTo(initial.treeSha());
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                git.resolveRef(course, template.httpUrl(), "missing-ref"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException.class);
    }

    @Test
    void listsTheTreeOfAnImmutableCommitWithTheObjectIdGitComputes() {
        WorkspaceRepository template = git.createTemplateRepository(course,
                new CreateTemplateCommand("base", "demo-org", "listed-template", "template"));

        assertThat(git.listTree(course, template.httpUrl(), template.headCommitSha()))
                .containsExactly(new GitTreeEntry("README.md", "100644", "blob", 20L,
                        "552338f800ac9a6f8aa6b50a6d389a397a01d9ee"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> git.listTree(course, template.httpUrl(), "main"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException.class);
    }

    @Test
    void readsOnlyTheBlobsThatFitTheBound() {
        WorkspaceRepository template = git.createTemplateRepository(course,
                new CreateTemplateCommand("base", "demo-org", "read-template", "template"));
        List<GitTreeEntry> tree = git.listTree(course, template.httpUrl(), template.headCommitSha());

        assertThat(git.readBlobs(course, template.httpUrl(), template.headCommitSha(), tree, 100))
                .containsOnlyKeys("README.md");
        assertThat(git.readBlobs(course, template.httpUrl(), template.headCommitSha(), tree, 5)).isEmpty();
    }

    @Test
    void aNewJavaTemplateHasPublicContentAtItsImmutableInitialCommit() {
        WorkspaceRepository template = git.createTemplateRepository(course,
                new CreateTemplateCommand("base", "demo-org", "initial-template", "template"));

        assertThat(git.getRepositoryFiles(course, template.httpUrl(), template.headCommitSha()))
                .containsExactly(new WorkspaceFile("README.md", "# Exercise template\n"));
    }

    @Test
    void aNewGlobalTemplateHasPublicContentAtItsImmutableInitialCommit() {
        WorkspaceRepository template = git.createTemplateRepository(global,
                new CreateTemplateCommand("demo://git/base-template", "demo-org", "global-template", "template",
                        "practical-template:d3300000-0000-4000-8000-0000000005c1"));

        assertThat(git.getRepositoryFiles(course, template.httpUrl(), template.headCommitSha()))
                .containsExactly(new WorkspaceFile("README.md", "# Exercise template\n"));
    }

    @Test
    void verifiesTheCompleteDemoSnapshotAndRejectsEditedAttemptBranches() {
        WorkspaceRepository template = git.createTemplateRepository(course,
                new CreateTemplateCommand("base", "demo-org", "verification-template", "template"));
        CommitResult templateCommit = commitTo(template.httpUrl(), "main", "starter");
        CreateWorkspaceCommand command = new CreateWorkspaceCommand(template.httpUrl(), "verification-student",
                "attempt-verification", "student", null, "course");
        WorkspaceRepository workspace = git.getOrCreateStudentRepository(course, command);
        var verified = git.verifyTemplateSnapshot(course, command, workspace, templateCommit.commitSha());
        assertThat(verified.workspaceCommitSha()).isNotEqualTo(verified.templateCommitSha());
        assertThat(verified.treeSha()).hasSize(40);
        commitTo(workspace.httpUrl(), command.branch(), "edited");
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                git.verifyTemplateSnapshot(course, command, workspace, templateCommit.commitSha()))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                git.verifyTemplateSnapshot(course, command, workspace, "unknown-commit"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                git.verifyTemplateSnapshot(course, command, workspace, "main"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException.class);
    }

    private static final String MAIN = ROOT + "/starter/Main.java";

    private final GitCourseConfig course = new GitCourseConfig(GitProviderType.LOCAL, "demo-org", "demo://git");

    private final OrganizationGitRepositoryConfig global = new OrganizationGitRepositoryConfig(GitProviderType.LOCAL,
            "demo-org", java.net.URI.create("demo://git"), 1L);

    private final DemoGitProviderAdapter git = new DemoGitProviderAdapter(ROOT);

    @Test
    void preparedCommitsStayDetachedUntilAnExactCompareAndSwap() {
        String repo = templateWith("initial");
        String initial = git.listBranchRefs(course, repo).getFirst().commitSha();
        var prepared = git.prepareCommit(course, repo, initial,
                new CommitCommand("main", "prepared", "teacher", "teacher@demo",
                        List.of(new WorkspaceFile(MAIN, "candidate")), List.of()));

        assertThat(git.supportsPreparedRefUpdate()).isTrue();
        assertThat(contentAt(repo, "main")).isEqualTo("initial");
        assertThat(contentAt(repo, prepared.commitSha())).isEqualTo("candidate");
        git.updateRefCas(course, repo, "main", initial, prepared.commitSha());
        assertThat(contentAt(repo, "main")).isEqualTo("candidate");
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                git.updateRefCas(course, repo, "main", initial, initial))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException.class);
        assertThat(contentAt(repo, "main")).isEqualTo("candidate");
        git.updateRefCas(course, repo, "topic", null, initial);
        assertThat(git.listBranchRefs(course, repo)).extracting("refName")
                .containsExactlyInAnyOrder("refs/heads/main", "refs/heads/topic");
        git.updateRefCas(course, repo, "topic", initial, null);
        assertThat(git.listBranchRefs(course, repo)).extracting("refName").containsExactly("refs/heads/main");
    }

    @Test
    void readingACommitAfterALaterOneReturnsTheContentOfThatCommit() {
        String repo = studentRepository("repo-a", "attempt-1", templateWith("starter"));

        CommitResult first = commitTo(repo, "attempt-1", "A");
        CommitResult second = commitTo(repo, "attempt-1", "B");

        assertThat(contentAt(repo, first.commitSha())).isEqualTo("A");
        assertThat(contentAt(repo, second.commitSha())).isEqualTo("B");
        assertThat(contentAt(repo, "attempt-1")).isEqualTo("B");
    }

    @Test
    void theTreeOfACommitIsFrozenAndTheNextOneMergesOnTopOfIt() {
        String repo = studentRepository("repo-a", "attempt-1", templateWith("starter"));
        CommitResult first = commitTo(repo, "attempt-1", "A");
        git.commitCode(course, repo, new CommitCommand("attempt-1", "other file", "ana", "ana@demo",
                List.of(new WorkspaceFile(ROOT + "/notes.md", "notes")), List.of()));

        assertThat(git.getFiles(course, repo, first.commitSha(), false)).extracting(WorkspaceFile::path)
                .containsExactly(MAIN);
        assertThat(git.getFiles(course, repo, "attempt-1", false)).extracting(WorkspaceFile::path)
                .containsExactly(ROOT + "/notes.md", MAIN);
    }

    @Test
    void twoAttemptsOfTheSameStudentDoNotOverwriteEachOther() {
        String repo = studentRepository("repo-a", "attempt-1", templateWith("starter"));

        CommitResult one = commitTo(repo, "attempt-1", "solution of attempt 1");
        CommitResult two = commitTo(repo, "attempt-2", "solution of attempt 2");

        assertThat(contentAt(repo, "attempt-1")).isEqualTo("solution of attempt 1");
        assertThat(contentAt(repo, "attempt-2")).isEqualTo("solution of attempt 2");
        assertThat(contentAt(repo, one.commitSha())).isEqualTo("solution of attempt 1");
        assertThat(contentAt(repo, two.commitSha())).isEqualTo("solution of attempt 2");
        assertThat(git.getCommitHistory(course, repo, "attempt-1", 10)).extracting("sha")
                .containsExactly(one.commitSha());
    }

    @Test
    void aNewBranchStartsFromTheDefaultBranchAndTheTemplateIsNeverChanged() {
        String template = templateWith("starter code");
        String repo = studentRepository("repo-b", "attempt-9", template);

        assertThat(contentAt(repo, "main")).isEqualTo("starter code");
        assertThat(contentAt(repo, "attempt-9")).isEqualTo("starter code");
        commitTo(repo, "attempt-9", "changed");

        assertThat(contentAt(repo, "attempt-9")).isEqualTo("changed");
        assertThat(contentAt(repo, "main")).isEqualTo("starter code");
        assertThat(contentAt(template, "main")).isEqualTo("starter code");
    }

    @Test
    void anUnknownReferenceReadsAsEmptyAndDeletionsAreHonoured() {
        String repo = studentRepository("repo-a", "attempt-1", templateWith("starter"));
        CommitResult first = commitTo(repo, "attempt-1", "A");
        git.commitCode(course, repo, new CommitCommand("attempt-1", "delete", "ana", "ana@demo", List.of(),
                List.of(MAIN)));

        assertThat(git.getFiles(course, repo, "no-such-ref", false)).isEmpty();
        assertThat(git.getFiles(course, repo, "attempt-1", false)).isEmpty();
        assertThat(contentAt(repo, first.commitSha())).isEqualTo("A");
    }

    @Test
    void theCreatorSeesTheTestsAndTheStudentDoesNot() {
        WorkspaceRepository template = git.createTemplateRepository(course,
                new CreateTemplateCommand("base", "demo-org", "tpl", "description"));
        git.commitCode(course, template.httpUrl(), new CommitCommand("main", "template", "prof", "prof@demo",
                List.of(new WorkspaceFile(MAIN, "code"), new WorkspaceFile(ROOT + "/tests/private/Hidden.java", "x")),
                List.of()));

        assertThat(git.getFiles(course, template.httpUrl(), "main", false)).extracting(WorkspaceFile::path)
                .containsExactly(MAIN);
        assertThat(git.getFiles(course, template.httpUrl(), "main", true)).hasSize(2);
    }

    private String templateWith(String content) {
        WorkspaceRepository template = git.createTemplateRepository(course,
                new CreateTemplateCommand("base", "demo-org", "tpl-" + content, "description"));
        commitTo(template.httpUrl(), "main", content);
        return template.httpUrl();
    }

    private String studentRepository(String name, String branch, String templateUrl) {
        return git.getOrCreateStudentRepository(course,
                new CreateWorkspaceCommand(templateUrl, name, branch, "student", null, "course")).httpUrl();
    }

    private CommitResult commitTo(String repo, String branch, String content) {
        return git.commitCode(course, repo, new CommitCommand(branch, "save", "ana", "ana@demo",
                List.of(new WorkspaceFile(MAIN, content)), List.of()));
    }

    private String contentAt(String repo, String ref) {
        return git.getFiles(course, repo, ref, false).stream()
                .filter(file -> MAIN.equals(file.path()))
                .map(WorkspaceFile::content)
                .findFirst()
                .orElse(null);
    }

    @Test
    void javascriptDemoStartsFromTheLanguageTemplate() {
        var template = git.createTemplateRepository(course,
                new CreateTemplateCommand("demo://git/base-template-javascript", "demo-org", "js-template", "JS"));
        assertThat(git.getRepositoryFiles(course, template.httpUrl(), "main"))
                .extracting(WorkspaceFile::path)
                .contains("package.json", "index.html", "src/index.js", "src/style.css", "README.md");
        var workspace = git.getOrCreateStudentRepository(course,
                new CreateWorkspaceCommand(template.httpUrl(), "js-student", "main", "student", null, "course"));
        assertThat(git.getRepositoryFiles(course, workspace.httpUrl(), "main"))
                .extracting(WorkspaceFile::path).contains("index.html", "src/index.js", "src/style.css");
    }

}
