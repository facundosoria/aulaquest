package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The internal description of each language, which the technology catalog publishes to the authoring clients.
 */
class LanguageCatalogServiceTest {

    private static LanguageCatalogService service(MockEnvironment environment) {
        return service(environment, language -> List.of(FrontendKind.NONE), null);
    }

    private static LanguageCatalogService service(MockEnvironment environment,
            FrontendStackAvailabilityPort frontendStacks) {
        return service(environment, frontendStacks, null);
    }

    private static LanguageCatalogService service(MockEnvironment environment,
            FrontendStackAvailabilityPort frontendStacks, PracticalChallengeCatalog challengeCatalog) {
        return new LanguageCatalogService(new ToolchainRegistry(List.of(new JavaToolchainModule(),
                new JavaScriptToolchainModule(), new TypeScriptToolchainModule()),
                ToolchainProperties.from(environment)), new StaticAnalyzerRegistry(), SqlFeature.disabled(),
                frontendStacks, ToolchainProperties.from(environment), challengeCatalog);
    }

    private static MockEnvironment configuredFrontendTemplates() {
        return new MockEnvironment()
                .withProperty("app.toolchain.java.frontend.angular.base-template-repository", "org/java-angular")
                .withProperty("app.toolchain.java.frontend.typescript.base-template-repository", "org/java-typescript")
                .withProperty("app.toolchain.java.frontend.javascript.base-template-repository", "org/java-javascript")
                .withProperty("app.toolchain.java.frontend.static.base-template-repository", "org/java-static");
    }

    @Test
    void sqlIsDescribedWithoutToolchainOrStyleChecks() {
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule()),
                ToolchainProperties.from(new MockEnvironment()));
        LanguageCatalogService on = new LanguageCatalogService(registry, new StaticAnalyzerRegistry(),
                new ar.edu.utn.frc.tup.p4.sql.application.SqlFeature(
                        ar.edu.utn.frc.tup.p4.sql.engine.SqlTestProperties.enabled(), registry),
                language -> List.of(FrontendKind.NONE), ToolchainProperties.none(), null);

        LanguageCatalogResponse sql = on.describeLanguage(ProgrammingLanguage.SQL);

        assertThat(sql.code()).isEqualTo("SQL");
        assertThat(sql.name()).isEqualTo("SQL");
        assertThat(sql.extensions()).containsExactly("sql");
        assertThat(sql.defaultFile()).isEqualTo("starter.sql");
        assertThat(sql.applicableDimensions()).containsExactly("correctness");
        assertThat(sql.availableStyleChecks()).isEmpty();
        assertThat(sql.defaultStyleChecks()).isEmpty();
    }

    @Test
    void javaKeepsEverythingItHadWhenNothingIsConfigured() {
        LanguageCatalogResponse java = service(new MockEnvironment()).describeLanguage(ProgrammingLanguage.JAVA);

        assertThat(java.code()).isEqualTo("JAVA");
        assertThat(java.name()).isEqualTo("Java");
        assertThat(java.extensions()).containsExactly("java");
        assertThat(java.defaultFile()).isEqualTo("Main.java");
        assertThat(java.applicableDimensions()).containsExactly("correctness", "performance", "complexity", "style");
        assertThat(java.availableFrontendKinds()).containsExactly("none");
        assertThat(java.availableStyleChecks()).containsExactly("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL",
                "UNUSED_CODE", "EMPTY_OR_BROAD_CATCH", "SYSTEM_OUT_OUTSIDE_MAIN", "LARGE_CLASS");
        assertThat(java.defaultStyleChecks()).containsExactly("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL");
    }

    @Test
    void anEnabledTypeScriptShowsItsFilesAndNoStaticDimension() {
        LanguageCatalogResponse typescript = service(new MockEnvironment()
                .withProperty("app.toolchain.typescript.enabled", "true")).describeLanguage(ProgrammingLanguage.TYPESCRIPT);

        assertThat(typescript.name()).isEqualTo("TypeScript");
        assertThat(typescript.extensions()).containsExactly("cts", "mts", "ts");
        assertThat(typescript.defaultFile()).isEqualTo("src/index.ts");
        assertThat(typescript.applicableDimensions()).containsExactly("correctness");
        assertThat(typescript.availableFrontendKinds()).containsExactly("none");
        assertThat(typescript.availableStyleChecks()).isEmpty();
        assertThat(typescript.defaultStyleChecks()).isEmpty();
    }

    @Test
    void theExtensionsOfALanguageAreListedInAStableOrder() {
        LanguageCatalogResponse javascript = service(new MockEnvironment()
                .withProperty("app.toolchain.javascript.enabled", "true")).describeLanguage(ProgrammingLanguage.JAVASCRIPT);

        assertThat(javascript.extensions()).containsExactly("cjs", "js", "mjs");
    }

    @Test
    void frontendKindsUseTheStableWireValuesOfTheDomainEnum() {
        assertThat(service(configuredFrontendTemplates(), language -> List.of(FrontendKind.values()))
                .describeLanguage(ProgrammingLanguage.JAVA).availableFrontendKinds())
                .containsExactly("none", "angular", "typescript", "javascript");
    }

    @Test
    void frontendKindsContainOnlyStacksAvailableInThisDeployment() {
        assertThat(service(configuredFrontendTemplates(),
                language -> List.of(FrontendKind.NONE, FrontendKind.ANGULAR, FrontendKind.TYPESCRIPT))
                .describeLanguage(ProgrammingLanguage.JAVA).availableFrontendKinds())
                .containsExactly("none", "angular", "typescript");
    }

    @Test
    void frontendKindsOmitMissingCompositeTemplatesWhileKeepingConfiguredKinds() {
        MockEnvironment environment = configuredFrontendTemplates()
                .withProperty("app.toolchain.java.frontend.angular.base-template-repository", "");

        assertThat(service(environment, language -> List.of(FrontendKind.values()))
                .describeLanguage(ProgrammingLanguage.JAVA).availableFrontendKinds())
                .containsExactly("none", "typescript", "javascript");
    }

    @Test
    void frontendKindsIncludeTemplatesBoundForEveryChallengeTypeOfTheLanguage() {
        MockEnvironment environment = configuredFrontendTemplates()
                .withProperty("app.toolchain.java.frontend.angular.base-template-repository", "");
        PracticalChallengeCatalog challengeCatalog = mock(PracticalChallengeCatalog.class);
        when(challengeCatalog.hasBoundJavaFrontendTemplates(FrontendKind.ANGULAR)).thenReturn(true);

        assertThat(service(environment, language -> List.of(FrontendKind.values()), challengeCatalog)
                .describeLanguage(ProgrammingLanguage.JAVA).availableFrontendKinds())
                .containsExactly("none", "angular", "typescript", "javascript");
    }

    @Test
    void frontendKindsOfACsharpBackendFollowItsOwnPins() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.toolchain.java.frontend.angular.base-template-repository", "org/java-angular")
                .withProperty("app.toolchain.csharp.frontend.angular.base-template-repository", "org/csharp-angular");

        assertThat(service(environment, javaAndCsharpAngular()).describeLanguage(ProgrammingLanguage.CSHARP)
                .availableFrontendKinds()).containsExactly("none", "angular");
    }

    @Test
    void aCsharpFrontendKindWithoutAPinIsNotAdvertised() {
        assertThat(service(new MockEnvironment(), csharpAngular()).describeLanguage(ProgrammingLanguage.CSHARP)
                .availableFrontendKinds()).containsExactly("none");
    }

    @Test
    void frontendKindsIncludeTemplatesBoundForEveryCsharpChallengeType() {
        PracticalChallengeCatalog challengeCatalog = mock(PracticalChallengeCatalog.class);
        when(challengeCatalog.hasBoundFrontendTemplates(ProgrammingLanguage.CSHARP, FrontendKind.ANGULAR))
                .thenReturn(true);

        assertThat(service(new MockEnvironment(), csharpAngular(), challengeCatalog)
                .describeLanguage(ProgrammingLanguage.CSHARP).availableFrontendKinds())
                .containsExactly("none", "angular");
    }

    private static FrontendStackAvailabilityPort csharpAngular() {
        return language -> language == ProgrammingLanguage.CSHARP
                ? List.of(FrontendKind.NONE, FrontendKind.ANGULAR) : List.of(FrontendKind.NONE);
    }

    private static FrontendStackAvailabilityPort javaAndCsharpAngular() {
        return language -> language == ProgrammingLanguage.CSHARP || language == ProgrammingLanguage.JAVA
                ? List.of(FrontendKind.NONE, FrontendKind.ANGULAR) : List.of(FrontendKind.NONE);
    }
}
