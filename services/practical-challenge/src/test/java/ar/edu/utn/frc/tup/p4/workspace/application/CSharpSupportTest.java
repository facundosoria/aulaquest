package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyResponse;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException;
import ar.edu.utn.frc.tup.p4.services.ChallengeLanguagePolicy;
import ar.edu.utn.frc.tup.p4.services.PracticalTechnologyCatalogService;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CSharpSupportTest {

    private static final ProgrammingLanguage CSHARP = ProgrammingLanguage.CSHARP;
    private static final Path TEMPLATE = Path.of("docs/integration/csharp-template");

    private static ToolchainRegistry registry(MockEnvironment settings) {
        return new ToolchainRegistry(List.of(new JavaToolchainModule(), new CSharpToolchainModule()),
                ToolchainProperties.from(settings));
    }

    private static MockEnvironment enabled() {
        return new MockEnvironment().withProperty("app.toolchain.csharp.enabled", "true")
                .withProperty("app.toolchain.csharp.sandbox-profile-id", "test-only-dotnet")
                .withProperty("app.toolchain.csharp.base-template-repository", "org/test-only-csharp")
                .withProperty("app.toolchain.csharp.base-template-commit-sha", "a".repeat(40));
    }

    private static PracticalTechnologyResponse catalogEntry(ToolchainRegistry registry, MockEnvironment settings) {
        ToolchainProperties templates = ToolchainProperties.from(settings);
        return new PracticalTechnologyCatalogService(registry, SqlFeature.disabled(), templates).catalog().technologies().stream()
                .filter(value -> "CSHARP".equals(value.language())).findFirst().orElseThrow();
    }

    @Test
    void disabledByDefaultAndDirectCreationCannotBypassTheFlag() {
        var registry = registry(new MockEnvironment());
        assertThat(registry.isEnabled(CSHARP)).isFalse();
        assertThat(catalogEntry(registry, new MockEnvironment()).available()).isTrue();
        assertThatThrownBy(() -> new ChallengeLanguagePolicy(registry)
                .requireCreatable(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, CSHARP))
                .isInstanceOf(UnsupportedLanguageException.class);
        assertThat(registry.layoutOf(CSHARP)).isEqualTo(CSharpProjectLayout.INSTANCE);
    }

    @Test
    void missingProfileFailsAtCreationInsteadOfStartup() {
        ToolchainRegistry unconfigured = registry(new MockEnvironment()
                .withProperty("app.toolchain.csharp.enabled", "true"));
        assertThatThrownBy(() -> new ChallengeLanguagePolicy(unconfigured)
                .requireCreatable(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, CSHARP))
                .isInstanceOf(UnsupportedLanguageException.class).hasMessageContaining("sandbox-profile-id");
        assertThat(new ar.edu.utn.frc.tup.p4.engine.EngineConfiguration().csharpToolchainModule()).isNotNull();
    }

    @Test
    void enabledCatalogOnlyAdvertisesActualAnalysisAndNoFrontend() {
        var registry = registry(enabled());
        var csharp = catalogEntry(registry, enabled());
        assertThat(csharp.available()).isTrue();
        assertThat(csharp.displayName()).isEqualTo("C#");
        assertThat(csharp.extensions()).containsExactly("cs");
        assertThat(csharp.evaluation().applicableDimensions())
                .containsExactly("correctness", "complexity", "style");
        assertThat(csharp.evaluation().availableStyleChecks()).containsExactly("NAMING", "LONG_METHOD",
                "DUPLICATE_LITERAL", "UNUSED_CODE", "EMPTY_OR_BROAD_CATCH", "SYSTEM_OUT_OUTSIDE_MAIN", "LARGE_CLASS");
        assertThat(csharp.availableFrontendKinds()).containsExactly("none");
        var policy = new ChallengeLanguagePolicy(registry);
        policy.requireCreatable(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, CSHARP);
        policy.requireCreatable(ChallengeType.BUG_HUNTING, CSHARP);
        policy.requireCreatable(ChallengeType.CODE_COMPLETION, CSHARP);
        policy.requireCreatable(ChallengeType.VIRTUAL_PEER_CODE_REVIEW, CSHARP);
        for (ChallengeType type : ChallengeType.values()) {
            if (type != ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS && type != ChallengeType.BUG_HUNTING
                    && type != ChallengeType.CODE_COMPLETION
                    && type != ChallengeType.VIRTUAL_PEER_CODE_REVIEW) {
                assertThatThrownBy(() -> policy.requireCreatable(type, CSHARP))
                        .isInstanceOf(UnsupportedLanguageException.class);
            }
        }
    }

    @Test
    void templateNeverFallsBackToJava() {
        assertThatThrownBy(() -> new BaseTemplateResolver(new MockEnvironment())
                .resolve(null, null, "org/java", "java-sha", CSHARP))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
        var resolver = new BaseTemplateResolver(enabled()
                .withProperty("app.toolchain.csharp.base-template-repository", "org/test-only-csharp")
                .withProperty("app.toolchain.csharp.base-template-commit-sha", "csharp-sha"));
        assertThat(resolver.resolve(null, null, "org/java", "java-sha", CSHARP).repositoryUrl())
                .isEqualTo("org/test-only-csharp");
    }

    @Test
    void visibleTestsStayPublicAndOnlyTheTestsTreeIsPrivate() {
        assertThat(WorkspaceService.isHiddenTestPath("visible/AdditionTests.cs", "")).isFalse();
        assertThat(WorkspaceService.isHiddenTestPath("tests/hidden/AdditionTests.cs", "")).isTrue();
        assertThat(ChallengeTemplateContent.misplacedTestSources("", List.of(
                new WorkspaceFile("visible/AdditionTests.cs", "public assertions"),
                new WorkspaceFile("visible/AdditionTests.csproj", "<Project/>"),
                new WorkspaceFile("tests/hidden/AdditionTests.cs", "private assertions")),
                CSharpProjectLayout.INSTANCE)).isEmpty();
        assertThat(ChallengeTemplateContent.misplacedTestSources("", List.of(
                new WorkspaceFile("src/Exercise/LeakedTests.cs", "private tests"),
                new WorkspaceFile("tests/visible/AdditionTests.cs", "misplaced visible test")),
                CSharpProjectLayout.INSTANCE))
                .containsExactly("src/Exercise/LeakedTests.cs", "tests/visible/AdditionTests.cs");
    }

    @Test
    void actualFixtureIsCompleteAndPrivateMaterialNeverBecomesStudentContent() throws Exception {
        List<WorkspaceFile> files;
        try (var paths = Files.walk(TEMPLATE)) {
            files = paths.filter(Files::isRegularFile).map(path -> {
                try {
                    return new WorkspaceFile(TEMPLATE.relativize(path).toString().replace('\\', '/'), Files.readString(path));
                } catch (java.io.IOException failure) {
                    throw new java.io.UncheckedIOException(failure);
                }
            }).toList();
        }
        var publicFiles = files.stream().filter(file -> !WorkspaceService.isHiddenTestPath(file.path(), "")).toList();
        var hidden = files.stream().filter(file -> WorkspaceService.isHiddenTestPath(file.path(), "")).toList();
        assertThat(ChallengeTemplateContent.missing("", publicFiles, hidden, CSharpProjectLayout.INSTANCE)).isEmpty();
        assertThat(publicFiles).extracting(WorkspaceFile::path).contains("visible/AdditionTests.cs", "NuGet.Config")
                .doesNotContain("tests/reference/Solution.cs", "tests/hidden/AdditionTests.cs");
        assertThat(ChallengeTemplateContent.missing("", publicFiles.stream()
                .filter(file -> !file.path().endsWith("Exercise.csproj")).toList(), hidden, CSharpProjectLayout.INSTANCE))
                .contains("src/Exercise/Exercise.csproj");
        assertThat(ChallengeTemplateContent.missing("", publicFiles,
                hidden.stream().filter(file -> !file.path().endsWith("HiddenTests.csproj")).toList(),
                CSharpProjectLayout.INSTANCE)).contains("tests/hidden/HiddenTests.csproj");
        assertThat(ChallengeTemplateContent.misplacedTestSources("", List.of(
                new WorkspaceFile("src/Exercise/LeakedTests.cs", "private tests")), CSharpProjectLayout.INSTANCE))
                .containsExactly("src/Exercise/LeakedTests.cs");
    }
}
