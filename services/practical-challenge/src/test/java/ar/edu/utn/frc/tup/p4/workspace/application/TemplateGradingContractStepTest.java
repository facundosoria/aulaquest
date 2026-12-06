package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchProfileResolver;
import ar.edu.utn.frc.tup.p4.engine.dispatch.SpringContractStacks;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateProvisioningSanitizer.SanitizedTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractMode;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractProperties;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractService;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The provisioning step commits the derived block on the tests branch, with CAS and claim renewal. */
class TemplateGradingContractStepTest {

    private static final String REPO = "https://git.test/org/challenge";

    private static final String MAIN_SHA = "a".repeat(40);

    private static final String TESTS_SHA = "b".repeat(40);

    private static final String NEW_TESTS_SHA = "c".repeat(40);

    private static final String GRADING = "schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: students\n";

    private static final String EVALUATION = "{\"composition_version\":2,\"selected_components\":[\"api\"],"
            + "\"components\":[{\"component_id\":\"api\",\"hidden_tests\":[]}]}";

    private static final GitCourseConfig CONFIG = new GitCourseConfig(GitProviderType.GITHUB, "org",
            "https://api.github.com");

    private static final TemplateGradingContractStep.Challenge JAVA =
            new TemplateGradingContractStep.Challenge(ProgrammingLanguage.JAVA, null);

    private GitProviderPort provider;

    private TemplateGradingContractStep step;

    @BeforeEach
    void setUp() {
        provider = mock(GitProviderPort.class);
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.setEditorRoot("");
        step = step(GradingContractMode.ON, properties);
        when(provider.getRepositoryFiles(CONFIG, REPO, MAIN_SHA)).thenReturn(List.of());
    }

    private static TemplateGradingContractStep step(GradingContractMode mode, WorkspaceGitProperties properties) {
        GradingContractProperties settings = new GradingContractProperties();
        settings.setMode(mode);
        return new TemplateGradingContractStep(new GradingContractService(new DispatchProfileResolver(
                new ToolchainRegistry(List.of(new JavaToolchainModule())), SpringContractStacks.dispatch(true)),
                settings), properties);
    }

    @Test
    void aSuiteUnderASupportComponentLeavesTheBranchAloneInsteadOfMappingItToTheSelectedOne() {
        String grading = "schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: students\n"
                + "    select:\n      classes: [ej4.WebTest]\n";
        when(provider.getRepositoryFiles(CONFIG, REPO, TESTS_SHA)).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", grading),
                new WorkspaceFile("tests/composition-evaluation.json", EVALUATION),
                new WorkspaceFile("tests/components/web/src/test/java/ej4/WebTest.java",
                        "package ej4; class WebTest {}")));

        SanitizedTemplate settled = step.settle(provider, CONFIG, REPO, new SanitizedTemplate(MAIN_SHA, TESTS_SHA),
                JAVA, () -> true);

        assertThat(settled).isEqualTo(new SanitizedTemplate(MAIN_SHA, TESTS_SHA));
        verify(provider, never()).prepareCommit(any(), any(), any(), any());
    }

    @Test
    void commitsTheDerivedBlockOnTheTestsBranch() {
        when(provider.getRepositoryFiles(CONFIG, REPO, TESTS_SHA)).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", GRADING),
                new WorkspaceFile("tests/composition-evaluation.json", EVALUATION)));
        when(provider.prepareCommit(eq(CONFIG), eq(REPO), eq(TESTS_SHA), any()))
                .thenReturn(new PreparedCommit(NEW_TESTS_SHA, TESTS_SHA));
        when(provider.updateRefCas(CONFIG, REPO, "tests", TESTS_SHA, NEW_TESTS_SHA))
                .thenReturn(new CommitResult(NEW_TESTS_SHA, "tests", Instant.now()));

        SanitizedTemplate settled = step.settle(provider, CONFIG, REPO, new SanitizedTemplate(MAIN_SHA, TESTS_SHA),
                JAVA, () -> true);

        assertThat(settled).isEqualTo(new SanitizedTemplate(MAIN_SHA, NEW_TESTS_SHA));
        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).prepareCommit(eq(CONFIG), eq(REPO), eq(TESTS_SHA), command.capture());
        assertThat(command.getValue().branch()).isEqualTo("tests");
        assertThat(command.getValue().message()).isEqualTo(TemplateGradingContractStep.COMMIT_MESSAGE);
        assertThat(command.getValue().files()).singleElement().satisfies(file -> {
            assertThat(file.path()).isEqualTo("tests/grading.yml");
            assertThat(file.content()).startsWith(GRADING).contains("  students: api");
        });
    }

    @Test
    void shadowLogsTheBlockItWouldCommitWithoutTouchingTheBranch() {
        when(provider.getRepositoryFiles(CONFIG, REPO, TESTS_SHA)).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", GRADING),
                new WorkspaceFile("tests/composition-evaluation.json", EVALUATION)));
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.setEditorRoot("");

        assertThat(step(GradingContractMode.SHADOW, properties).settle(provider, CONFIG, REPO,
                new SanitizedTemplate(MAIN_SHA, TESTS_SHA), JAVA, () -> true))
                .isEqualTo(new SanitizedTemplate(MAIN_SHA, TESTS_SHA));
        verify(provider, never()).prepareCommit(any(), any(), any(), any());
    }

    @Test
    void leavesAContractAbidingTemplateUntouched() {
        when(provider.getRepositoryFiles(CONFIG, REPO, TESTS_SHA)).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", GRADING)));

        assertThat(step.settle(provider, CONFIG, REPO, new SanitizedTemplate(MAIN_SHA, TESTS_SHA), JAVA, () -> true))
                .isEqualTo(new SanitizedTemplate(MAIN_SHA, TESTS_SHA));
        verify(provider, never()).prepareCommit(any(), any(), any(), any());
    }

    @Test
    void neverBlocksTheProvisioningForAProblemItCannotFix() {
        when(provider.getRepositoryFiles(CONFIG, REPO, TESTS_SHA)).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", GRADING.replace("java21-junit", "java21-spring"))));

        assertThat(step.settle(provider, CONFIG, REPO, new SanitizedTemplate(MAIN_SHA, TESTS_SHA), JAVA, () -> true))
                .isEqualTo(new SanitizedTemplate(MAIN_SHA, TESTS_SHA));
        verify(provider, never()).prepareCommit(any(), any(), any(), any());
    }

    @Test
    void skipsATemplateWithoutDescriptor() {
        when(provider.getRepositoryFiles(CONFIG, REPO, TESTS_SHA)).thenReturn(List.of());

        assertThat(step.settle(provider, CONFIG, REPO, new SanitizedTemplate(MAIN_SHA, TESTS_SHA), JAVA, () -> true))
                .isEqualTo(new SanitizedTemplate(MAIN_SHA, TESTS_SHA));
        verify(provider, never()).getRepositoryFiles(CONFIG, REPO, MAIN_SHA);
    }

    @Test
    void keepsATemplateWhoseTestsBranchHasNoCommitYet() {
        when(provider.getRepositoryFiles(CONFIG, REPO, null)).thenReturn(List.of());
        SanitizedTemplate sanitized = new SanitizedTemplate(MAIN_SHA, null);

        assertThat(step.settle(provider, CONFIG, REPO, sanitized, JAVA, () -> true)).isSameAs(sanitized);
    }

    @Test
    void stopsWhenTheClaimIsLost() {
        when(provider.getRepositoryFiles(CONFIG, REPO, TESTS_SHA)).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", GRADING),
                new WorkspaceFile("tests/composition-evaluation.json", EVALUATION)));

        assertThat(step.settle(provider, CONFIG, REPO, new SanitizedTemplate(MAIN_SHA, TESTS_SHA), JAVA, () -> false))
                .isNull();
        verify(provider, never()).prepareCommit(any(), any(), any(), any());
    }
}
