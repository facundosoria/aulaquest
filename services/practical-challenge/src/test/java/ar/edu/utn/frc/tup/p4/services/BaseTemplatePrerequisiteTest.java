package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyResponse;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * An enabled language is published only when challenge creation can resolve its base template: from the
 * language setting, the pin shipped in the source, or a template bound to a challenge type.
 */
class BaseTemplatePrerequisiteTest {

    private static PracticalTechnologyResponse entry(MockEnvironment environment, PracticalChallengeCatalog bindings,
            String id) {
        ToolchainProperties properties = ToolchainProperties.from(environment);
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule(),
                new JavaScriptToolchainModule(), new TypeScriptToolchainModule()), properties);
        return new PracticalTechnologyCatalogService(registry, SqlFeature.disabled(),
                language -> List.of(FrontendKind.NONE), new StaticAnalyzerRegistry(), properties, bindings)
                .catalog().technologies().stream().filter(candidate -> candidate.id().equals(id)).findFirst()
                .orElseThrow();
    }

    private static MockEnvironment typescriptOn() {
        return new MockEnvironment().withProperty("app.toolchain.typescript.enabled", "true");
    }

    @Test
    void anEnabledLanguageWithoutAnyResolvableTemplateIsUnavailableWithItsOwnReason() {
        PracticalTechnologyResponse typescript = entry(typescriptOn(), null, "typescript");

        assertThat(typescript.id()).isEqualTo("typescript");
        assertThat(typescript.available()).isFalse();
        assertThat(typescript.availabilityReason())
                .isEqualTo("TypeScript base template is not configured for challenge creation");
        assertThat(typescript.extensions()).isEmpty();
        assertThat(typescript.evaluation()).isNull();
    }

    @Test
    void aDisabledLanguageStaysListedWithTheSwitchedOffReason() {
        PracticalTechnologyResponse typescript = entry(new MockEnvironment(), null, "typescript");

        assertThat(typescript.id()).isEqualTo("typescript");
        assertThat(typescript.available()).isFalse();
        assertThat(typescript.availabilityReason()).isEqualTo("TypeScript toolchain is unavailable");
    }

    @Test
    void aLanguageSettingMakesTheLanguageAvailable() {
        MockEnvironment environment = typescriptOn()
                .withProperty("app.toolchain.typescript.base-template-repository", "org/typescript");

        assertThat(entry(environment, null, "typescript").available()).isTrue();
    }

    @Test
    void aTemplateBoundToACreatableTypeMakesTheLanguageAvailableWithoutAnyLanguageSetting() {
        PracticalChallengeCatalog bindings = mock(PracticalChallengeCatalog.class);
        when(bindings.hasBoundTemplate(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.TYPESCRIPT))
                .thenReturn(true);

        assertThat(entry(typescriptOn(), bindings, "typescript").available()).isTrue();
    }

    @Test
    void bindingsOfAnotherLanguageDoNotCount() {
        PracticalChallengeCatalog bindings = mock(PracticalChallengeCatalog.class);
        when(bindings.hasBoundTemplate(any(), eq(ProgrammingLanguage.JAVA))).thenReturn(true);

        assertThat(entry(typescriptOn(), bindings, "typescript").available()).isFalse();
    }

    @Test
    void partialBindingsStayPublishedBecauseOneBooleanCannotSayWhichTypesWork() {
        PracticalChallengeCatalog bindings = mock(PracticalChallengeCatalog.class);
        when(bindings.hasBoundTemplate(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.TYPESCRIPT))
                .thenReturn(true);
        when(bindings.hasBoundTemplate(ChallengeType.SOKOBAN_CODE_GATES, ProgrammingLanguage.TYPESCRIPT))
                .thenReturn(false);

        assertThat(entry(typescriptOn(), bindings, "typescript").available()).isTrue();
    }

    @Test
    void javaScriptIsAvailableThroughTheShippedPinAndJavaNeedsNoLanguageTemplate() {
        MockEnvironment environment = new MockEnvironment().withProperty("app.toolchain.javascript.enabled", "true");

        assertThat(entry(environment, null, "javascript").available()).isTrue();
        assertThat(entry(environment, null, "java").available()).isTrue();
    }

    @Test
    void sqlIsNotJudgedByTheTemplateRule() {
        assertThat(entry(new MockEnvironment(), null, "sql-query").availabilityReason()).isNull();
    }

    @Test
    void anIncompleteJavaScriptPinMakesItUnavailableWithItsOwnReasonAndIsNeverMixed() {
        MockEnvironment environment = new MockEnvironment().withProperty("app.toolchain.javascript.enabled", "true")
                .withProperty("app.toolchain.javascript.base-template-repository", "org/custom");

        PracticalTechnologyResponse javascript = entry(environment, null, "javascript");

        assertThat(javascript.available()).isFalse();
        assertThat(javascript.availabilityReason())
                .isEqualTo("JavaScript base template pin is incomplete: repository and commit must be set together");
    }

    @Test
    void aValidBoundTemplateKeepsALanguageAvailableEvenWithAnIncompleteDefaultPin() {
        MockEnvironment environment = new MockEnvironment().withProperty("app.toolchain.javascript.enabled", "true")
                .withProperty("app.toolchain.javascript.base-template-commit-sha", "b".repeat(40));
        PracticalChallengeCatalog bindings = mock(PracticalChallengeCatalog.class);
        when(bindings.hasBoundTemplate(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVASCRIPT))
                .thenReturn(true);

        assertThat(entry(environment, bindings, "javascript").available()).isTrue();
    }
}
