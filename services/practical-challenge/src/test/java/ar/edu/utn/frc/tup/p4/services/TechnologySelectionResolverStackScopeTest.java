package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionRequest;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionResponse;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.CSharpStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaScriptStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The resolver judges a selection that names a web stack with the rule creation applies to it, in a deployment
 * where C# bug fixing and refactoring are switched on.
 */
class TechnologySelectionResolverStackScopeTest {

    private static final String ASPNET = "aspnet-core";

    private final PracticalTechnologyCatalogService catalog = catalog();

    private final TechnologySelectionResolver resolver = new TechnologySelectionResolver(catalog);

    private static PracticalTechnologyCatalogService catalog() {
        MockEnvironment environment = TechnologySelectionResolverTest.fullDeployment()
                .withProperty(ChallengeLanguagePolicy.BUG_FIXING_CSHARP_PROPERTY, "true")
                .withProperty(ChallengeLanguagePolicy.REFACTORING_CSHARP_PROPERTY, "true")
                .withProperty("app.toolchain.csharp.base-template-repository", "org/csharp")
                .withProperty("app.toolchain.csharp.base-template-commit-sha", "a".repeat(40))
                .withProperty(ChallengeLanguagePolicy.BUG_FIXING_JAVASCRIPT_PROPERTY, "true");
        ToolchainProperties properties = ToolchainProperties.from(environment);
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule(),
                new JavaScriptToolchainModule(), new TypeScriptToolchainModule(), new CSharpToolchainModule()),
                properties);
        WorkspaceGitProperties git = new WorkspaceGitProperties();
        git.getGithub().setBaseTemplateRepository("org/base-template");
        git.getGithub().setBaseTemplateCommitSha("a".repeat(40));
        ChallengeCompositionAvailability composition = new ChallengeCompositionAvailability(
                TechnologySelectionResolverTest.ALL_FRONTENDS, properties, null, git);
        ChallengeLanguagePolicy policy = new ChallengeLanguagePolicy(registry, SqlFeature.disabled(), environment);
        PracticalTechnologyCatalogService catalog = new PracticalTechnologyCatalogService(registry,
                TechnologySelectionResolverTest.ALL_FRONTENDS, new StaticAnalyzerRegistry(), properties, null,
                composition, policy);
        catalog.setRefactoringStaticAnalysis(new RefactoringStaticAnalysis(List.of(new JavaStaticAnalyzer(),
                new CSharpStaticAnalyzer(), new JavaScriptStaticAnalyzer())));
        return catalog;
    }

    private TechnologySelectionResponse resolve(ChallengeType type, String stackId, String... technologies) {
        return resolver.resolve(new TechnologySelectionRequest(List.of(technologies), null, type, null, stackId));
    }

    @Test
    void csharpWithAWebStackIsRefusedForBugFixingAndRefactoring() {
        for (ChallengeType type : List.of(ChallengeType.BUG_FIXING, ChallengeType.REFACTORING)) {
            TechnologySelectionResponse answer = resolve(type, ASPNET, "csharp");

            assertThat(answer.status()).as("%s", type).isEqualTo("UNSUPPORTED");
            assertThat(answer.unsupportedReason()).isEqualTo("combination_unavailable");
            assertThat(answer.message()).contains("takes no web stack yet");
        }
    }

    @Test
    void csharpWithoutAWebStackStaysResolved() {
        for (ChallengeType type : List.of(ChallengeType.BUG_FIXING, ChallengeType.REFACTORING)) {
            TechnologySelectionResponse answer = resolve(type, null, "csharp");

            assertThat(answer.status()).as("%s %s", type, answer.message()).isEqualTo("RESOLVED");
            assertThat(answer.language()).isEqualTo(ProgrammingLanguage.CSHARP);
        }
    }

    @Test
    void javaScriptRefactoringIsPublishedAndResolvedForBothExecutionFunctions() {
        var javascript = catalog.catalog().technologies().stream()
                .filter(item -> "javascript".equals(item.id())).findFirst().orElseThrow();

        assertThat(javascript.challengeTypes()).filteredOn(item -> "REFACTORING".equals(item.challengeType()))
                .extracting("frontendKind", "available").containsExactly(
                        org.assertj.core.groups.Tuple.tuple("none", true));
        for (ExecutionFunction function : ExecutionFunction.values()) {
            TechnologySelectionResponse answer = resolver.resolve(new TechnologySelectionRequest(
                    List.of("javascript"), function, ChallengeType.REFACTORING, null));

            assertThat(answer.status()).as("%s", function).isEqualTo("RESOLVED");
            assertThat(answer.language()).isEqualTo(ProgrammingLanguage.JAVASCRIPT);
            assertThat(answer.frontendKind()).isEqualTo(FrontendKind.NONE);
            assertThat(answer.executionFunction()).isEqualTo(function);
        }
    }
}
