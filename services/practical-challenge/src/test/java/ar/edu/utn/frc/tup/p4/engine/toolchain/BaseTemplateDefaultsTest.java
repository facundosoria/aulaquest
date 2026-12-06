package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.engine.toolchain.BaseTemplateDefaults.BaseTemplatePin;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The base-template pins shipped in the source, and how a deployment overrides them. */
class BaseTemplateDefaultsTest {

    private static final String JS_REPOSITORY = "Plataforma-Unificada-TPI/base-template-javascript";
    private static final String JS_SHA = "45641f57b0cc09e89aa35337f0ec112b6de61c37";
    private static final String JAVA_REPOSITORY = "Plataforma-Unificada-TPI/base-template";
    private static final String JAVA_SHA = "86517c153624b40b74d6f91773aeaa607a5d26ea";

    @Test
    void javascriptAndJavaShipAPinAndTheInventoryIsVersioned() {
        assertThat(BaseTemplateDefaults.VERSION).isEqualTo(3);
        assertThat(BaseTemplateDefaults.of(ProgrammingLanguage.JAVASCRIPT))
                .contains(new BaseTemplatePin(JS_REPOSITORY, JS_SHA));
        assertThat(BaseTemplateDefaults.of(ProgrammingLanguage.JAVA))
                .contains(new BaseTemplatePin(JAVA_REPOSITORY, JAVA_SHA));
        for (ProgrammingLanguage language : ProgrammingLanguage.values()) {
            if (language != ProgrammingLanguage.JAVASCRIPT && language != ProgrammingLanguage.JAVA) {
                assertThat(BaseTemplateDefaults.of(language)).as(language.name()).isEmpty();
            }
        }
    }

    @Test
    void aPinNeedsARepositoryAndAFullCommit() {
        assertThatThrownBy(() -> new BaseTemplatePin(" ", JS_SHA)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BaseTemplatePin(JS_REPOSITORY, "main"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BaseTemplatePin(JS_REPOSITORY, JS_SHA.toUpperCase(Locale.ROOT)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void withoutDeploymentSettingsTheShippedPinsApplyAndOtherLanguagesStayUnconfigured() {
        ToolchainProperties properties = ToolchainProperties.from(new MockEnvironment());

        assertThat(properties.baseTemplateRepository(ProgrammingLanguage.JAVASCRIPT)).contains(JS_REPOSITORY);
        assertThat(properties.baseTemplateCommitSha(ProgrammingLanguage.JAVASCRIPT)).contains(JS_SHA);
        assertThat(properties.baseTemplateRepository(ProgrammingLanguage.JAVA)).contains(JAVA_REPOSITORY);
        assertThat(properties.baseTemplateCommitSha(ProgrammingLanguage.JAVA)).contains(JAVA_SHA);
        for (ProgrammingLanguage language : new ProgrammingLanguage[] {ProgrammingLanguage.TYPESCRIPT,
            ProgrammingLanguage.CSHARP, ProgrammingLanguage.SQL}) {
            assertThat(properties.baseTemplateRepository(language)).as(language.name()).isEmpty();
            assertThat(properties.baseTemplateCommitSha(language)).as(language.name()).isEmpty();
        }
    }

    @Test
    void aJavaRepositoryAloneKeepsItsOptionalCommitInsteadOfBorrowingTheShippedOne() {
        ToolchainProperties repositoryOnly = ToolchainProperties.from(new MockEnvironment()
                .withProperty("app.toolchain.java.base-template-repository", "org/custom-java"));

        assertThat(repositoryOnly.baseTemplateOverride(ProgrammingLanguage.JAVA))
                .isEqualTo(new ToolchainProperties.BaseTemplate("org/custom-java", null, false));
        assertThat(repositoryOnly.baseTemplate(ProgrammingLanguage.JAVA))
                .isEqualTo(new ToolchainProperties.BaseTemplate("org/custom-java", null, true));
        assertThat(repositoryOnly.baseTemplateCommitSha(ProgrammingLanguage.JAVA)).isEmpty();
    }

    @Test
    void theLegacyDeploymentSettingStillOverridesThePin() {
        ToolchainProperties properties = ToolchainProperties.from(new MockEnvironment()
                .withProperty("app.toolchain.javascript.base-template-repository", "org/custom")
                .withProperty("app.toolchain.javascript.base-template-commit-sha", "a".repeat(40)));

        assertThat(properties.baseTemplateRepository(ProgrammingLanguage.JAVASCRIPT)).contains("org/custom");
        assertThat(properties.baseTemplateCommitSha(ProgrammingLanguage.JAVASCRIPT)).contains("a".repeat(40));
    }

    @Test
    void blankDeploymentSettingsAreAbsentAndFallBackToTheWholeShippedPair() {
        ToolchainProperties blank = ToolchainProperties.from(new MockEnvironment()
                .withProperty("app.toolchain.javascript.base-template-repository", "")
                .withProperty("app.toolchain.javascript.base-template-commit-sha", " "));

        assertThat(blank.baseTemplate(ProgrammingLanguage.JAVASCRIPT))
                .isEqualTo(new ToolchainProperties.BaseTemplate(JS_REPOSITORY, JS_SHA, false));
    }

    @Test
    void anOverrideOfOnlyOneFieldIsIncompleteAndNeverMixedWithTheShippedPair() {
        ToolchainProperties repositoryOnly = ToolchainProperties.from(new MockEnvironment()
                .withProperty("app.toolchain.javascript.base-template-repository", "demo://git/base"));
        ToolchainProperties commitOnly = ToolchainProperties.from(new MockEnvironment()
                .withProperty("app.toolchain.javascript.base-template-commit-sha", "b".repeat(40)));

        assertThat(repositoryOnly.baseTemplate(ProgrammingLanguage.JAVASCRIPT))
                .isEqualTo(new ToolchainProperties.BaseTemplate("demo://git/base", null, true));
        assertThat(commitOnly.baseTemplate(ProgrammingLanguage.JAVASCRIPT))
                .isEqualTo(new ToolchainProperties.BaseTemplate(null, "b".repeat(40), true));
        for (ToolchainProperties incomplete : new ToolchainProperties[] {repositoryOnly, commitOnly}) {
            assertThat(incomplete.baseTemplateRepository(ProgrammingLanguage.JAVASCRIPT)).isEmpty();
            assertThat(incomplete.baseTemplateCommitSha(ProgrammingLanguage.JAVASCRIPT)).isEmpty();
        }
    }

    @Test
    void aLanguageWithoutAPinKeepsOnlyWhatTheDeploymentSets() {
        ToolchainProperties properties = ToolchainProperties.from(new MockEnvironment()
                .withProperty("app.toolchain.typescript.base-template-repository", "org/ts"));

        assertThat(properties.baseTemplateRepository(ProgrammingLanguage.TYPESCRIPT)).contains("org/ts");
        assertThat(properties.baseTemplateCommitSha(ProgrammingLanguage.TYPESCRIPT)).isEmpty();
    }
}
