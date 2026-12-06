package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Which immutable template a component may be scaffolded from: only a configured repository at a full SHA. */
class PinnedComponentTemplateSourcesTest {

    private static final String SHA = "adf8a365d58dfd577eb287cebcd34d536cfd3e3f";
    private static final String JS_SHA = "45641f57b0cc09e89aa35337f0ec112b6de61c37";
    private static final String JAVA_REPOSITORY = "Plataforma-Unificada-TPI/base-template";
    private static final String JAVA_SHA = "86517c153624b40b74d6f91773aeaa607a5d26ea";

    private static ToolchainProperties.Settings withFrontend(String kind, String repository, String sha) {
        ToolchainProperties.FrontendSettings frontend = new ToolchainProperties.FrontendSettings();
        frontend.setBaseTemplateRepository(repository);
        frontend.setBaseTemplateCommitSha(sha);
        ToolchainProperties.Settings settings = new ToolchainProperties.Settings();
        settings.setFrontend(Map.of(kind, frontend));
        return settings;
    }

    private static PinnedComponentTemplateSources sources(ToolchainProperties properties, String globalRepository,
            String globalSha) {
        return new PinnedComponentTemplateSources(new BaseTemplateResolver(properties), globalRepository, globalSha,
                (repository, commit, organizationId) -> List.of(new WorkspaceFile("pom.xml", repository + "@" + commit)));
    }

    @Test
    void aFrontendIsTakenFromTheFrontendFolderOfTheConfiguredCompositePin() {
        TemplateSource source = sources(ToolchainProperties.of(Map.of("java",
                withFrontend("angular", "Org/base-template-java-angular", SHA))), null, null)
                .resolve("angular", ExecutionFunction.FRONTEND);

        assertThat(source.verified()).isTrue();
        assertThat(source.repository()).isEqualTo("Org/base-template-java-angular");
        assertThat(source.commitSha()).isEqualTo(SHA);
        assertThat(source.subtree()).isEqualTo("frontend/");
    }

    @Test
    void aShippedLanguagePinIsAcceptedForABackendWithTheWholeRepositoryAsSubtree() {
        TemplateSource source = sources(ToolchainProperties.none(), null, null)
                .resolve("javascript", ExecutionFunction.BACKEND);

        assertThat(source.verified()).isTrue();
        assertThat(source.repository()).isEqualTo("Plataforma-Unificada-TPI/base-template-javascript");
        assertThat(source.commitSha()).isEqualTo(JS_SHA);
        assertThat(source.subtree()).isEmpty();
    }

    @Test
    void aGlobalTemplateWithoutAPinIsNeverResolvedToAFloatingHead() {
        TemplateSource source = sources(ToolchainProperties.none(), "Org/base-template", "")
                .resolve("java", ExecutionFunction.BACKEND);

        assertThat(source.verified()).isFalse();
        assertThat(source.unavailableCode()).isEqualTo("TEMPLATE_PIN_MISSING");
        assertThat(source.reason()).contains("Org/base-template");
    }

    @Test
    void aBranchNameOrAShortShaIsNotAnImmutablePin() {
        assertThat(sources(ToolchainProperties.none(), "Org/base-template", "main")
                .resolve("java", ExecutionFunction.BACKEND).unavailableCode()).isEqualTo("TEMPLATE_PIN_MISSING");
        assertThat(sources(ToolchainProperties.none(), "Org/base-template", "8fd9a02")
                .resolve("java", ExecutionFunction.BACKEND).unavailableCode()).isEqualTo("TEMPLATE_PIN_MISSING");
    }

    @Test
    void aCompleteGlobalPinMakesJavaAvailable() {
        TemplateSource source = sources(ToolchainProperties.none(), "Org/base-template", SHA)
                .resolve("java", ExecutionFunction.BACKEND);

        assertThat(source.verified()).isTrue();
        assertThat(source.repository()).isEqualTo("Org/base-template");
    }

    @Test
    void theCanonicalJavaTemplateUsesItsVerifiedPinWhenTheGlobalCommitIsAbsent() {
        for (String commit : new String[] {null, "", " "}) {
            TemplateSource source = sources(ToolchainProperties.none(), JAVA_REPOSITORY, commit)
                    .resolve("java", ExecutionFunction.BACKEND);

            assertThat(source.verified()).isTrue();
            assertThat(source.repository()).isEqualTo(JAVA_REPOSITORY);
            assertThat(source.commitSha()).isEqualTo(JAVA_SHA);
            assertThat(source.subtree()).isEmpty();
        }
    }

    @Test
    void theCanonicalJavaTemplateIsCompletedFromAUrlFormGlobalRepository() {
        for (String reference : List.of(
                "https://github.com/Plataforma-Unificada-TPI/base-template",
                "https://github.com/Plataforma-Unificada-TPI/base-template.git",
                "Plataforma-Unificada-TPI/BASE-TEMPLATE")) {
            TemplateSource source = sources(ToolchainProperties.none(), reference, null)
                    .resolve("java", ExecutionFunction.BACKEND);

            assertThat(source.verified()).isTrue();
            assertThat(source.repository()).isEqualTo(reference);
            assertThat(source.commitSha()).isEqualTo(JAVA_SHA);
        }
    }

    @Test
    void aCanonicalJavaLanguageOverrideRepositoryAloneUsesTheVerifiedPin() {
        ToolchainProperties.Settings settings = new ToolchainProperties.Settings();
        settings.setBaseTemplateRepository("https://github.com/Plataforma-Unificada-TPI/base-template");
        TemplateSource source = sources(ToolchainProperties.of(Map.of("java", settings)), null, null)
                .resolve("java", ExecutionFunction.BACKEND);

        assertThat(source.verified()).isTrue();
        assertThat(source.commitSha()).isEqualTo(JAVA_SHA);
    }

    @Test
    void javaHasAVerifiedDefaultWithoutDeploymentOverrides() {
        TemplateSource source = sources(ToolchainProperties.none(), null, null)
                .resolve("java", ExecutionFunction.BACKEND);

        assertThat(source.verified()).isTrue();
        assertThat(source.repository()).isEqualTo(JAVA_REPOSITORY);
        assertThat(source.commitSha()).isEqualTo(JAVA_SHA);
    }

    @Test
    void anExplicitCanonicalJavaCommitIsNeverReplacedByTheDefault() {
        assertThat(sources(ToolchainProperties.none(), JAVA_REPOSITORY, SHA)
                .resolve("java", ExecutionFunction.BACKEND).commitSha()).isEqualTo(SHA);
        for (String commit : new String[] {"main", "86517c1"}) {
            assertThat(sources(ToolchainProperties.none(), JAVA_REPOSITORY, commit)
                    .resolve("java", ExecutionFunction.BACKEND).unavailableCode()).isEqualTo("TEMPLATE_PIN_MISSING");
        }
    }

    @Test
    void nothingConfiguredIsUnavailableWithAClearReasonNotAFakeSource() {
        TemplateSource csharp = sources(ToolchainProperties.none(), null, null)
                .resolve("csharp", ExecutionFunction.BACKEND);
        TemplateSource angular = sources(ToolchainProperties.none(), null, null)
                .resolve("angular", ExecutionFunction.FRONTEND);

        assertThat(csharp.verified()).isFalse();
        assertThat(csharp.unavailableCode()).isEqualTo("TEMPLATE_SOURCE_UNAVAILABLE");
        assertThat(angular.verified()).isFalse();
        assertThat(angular.unavailableCode()).isEqualTo("TEMPLATE_SOURCE_UNAVAILABLE");
    }

    @Test
    void aTechnologyWithNoTemplateForThatFunctionIsUnsupported() {
        TemplateSource source = sources(ToolchainProperties.none(), "Org/base-template", SHA)
                .resolve("angular", ExecutionFunction.BACKEND);

        assertThat(source.verified()).isFalse();
        assertThat(source.unavailableCode()).isEqualTo("FUNCTION_UNSUPPORTED");
    }

    @Test
    void onlyAVerifiedSourceCanBeRead() {
        PinnedComponentTemplateSources sources = sources(ToolchainProperties.none(), "Org/base-template", SHA);

        assertThat(sources.read(sources.resolve("java", ExecutionFunction.BACKEND), null))
                .extracting(WorkspaceFile::content).containsExactly("Org/base-template@" + SHA);
        assertThatThrownBy(() -> sources.read(sources.resolve("csharp", ExecutionFunction.BACKEND), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static PinnedComponentTemplateSources bothSections() {
        return sources(ToolchainProperties.of(Map.of(
                "java", withFrontend("angular", "Org/base-template-java-angular", SHA),
                "csharp", withFrontend("angular", "Org/base-template-csharp-angular", JS_SHA))), null, null);
    }

    @Test
    void aFrontendOfACSharpBackendIsTakenFromTheCSharpSection() {
        TemplateSource source = bothSections().resolve("angular", ExecutionFunction.FRONTEND, ProgrammingLanguage.CSHARP);

        assertThat(source.repository()).isEqualTo("Org/base-template-csharp-angular");
        assertThat(source.commitSha()).isEqualTo(JS_SHA);
        assertThat(source.subtree()).isEqualTo("frontend/");
    }

    @ParameterizedTest
    @EnumSource(value = ProgrammingLanguage.class, names = {"JAVA", "JAVASCRIPT", "TYPESCRIPT", "SQL"})
    void aLanguageWithoutAFrontendSectionKeepsTheJavaCompositeAsTheNeutralDefault(ProgrammingLanguage language) {
        assertThat(bothSections().resolve("angular", ExecutionFunction.FRONTEND, language).repository())
                .isEqualTo("Org/base-template-java-angular");
        assertThat(bothSections().resolve("angular", ExecutionFunction.FRONTEND, null).repository())
                .isEqualTo("Org/base-template-java-angular");
        assertThat(bothSections().resolve("angular", ExecutionFunction.FRONTEND).repository())
                .isEqualTo("Org/base-template-java-angular");
    }

    @Test
    void aCSharpSectionWithoutTheFrontendIsReportedInsteadOfFallingBackToJava() {
        TemplateSource source = bothSections().resolve("typescript", ExecutionFunction.FRONTEND,
                ProgrammingLanguage.CSHARP);

        assertThat(source.verified()).isFalse();
        assertThat(source.unavailableCode()).isEqualTo("TEMPLATE_SOURCE_UNAVAILABLE");
    }

    @Test
    void aBackendIgnoresTheLanguageOfTheChallenge() {
        assertThat(sources(ToolchainProperties.none(), null, null)
                .resolve("javascript", ExecutionFunction.BACKEND, ProgrammingLanguage.CSHARP).commitSha())
                .isEqualTo(JS_SHA);
    }
}
