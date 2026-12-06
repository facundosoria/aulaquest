package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateProvisioningSanitizer.SanitizedTemplate;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.StackCompositionSeed;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The layout of a stack challenge refuses a generated repository that carries no file: the pinned template
 * contributed nothing, and reporting it as laid out would hand the student an empty workspace.
 */
class StackTemplateLayouterTest {

    private static final GitCourseConfig COURSE = new GitCourseConfig(GitProviderType.GITHUB, "org",
            "https://api.github.com", 42L);

    private static final WorkspaceRepository GENERATED = new WorkspaceRepository("repo-id",
            "https://git.test/org/challenge-1-template", "main", "head-sha");

    private static final StackTemplateLayouter.Target CSHARP_STACK = new StackTemplateLayouter.Target(
            "aspnet-core-efcore-sqlite", ProgrammingLanguage.CSHARP, FrontendKind.NONE);

    private static StackTemplateLayouter layouter() {
        return new StackTemplateLayouter(new BaseTemplateResolver(), null, path -> false, null);
    }

    @Test
    void aGeneratedRepositoryWithNoFileIsRefusedInsteadOfReportedAsLaidOut() {
        GitProviderPort provider = mock(GitProviderPort.class);
        when(provider.getRepositoryFiles(any(), any(), any())).thenReturn(List.of());

        assertThatThrownBy(() -> layouter().apply(provider, COURSE, GENERATED, CSHARP_STACK,
                Optional.empty(), () -> true))
                .isInstanceOf(WorkspaceNotConfiguredException.class)
                .hasMessageContaining("aspnet-core-efcore-sqlite")
                .hasMessageContaining("empty");
    }

    private static final String CLASSIC_HIDDEN_TEST = "tests/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java";

    private static final StackTemplateLayouter.Target SPRING_STACK = new StackTemplateLayouter.Target(
            "spring-boot", ProgrammingLanguage.JAVA, FrontendKind.NONE);

    @Test
    void theClassicHiddenTestsOfAStackTemplateMoveUnderTheHiddenFolderOfTheBackendComponent() {
        GitProviderPort provider = mock(GitProviderPort.class);
        when(provider.getRepositoryFiles(any(), any(), any())).thenReturn(List.of(
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("tests/grading.yml", "schemaVersion: 1"),
                new WorkspaceFile("tests/reference/ar/edu/utn/student/StudentService.java", "// reference"),
                new WorkspaceFile(CLASSIC_HIDDEN_TEST, "// hidden")));
        when(provider.commitCode(any(), any(), any())).thenReturn(new CommitResult("sha", "main",
                java.time.Instant.EPOCH));
        StackTemplateLayouter layouter = new StackTemplateLayouter(new BaseTemplateResolver(), null,
                path -> path.startsWith("tests/"), null);

        layouter.apply(provider, COURSE, GENERATED, SPRING_STACK, Optional.empty(), () -> true);

        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitCode(any(), any(), command.capture());
        assertThat(command.getValue().files()).contains(new WorkspaceFile(
                "tests/components/api/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java", "// hidden"));
        assertThat(command.getValue().deletedPaths()).contains(CLASSIC_HIDDEN_TEST)
                .doesNotContain("tests/grading.yml", "tests/reference/ar/edu/utn/student/StudentService.java");
    }

    @Test
    void theHiddenMsTestProjectOfACSharpStackTemplateMovesUnderTheHiddenFolderOfTheBackendComponent() {
        GitProviderPort provider = mock(GitProviderPort.class);
        when(provider.getRepositoryFiles(any(), any(), any())).thenReturn(List.of(
                new WorkspaceFile("src/Exercise/Exercise.csproj", "<Project/>"),
                new WorkspaceFile("tests/grading.yml", "schemaVersion: 1"),
                new WorkspaceFile("tests/reference/Solution.cs", "// reference"),
                new WorkspaceFile("tests/hidden/HiddenTests.csproj", "<Project/>"),
                new WorkspaceFile("tests/hidden/packages.lock.json", "{}"),
                new WorkspaceFile("tests/hidden/AdditionTests.cs", "// hidden")));
        when(provider.commitCode(any(), any(), any())).thenReturn(new CommitResult("sha", "main",
                java.time.Instant.EPOCH));
        StackTemplateLayouter layouter = new StackTemplateLayouter(new BaseTemplateResolver(), null,
                path -> path.startsWith("tests/"), null);

        layouter.apply(provider, COURSE, GENERATED, CSHARP_STACK, Optional.empty(), () -> true);

        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitCode(any(), any(), command.capture());
        assertThat(command.getValue().files()).contains(
                new WorkspaceFile("tests/components/api/hidden/HiddenTests.csproj", "<Project/>"),
                new WorkspaceFile("tests/components/api/hidden/packages.lock.json", "{}"),
                new WorkspaceFile("tests/components/api/hidden/AdditionTests.cs", "// hidden"));
        assertThat(command.getValue().deletedPaths()).contains("tests/hidden/HiddenTests.csproj",
                "tests/hidden/packages.lock.json", "tests/hidden/AdditionTests.cs")
                .doesNotContain("tests/grading.yml", "tests/reference/Solution.cs");
    }

    @Test
    void aTreeWithItsHiddenTestsAlreadyUnderTheBackendComponentIsNotCommittedAgain() {
        GitProviderPort provider = mock(GitProviderPort.class);
        when(provider.getRepositoryFiles(any(), any(), any())).thenReturn(List.of(
                new WorkspaceFile("components/api/pom.xml", "<project/>"),
                new WorkspaceFile(".gitignore", "target/\n"),
                new WorkspaceFile("components/api/.gitignore", "target/\n"),
                new WorkspaceFile("tests/components/api/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java",
                        "// hidden")));

        String head = new StackTemplateLayouter(new BaseTemplateResolver(), null, path -> path.startsWith("tests/"),
                null).apply(provider, COURSE, GENERATED, SPRING_STACK, Optional.empty(), () -> true);

        assertThat(head).isEqualTo("head-sha");
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void aTestsBranchWhoseHiddenTestsAlreadySitUnderTheBackendComponentKeepsItsHead() {
        GitProviderPort provider = mock(GitProviderPort.class);
        when(provider.getRepositoryFiles(any(), any(), any())).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "schemaVersion: 1"),
                new WorkspaceFile("tests/reference/ar/edu/utn/student/StudentService.java", "// reference"),
                new WorkspaceFile("tests/components/api/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java",
                        "// hidden")));
        SanitizedTemplate sanitized = new SanitizedTemplate("main-sha", "tests-sha");

        SanitizedTemplate relocated = layouter().relocateTestsBranchHiddenTests(provider, COURSE,
                GENERATED.httpUrl(), sanitized, ProgrammingLanguage.JAVA, () -> true);

        assertThat(relocated).isEqualTo(sanitized);
        verify(provider, never()).prepareCommit(any(), any(), any(), any());
        verify(provider, never()).updateRefCas(any(), any(), any(), any(), any());
    }

    @Test
    void aClassicHiddenTestBesideADifferentComponentCopyKeepsTheComponentCopyAndDropsTheClassicOne() {
        GitProviderPort provider = mock(GitProviderPort.class);
        when(provider.getRepositoryFiles(any(), any(), any())).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "schemaVersion: 1"),
                new WorkspaceFile("tests/hidden/HiddenTests.csproj", "<Project>classic</Project>"),
                new WorkspaceFile("tests/components/api/hidden/HiddenTests.csproj", "<Project>component</Project>")));
        when(provider.prepareCommit(any(), any(), any(), any()))
                .thenReturn(new PreparedCommit("prepared", "tests-sha"));
        when(provider.updateRefCas(any(), any(), any(), any(), any())).thenReturn(new CommitResult("relocated",
                "tests", java.time.Instant.EPOCH));

        SanitizedTemplate relocated = layouter().relocateTestsBranchHiddenTests(provider, COURSE,
                GENERATED.httpUrl(), new SanitizedTemplate("main-sha", "tests-sha"), ProgrammingLanguage.CSHARP,
                () -> true);

        assertThat(relocated).isEqualTo(new SanitizedTemplate("main-sha", "relocated"));
        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).prepareCommit(any(), any(), org.mockito.ArgumentMatchers.eq("tests-sha"), command.capture());
        assertThat(command.getValue().files()).isEmpty();
        assertThat(command.getValue().deletedPaths()).containsExactly("tests/hidden/HiddenTests.csproj");
    }

    @Test
    void aBlankComponentCopyIsNotAllowedToHideTheClassicHiddenTest() {
        List<WorkspaceFile> tests = List.of(
                new WorkspaceFile("tests/hidden/HiddenTests.csproj", "<Project/>"),
                new WorkspaceFile("tests/components/api/hidden/HiddenTests.csproj", " "));

        assertThatThrownBy(() -> StackTemplateLayout.testsBranchHiddenTestsUnderBackendComponent(tests,
                ProgrammingLanguage.CSHARP))
                .isInstanceOf(HiddenTestRelocationConflictException.class)
                .hasMessageContaining("tests/components/api/hidden/HiddenTests.csproj");
    }

    @Test
    void theTestsBranchRelocationMovesItsRefOnlyFromTheCommitTheSanitizerLeft() {
        GitProviderPort provider = mock(GitProviderPort.class);
        when(provider.getRepositoryFiles(any(), any(), any())).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "schemaVersion: 1"),
                new WorkspaceFile(CLASSIC_HIDDEN_TEST, "// hidden")));
        when(provider.prepareCommit(any(), any(), any(), any()))
                .thenReturn(new PreparedCommit("prepared", "tests-sha"));
        when(provider.updateRefCas(any(), any(), any(), any(), any())).thenReturn(new CommitResult("relocated",
                "tests", java.time.Instant.EPOCH));

        SanitizedTemplate relocated = layouter().relocateTestsBranchHiddenTests(provider, COURSE,
                GENERATED.httpUrl(), new SanitizedTemplate("main-sha", "tests-sha"), ProgrammingLanguage.JAVA,
                () -> true);

        assertThat(relocated).isEqualTo(new SanitizedTemplate("main-sha", "relocated"));
        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).prepareCommit(any(), any(), org.mockito.ArgumentMatchers.eq("tests-sha"), command.capture());
        assertThat(command.getValue().branch()).isEqualTo("tests");
        assertThat(command.getValue().deletedPaths()).containsExactly(CLASSIC_HIDDEN_TEST);
        verify(provider).updateRefCas(any(), any(), org.mockito.ArgumentMatchers.eq("tests"),
                org.mockito.ArgumentMatchers.eq("tests-sha"), org.mockito.ArgumentMatchers.eq("prepared"));
    }

    @Test
    void theTestsBranchRelocationStopsQuietlyAfterLosingTheClaim() {
        GitProviderPort provider = mock(GitProviderPort.class);
        when(provider.getRepositoryFiles(any(), any(), any())).thenReturn(List.of(
                new WorkspaceFile(CLASSIC_HIDDEN_TEST, "// hidden")));

        SanitizedTemplate relocated = layouter().relocateTestsBranchHiddenTests(provider, COURSE,
                GENERATED.httpUrl(), new SanitizedTemplate("main-sha", "tests-sha"), ProgrammingLanguage.JAVA,
                () -> false);

        assertThat(relocated).isNull();
        verify(provider, never()).prepareCommit(any(), any(), any(), any());
    }

    @Test
    void aTreeAlreadyLaidOutKeepsItsHeadWithoutCommittingAgain() {
        GitProviderPort provider = mock(GitProviderPort.class);
        when(provider.getRepositoryFiles(any(), any(), any())).thenReturn(List.of(
                new WorkspaceFile("components/api/src/Exercise/Exercise.csproj", "<Project />"),
                new WorkspaceFile("components/api/src/Exercise/Program.cs", "// program"),
                new WorkspaceFile(".gitignore", "bin/\nobj/\n"),
                new WorkspaceFile("components/api/.gitignore", "bin/\nobj/\n")));

        String head = layouter().apply(provider, COURSE, GENERATED, CSHARP_STACK, Optional.empty(), () -> true);

        assertThat(head).isEqualTo("head-sha");
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void theCompositionOfAnAlreadyLaidOutTreeIsCommittedWithTheLayoutCommit() {
        StackCompositionSeed seed = mock(StackCompositionSeed.class);
        List<WorkspaceFile> derived = List.of(new WorkspaceFile(".tpi/composition.json", "{}"),
                new WorkspaceFile("tests/composition-evaluation.json", "{}"));
        when(seed.files(any(), any(), any(), any())).thenReturn(derived);
        GitProviderPort provider = mock(GitProviderPort.class);
        when(provider.getRepositoryFiles(any(), any(), any())).thenReturn(List.of(
                new WorkspaceFile("components/api/src/Exercise/Exercise.csproj", "<Project />")));
        when(provider.commitCode(any(), any(), any())).thenReturn(
                new ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult("laid-out-sha", "main", java.time.Instant.EPOCH));

        String head = new StackTemplateLayouter(new BaseTemplateResolver(), null, path -> false, seed)
                .apply(provider, COURSE, GENERATED, CSHARP_STACK, Optional.empty(), () -> true);

        assertThat(head).isEqualTo("laid-out-sha");
        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitCode(any(), any(), command.capture());
        assertThat(command.getValue().files()).containsAll(derived);
        verify(seed).files(org.mockito.ArgumentMatchers.eq("aspnet-core-efcore-sqlite"),
                org.mockito.ArgumentMatchers.eq(ProgrammingLanguage.CSHARP),
                org.mockito.ArgumentMatchers.eq(FrontendKind.NONE),
                org.mockito.ArgumentMatchers.argThat(paths -> paths.contains("components/api/src/Exercise/Exercise.csproj")));
    }

    @Test
    void aSeedThatDerivesNothingChangesNothing() {
        StackCompositionSeed seed = mock(StackCompositionSeed.class);
        when(seed.files(any(), any(), any(), any())).thenReturn(List.of());
        GitProviderPort provider = mock(GitProviderPort.class);
        when(provider.getRepositoryFiles(any(), any(), any())).thenReturn(List.of(
                new WorkspaceFile("components/api/src/Exercise/Exercise.csproj", "<Project />"),
                new WorkspaceFile(".gitignore", "bin/\nobj/\n"),
                new WorkspaceFile("components/api/.gitignore", "bin/\nobj/\n")));

        String head = new StackTemplateLayouter(new BaseTemplateResolver(), null, path -> false, seed)
                .apply(provider, COURSE, GENERATED, CSHARP_STACK, Optional.empty(), () -> true);

        assertThat(head).isEqualTo("head-sha");
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void aRetriedLayoutCommitsTheMergedRootGitignoreOnlyOnce() {
        ResolvedBaseTemplate frontend = new ResolvedBaseTemplate("https://git.test/org/frontend-template",
                "frontend-sha");
        List<WorkspaceFile> generated = List.of(
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile(".gitignore", "target/\n"),
                new WorkspaceFile("frontend/package.json", "{}"));
        List<WorkspaceFile> frontendTemplate = List.of(
                new WorkspaceFile("frontend/package.json", "{}"),
                new WorkspaceFile(".gitignore", "node_modules/\ndist/\n"));
        AtomicReference<List<WorkspaceFile>> tree = new AtomicReference<>(generated);
        GitProviderPort provider = mock(GitProviderPort.class);
        when(provider.getRepositoryFiles(any(), any(), any())).thenAnswer(call ->
                GENERATED.httpUrl().equals(call.getArgument(1)) ? tree.get() : frontendTemplate);
        when(provider.commitCode(any(), any(), any())).thenAnswer(call -> {
            CommitCommand command = call.getArgument(2);
            tree.set(apply(tree.get(), command));
            return new CommitResult("laid-out-sha", "main", java.time.Instant.EPOCH);
        });
        StackTemplateLayouter.Target target = new StackTemplateLayouter.Target("spring-boot",
                ProgrammingLanguage.JAVA, FrontendKind.ANGULAR);

        layouter().apply(provider, COURSE, GENERATED, target, Optional.of(frontend), () -> true);
        String head = layouter().apply(provider, COURSE, GENERATED, target, Optional.of(frontend), () -> true);

        assertThat(head).isEqualTo("head-sha");
        verify(provider, times(1)).commitCode(any(), any(), any());
        String root = tree.get().stream().filter(file -> ".gitignore".equals(file.path()))
                .map(WorkspaceFile::content).findFirst().orElse("");
        assertThat(root.lines().map(String::trim).filter(line -> !line.isEmpty()).toList())
                .contains("target/", "node_modules/", "dist/", ".angular/").doesNotHaveDuplicates();
    }

    private static List<WorkspaceFile> apply(List<WorkspaceFile> files, CommitCommand command) {
        Map<String, String> tree = new LinkedHashMap<>();
        files.forEach(file -> tree.put(file.path(), file.content()));
        command.files().forEach(file -> tree.put(file.path(), file.content()));
        command.deletedPaths().forEach(tree::remove);
        return tree.entrySet().stream().map(entry -> new WorkspaceFile(entry.getKey(), entry.getValue())).toList();
    }
}
