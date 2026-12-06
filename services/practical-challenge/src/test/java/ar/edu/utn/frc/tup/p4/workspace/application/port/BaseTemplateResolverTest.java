package ar.edu.utn.frc.tup.p4.workspace.application.port;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BaseTemplateResolverTest {

    private final BaseTemplateResolver resolver = new BaseTemplateResolver();

    @Test
    void typeTemplateWinsOverGlobal() {
        ResolvedBaseTemplate resolved = resolver.resolve("https://git/type-template", "sha-type",
                "https://git/global", "sha-global");

        assertThat(resolved.repositoryUrl()).isEqualTo("https://git/type-template");
        assertThat(resolved.commitSha()).isEqualTo("sha-type");
    }

    @Test
    void carriesTheGlobalPinnedCommitWhenItFallsBackToTheGlobalTemplate() {
        ResolvedBaseTemplate resolved = resolver.resolve(null, null,
                "https://git/global", "sha-global");

        assertThat(resolved.repositoryUrl()).isEqualTo("https://git/global");
        assertThat(resolved.commitSha()).isEqualTo("sha-global");
    }

    @Test
    void carriesANullCommitWhenTheGlobalTemplateHasNoPinnedCommit() {
        ResolvedBaseTemplate resolved = resolver.resolve(null, null, "https://git/global", null);

        assertThat(resolved.repositoryUrl()).isEqualTo("https://git/global");
        assertThat(resolved.commitSha()).isNull();
    }

    @Test
    void raisesNotConfiguredWhenTypeTemplateIsBlank() {
        assertThatThrownBy(() -> resolver.resolve("  ", "sha-type", " ", null))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
    }

    @Test
    void raisesNotConfiguredWhenNothingPresent() {
        assertThatThrownBy(() -> resolver.resolve(null, null, null, null))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
    }

    @Test
    void languagePropertiesNeverFallBackToJavaAndTheRowStillWins() {
        var environment = new org.springframework.mock.env.MockEnvironment()
                .withProperty("app.toolchain.javascript.base-template-repository", "org/javascript")
                .withProperty("app.toolchain.javascript.base-template-commit-sha", "js-sha");
        var configured = new BaseTemplateResolver(environment);
        var js = ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVASCRIPT;
        assertThat(configured.resolve(null, null, "org/java", "java-sha", js))
                .isEqualTo(new ResolvedBaseTemplate("org/javascript", "js-sha"));
        assertThat(configured.resolve("org/row", "row-sha", "org/java", "java-sha", js))
                .isEqualTo(new ResolvedBaseTemplate("org/row", "row-sha"));
        assertThat(configured.resolve(null, null, "org/java", "java-sha",
                ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA))
                .isEqualTo(new ResolvedBaseTemplate("org/java", "java-sha"));
        // JavaScript ships its own pair, so it never needs (or falls back to) the Java template.
        assertThat(resolver.resolve(null, null, "org/java", "java-sha", js)).isEqualTo(new ResolvedBaseTemplate(
                "Plataforma-Unificada-TPI/base-template-javascript", "45641f57b0cc09e89aa35337f0ec112b6de61c37"));
        // A language that ships no pair stays unconfigured and never borrows the Java template.
        assertThatThrownBy(() -> resolver.resolve(null, null, "org/java", "java-sha",
                ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.TYPESCRIPT))
                .isInstanceOf(WorkspaceNotConfiguredException.class)
                .hasMessageContaining("app.toolchain.typescript.base-template-repository");
    }


    @Test
    void javaMayExplicitlyOverrideItsBaseAndAnUnpinnedLanguageKeepsAnOptionalSha() {
        var configured = new BaseTemplateResolver(new org.springframework.mock.env.MockEnvironment()
                .withProperty("app.toolchain.java.base-template-repository", "org/java-override")
                .withProperty("app.toolchain.typescript.base-template-repository", "org/ts")
                .withProperty("app.toolchain.typescript.base-template-commit-sha", "  "));
        assertThat(configured.resolve(null, null, "org/global", "global-sha",
                ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA))
                .isEqualTo(new ResolvedBaseTemplate("org/java-override", null));
        assertThat(configured.resolve(null, null, "org/global", "global-sha",
                ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.TYPESCRIPT).commitSha()).isNull();
    }

    @Test
    void javaUsesTheVerifiedGlobalDefaultWithoutOverridingCustomSources() {
        BaseTemplateResolver configured = new BaseTemplateResolver(new MockEnvironment());
        String repository = "Plataforma-Unificada-TPI/base-template";
        String commit = "86517c153624b40b74d6f91773aeaa607a5d26ea";

        assertThat(configured.resolve(null, null, null, null, ProgrammingLanguage.JAVA))
                .isEqualTo(new ResolvedBaseTemplate(repository, commit));
        assertThat(configured.resolve(null, null, repository, " ", ProgrammingLanguage.JAVA))
                .isEqualTo(new ResolvedBaseTemplate(repository, commit));
        assertThat(configured.resolve(null, null, repository, "custom-sha", ProgrammingLanguage.JAVA))
                .isEqualTo(new ResolvedBaseTemplate(repository, "custom-sha"));
        assertThat(configured.resolve(null, null, "org/custom", null, ProgrammingLanguage.JAVA))
                .isEqualTo(new ResolvedBaseTemplate("org/custom", null));
        assertThat(configured.resolve("org/bound", "bound-sha", repository, null, ProgrammingLanguage.JAVA))
                .isEqualTo(new ResolvedBaseTemplate("org/bound", "bound-sha"));
    }

    @Test
    void frontendTemplateOverridesLanguageAndGlobalTemplates() {
        var configured = new BaseTemplateResolver(new org.springframework.mock.env.MockEnvironment()
                .withProperty("app.toolchain.java.frontend.angular.base-template-repository", "org/java-angular")
                .withProperty("app.toolchain.java.frontend.angular.base-template-commit-sha", "angular-sha")
                .withProperty("app.toolchain.java.base-template-repository", "org/java")
                .withProperty("app.toolchain.java.base-template-commit-sha", "java-sha"));

        assertThat(configured.resolve(null, null, "org/global", "global-sha",
                ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA,
                ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind.ANGULAR))
                .isEqualTo(new ResolvedBaseTemplate("org/java-angular", "angular-sha"));
    }

    @Test
    void selectedFrontendNeverFallsBackToTheJavaTemplate() {
        for (FrontendKind kind : List.of(FrontendKind.ANGULAR, FrontendKind.TYPESCRIPT,
                FrontendKind.JAVASCRIPT, FrontendKind.STATIC)) {
            assertThatThrownBy(() -> resolver.resolve(null, null, "org/java", "java-sha",
                    ProgrammingLanguage.JAVA, kind))
                    .isInstanceOf(WorkspaceNotConfiguredException.class)
                    .hasMessageContaining("app.toolchain.java.frontend."
                            + kind.name().toLowerCase(java.util.Locale.ROOT) + ".base-template-repository");
        }
    }

    @Test
    void selectedFrontendIgnoresLegacyPreferredJavaTemplate() {
        var configured = new BaseTemplateResolver(new org.springframework.mock.env.MockEnvironment()
                .withProperty("app.toolchain.java.frontend.javascript.base-template-repository",
                        "Plataforma-Unificada-TPI/base-template-java-javascript")
                .withProperty("app.toolchain.java.frontend.javascript.base-template-commit-sha",
                        "javascript-sha"));

        assertThat(configured.resolveSelectedFrontend("org/java", "java-sha",
                ProgrammingLanguage.JAVA, FrontendKind.JAVASCRIPT))
                .isEqualTo(new ResolvedBaseTemplate(
                        "Plataforma-Unificada-TPI/base-template-java-javascript", "javascript-sha"));
    }

    @Test
    void selectedFrontendKeepsBoundCompositeTemplateWhenDeploymentOverrideIsMissing() {
        var resolver = new BaseTemplateResolver(new org.springframework.mock.env.MockEnvironment());

        assertThat(resolver.resolveSelectedFrontend("org/java-javascript", "bound-sha",
                "org/java", "java-sha", ProgrammingLanguage.JAVA, FrontendKind.JAVASCRIPT))
                .isEqualTo(new ResolvedBaseTemplate("org/java-javascript", "bound-sha"));
    }


    @Test
    void anIncompleteLanguagePinIsRefusedWithAnExplicitReasonInsteadOfMixingPairs() {
        BaseTemplateResolver incomplete = new BaseTemplateResolver(new MockEnvironment()
                .withProperty("app.toolchain.javascript.base-template-repository", "org/custom"));

        assertThatThrownBy(() -> incomplete.resolve(null, null, "org/java", "java-sha", ProgrammingLanguage.JAVASCRIPT))
                .isInstanceOf(WorkspaceNotConfiguredException.class)
                .hasMessageContaining("pin is incomplete");
    }

    @Test
    void aBoundTemplateStillWinsOverAnIncompleteLanguagePin() {
        BaseTemplateResolver incomplete = new BaseTemplateResolver(new MockEnvironment()
                .withProperty("app.toolchain.javascript.base-template-commit-sha", "b".repeat(40)));

        assertThat(incomplete.resolve("bound/repo", "c".repeat(40), "org/java", "java-sha",
                ProgrammingLanguage.JAVASCRIPT)).isEqualTo(new ResolvedBaseTemplate("bound/repo", "c".repeat(40)));
    }

    @Test
    void theCanonicalJavaRepositoryMatchesThroughUrlGitSuffixCaseAndTrailingSlash() {
        BaseTemplateResolver configured = new BaseTemplateResolver(new MockEnvironment());
        String commit = "86517c153624b40b74d6f91773aeaa607a5d26ea";

        for (String reference : List.of(
                "https://github.com/Plataforma-Unificada-TPI/base-template",
                "https://github.com/Plataforma-Unificada-TPI/base-template.git",
                "https://github.com/plataforma-unificada-tpi/BASE-TEMPLATE/",
                "git@github.com:Plataforma-Unificada-TPI/base-template.git")) {
            assertThat(configured.resolve(null, null, reference, null, ProgrammingLanguage.JAVA))
                    .isEqualTo(new ResolvedBaseTemplate(reference, commit));
        }
        assertThat(configured.resolve(null, null, "Org/custom", null, ProgrammingLanguage.JAVA))
                .isEqualTo(new ResolvedBaseTemplate("Org/custom", null));
    }

    @Test
    void aCanonicalJavaLanguageOverrideWithoutACommitIsCompletedWithTheShippedPin() {
        String reference = "https://github.com/Plataforma-Unificada-TPI/base-template.git";
        BaseTemplateResolver configured = new BaseTemplateResolver(new MockEnvironment()
                .withProperty("app.toolchain.java.base-template-repository", reference));

        assertThat(configured.resolve(null, null, "org/global", "global-sha", ProgrammingLanguage.JAVA))
                .isEqualTo(new ResolvedBaseTemplate(reference, "86517c153624b40b74d6f91773aeaa607a5d26ea"));
    }

    @Test
    void aJavaCommitOnlyOverrideIsRefusedInsteadOfSilentlyUsingTheShippedPair() {
        BaseTemplateResolver configured = new BaseTemplateResolver(new MockEnvironment()
                .withProperty("app.toolchain.java.base-template-commit-sha",
                        "adf8a365d58dfd577eb287cebcd34d536cfd3e3f"));

        assertThatThrownBy(() -> configured.resolve(null, null, null, null, ProgrammingLanguage.JAVA))
                .isInstanceOf(WorkspaceNotConfiguredException.class)
                .hasMessageContaining("app.toolchain.java.base-template-repository");
    }

    @Test
    void anUnparseableGlobalReferenceIsNeverCompletedWithTheShippedPin() {
        assertThat(new BaseTemplateResolver(new MockEnvironment())
                .resolve(null, null, "not-a-repository", null, ProgrammingLanguage.JAVA))
                .isEqualTo(new ResolvedBaseTemplate("not-a-repository", null));
    }

    @Test
    void nothingSuppliedUsesTheShippedJavaScriptPairAndACompleteOverrideReplacesItWhole() {
        assertThat(new BaseTemplateResolver(new MockEnvironment()).resolve(null, null, null, null,
                ProgrammingLanguage.JAVASCRIPT)).isEqualTo(new ResolvedBaseTemplate(
                "Plataforma-Unificada-TPI/base-template-javascript", "45641f57b0cc09e89aa35337f0ec112b6de61c37"));
        assertThat(new BaseTemplateResolver(new MockEnvironment()
                .withProperty("app.toolchain.javascript.base-template-repository", "org/custom")
                .withProperty("app.toolchain.javascript.base-template-commit-sha", "b".repeat(40)))
                .resolve(null, null, null, null, ProgrammingLanguage.JAVASCRIPT))
                .isEqualTo(new ResolvedBaseTemplate("org/custom", "b".repeat(40)));
    }
}
