package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort;
import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyResponse;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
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
 * The metadata the technology catalog carries for authoring clients, now that {@code /languages} is retired:
 * it must agree with that endpoint and share its availability and template rules.
 */
class PracticalTechnologyMetadataTest {

    private static final FrontendStackAvailabilityPort ALL_KINDS = language -> language
            == ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA
            ? List.of(FrontendKind.values()) : List.of(FrontendKind.NONE);

    private static MockEnvironment allLanguages() {
        return new MockEnvironment()
                .withProperty("app.toolchain.javascript.enabled", "true")
                .withProperty("app.toolchain.typescript.enabled", "true")
                .withProperty("app.toolchain.typescript.base-template-repository", "org/typescript");
    }

    private static MockEnvironment withTemplates(MockEnvironment environment) {
        return environment
                .withProperty("app.toolchain.java.frontend.angular.base-template-repository", "org/java-angular")
                .withProperty("app.toolchain.java.frontend.typescript.base-template-repository", "org/java-typescript");
    }

    private static ToolchainRegistry registry(ToolchainProperties properties) {
        return new ToolchainRegistry(List.of(new JavaToolchainModule(), new JavaScriptToolchainModule(),
                new TypeScriptToolchainModule(), new CSharpToolchainModule()), properties);
    }

    private static PracticalTechnologyCatalogService technologies(MockEnvironment environment,
            PracticalChallengeCatalog challengeCatalog) {
        ToolchainProperties properties = ToolchainProperties.from(environment);
        return new PracticalTechnologyCatalogService(registry(properties), SqlFeature.disabled(), ALL_KINDS,
                new StaticAnalyzerRegistry(), properties, challengeCatalog);
    }

    private static LanguageCatalogService languages(MockEnvironment environment) {
        ToolchainProperties properties = ToolchainProperties.from(environment);
        return new LanguageCatalogService(registry(properties), new StaticAnalyzerRegistry(), SqlFeature.disabled(),
                ALL_KINDS, properties, null);
    }

    private static PracticalTechnologyResponse entry(PracticalTechnologyCatalogService service, String id) {
        return service.catalog().technologies().stream().filter(entry -> entry.id().equals(id)).findFirst()
                .orElseThrow();
    }

    @Test
    void everyAvailableLanguageCarriesTheMetadataOfItsInternalDescription() {
        MockEnvironment environment = withTemplates(allLanguages());
        PracticalTechnologyCatalogService technologies = technologies(environment, null);

        LanguageCatalogService languages = languages(environment);
        List<PracticalTechnologyResponse> available = technologies.catalog().technologies().stream()
                .filter(candidate -> candidate.available() && candidate.framework() == null).toList();

        assertThat(available).extracting(PracticalTechnologyResponse::language)
                .containsExactly("JAVA", "JAVASCRIPT", "SQL", "TYPESCRIPT", "CSHARP");
        for (PracticalTechnologyResponse entry : available) {
            LanguageCatalogResponse language = languages
                    .describeLanguage(ProgrammingLanguage.valueOf(entry.language()));

            assertThat(entry.displayName()).isEqualTo(language.name());
            assertThat(entry.extensions()).isEqualTo(language.extensions());
            assertThat(entry.defaultFile()).isEqualTo(language.defaultFile());
            assertThat(entry.availableFrontendKinds()).isEqualTo(language.availableFrontendKinds());
            assertThat(entry.evaluation().applicableDimensions()).isEqualTo(language.applicableDimensions());
            assertThat(entry.evaluation().availableStyleChecks()).isEqualTo(language.availableStyleChecks());
            assertThat(entry.evaluation().defaultStyleChecks()).isEqualTo(language.defaultStyleChecks());
        }
    }

    @Test
    void identifiesEachEntryWithTheLanguageCodeAChallengeCarries() {
        PracticalTechnologyCatalogService technologies = technologies(withTemplates(allLanguages()), null);

        assertThat(entry(technologies, "java").language()).isEqualTo("JAVA");
        assertThat(entry(technologies, "java").displayName()).isEqualTo("Java");
        assertThat(entry(technologies, "java").defaultFile()).isEqualTo("Main.java");
        assertThat(entry(technologies, "javascript").extensions()).containsExactly("cjs", "js", "mjs");
        assertThat(entry(technologies, "typescript").language()).isEqualTo("TYPESCRIPT");
        assertThat(entry(technologies, "csharp").language()).isEqualTo("CSHARP");
        assertThat(entry(technologies, "csharp").displayName()).isEqualTo("C#");
        PracticalTechnologyResponse angular = entry(technologies, "angular");
        assertThat(angular.language()).isNull();
        assertThat(angular.displayName()).isEqualTo("Angular");
        assertThat(angular.extensions()).isEmpty();
        assertThat(angular.evaluation()).isNull();
    }

    @Test
    void sqlCarriesMetadataEvenWhenItsFeatureSwitchIsOff() {
        PracticalTechnologyResponse sql = entry(technologies(new MockEnvironment(), null), "sql-query");

        assertThat(sql.available()).isTrue();
        assertThat(sql.language()).isEqualTo("SQL");
        assertThat(sql.extensions()).containsExactly("sql");
        assertThat(sql.defaultFile()).isNotNull();
        assertThat(sql.availableFrontendKinds()).containsExactly("none");
        assertThat(sql.evaluation()).isNotNull();
    }

    @Test
    void angularNeedsAResolvableTemplateNotJustAComposableStack() {
        PracticalTechnologyCatalogService withoutTemplate = technologies(new MockEnvironment(), null);

        assertThat(entry(withoutTemplate, "angular").available()).isFalse();
        assertThat(entry(withoutTemplate, "angular").availabilityReason()).isNotBlank();
        assertThat(entry(withoutTemplate, "java").availableFrontendKinds()).containsExactly("none");
    }

    @Test
    void angularIsAvailableWhenTheTemplateIsConfiguredAndTheJavaKindsAgree() {
        PracticalTechnologyCatalogService configured = technologies(withTemplates(new MockEnvironment()), null);

        assertThat(entry(configured, "angular").available()).isTrue();
        assertThat(entry(configured, "java").availableFrontendKinds()).containsExactly("none", "angular",
                "typescript");
    }

    @Test
    void angularIsAvailableWhenTheTemplateIsBoundOnEveryJavaChallengeType() {
        PracticalChallengeCatalog bound = mock(PracticalChallengeCatalog.class);
        when(bound.hasBoundJavaFrontendTemplates(FrontendKind.ANGULAR)).thenReturn(true);
        PracticalTechnologyCatalogService technologies = technologies(new MockEnvironment(), bound);

        assertThat(entry(technologies, "angular").available()).isTrue();
        assertThat(entry(technologies, "java").availableFrontendKinds()).containsExactly("none", "angular");
    }

    @Test
    void theMetadataExposesNoImageOrCredentialField() {
        String shape = entry(technologies(withTemplates(allLanguages()), null), "java").toString().toLowerCase();

        assertThat(shape).doesNotContain("image", "digest", "token", "secret", "sha256", "template_repository");
    }
}
