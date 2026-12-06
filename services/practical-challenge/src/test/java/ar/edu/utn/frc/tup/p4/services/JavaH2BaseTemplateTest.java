package ar.edu.utn.frc.tup.p4.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.enums.PersistenceKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;

/**
 * The Java plus H2 base template: H2 is available only when the deployment names a complete pin, the template that is
 * generated is that one and never the plain Java one, and a frontend next to H2 is still refused.
 */
class JavaH2BaseTemplateTest {

    private static final String REPOSITORY = "https://github.com/Plataforma-Unificada-TPI/base-template-java-h2";
    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";
    private static final String GLOBAL = "https://github.com/org/base-template-java";
    private static final String GLOBAL_SHA = "fedcba9876543210fedcba9876543210fedcba98";

    private static ToolchainProperties pinned(String repository, String sha) {
        ToolchainProperties.FrontendSettings pin = new ToolchainProperties.FrontendSettings();
        pin.setBaseTemplateRepository(repository);
        pin.setBaseTemplateCommitSha(sha);
        ToolchainProperties.Settings java = new ToolchainProperties.Settings();
        java.setH2(pin);
        return ToolchainProperties.of(Map.of("java", java));
    }

    private static ChallengeCompositionAvailability availability(ToolchainProperties settings) {
        return new ChallengeCompositionAvailability(null, settings, null, null);
    }

    // ---- availability -------------------------------------------------------------------------------------------

    @Test
    void withoutAPinH2StaysUnavailableAndSaysWhy() {
        assertThat(availability(ToolchainProperties.none()).persistenceProblem(PersistenceKind.H2))
                .hasValueSatisfying(reason -> assertThat(reason).contains("verified Java plus H2 base template"));
        assertThat(availability(ToolchainProperties.none()).persistenceProblem(null)).isEmpty();
    }

    @Test
    void aCompletePinMakesH2AvailableWithoutAFrontend() {
        ChallengeCompositionAvailability availability = availability(pinned(REPOSITORY, SHA));

        assertThat(availability.persistenceProblem(PersistenceKind.H2)).isEmpty();
        assertThat(availability.persistenceProblem(PersistenceKind.H2, FrontendKind.NONE)).isEmpty();
        assertThat(availability.persistenceProblem(PersistenceKind.H2, FrontendKind.ANGULAR))
                .hasValueSatisfying(reason -> assertThat(reason).contains("Angular").contains("of its own"));
    }

    @Test
    void aPartialOrMalformedPinIsNeverAvailableAndIsReportedAsIncomplete() {
        for (ToolchainProperties settings : new ToolchainProperties[] {pinned(REPOSITORY, null), pinned(null, SHA),
            pinned(REPOSITORY, "main"), pinned(REPOSITORY, SHA.toUpperCase()), pinned(REPOSITORY, SHA.substring(1))}) {
            assertThat(availability(settings).persistenceProblem(PersistenceKind.H2))
                    .hasValueSatisfying(reason -> assertThat(reason).contains("incomplete"));
        }
    }

    // ---- resolution ---------------------------------------------------------------------------------------------

    @Test
    void anH2ChallengeIsGeneratedFromTheH2TemplateEvenWhenTheTypeRowNamesAnotherOne() {
        BaseTemplateResolver resolver = new BaseTemplateResolver(pinned(REPOSITORY, SHA));

        ResolvedBaseTemplate h2 = resolver.resolveForPersistence("https://github.com/org/type-row", "a".repeat(40),
                GLOBAL, GLOBAL_SHA, ProgrammingLanguage.JAVA, FrontendKind.NONE, PersistenceKind.H2);

        assertThat(h2.repositoryUrl()).isEqualTo(REPOSITORY);
        assertThat(h2.commitSha()).isEqualTo(SHA);
    }

    @Test
    void aChallengeWithoutPersistenceResolvesExactlyAsBefore() {
        BaseTemplateResolver resolver = new BaseTemplateResolver(pinned(REPOSITORY, SHA));

        ResolvedBaseTemplate plain = resolver.resolveForPersistence(null, null, GLOBAL, GLOBAL_SHA,
                ProgrammingLanguage.JAVA, FrontendKind.NONE, null);

        assertThat(plain.repositoryUrl()).isEqualTo(GLOBAL);
        assertThat(plain.commitSha()).isEqualTo(GLOBAL_SHA);
        assertThat(plain).isEqualTo(resolver.resolve(null, null, GLOBAL, GLOBAL_SHA, ProgrammingLanguage.JAVA,
                FrontendKind.NONE));
    }

    @Test
    void h2WithoutAPinFailsInsteadOfFallingBackToAJavaTemplateThatHasNoH2() {
        BaseTemplateResolver resolver = new BaseTemplateResolver(ToolchainProperties.none());

        assertThatThrownBy(() -> resolver.resolveForPersistence(null, null, GLOBAL, GLOBAL_SHA,
                ProgrammingLanguage.JAVA, FrontendKind.NONE, PersistenceKind.H2))
                .isInstanceOf(WorkspaceNotConfiguredException.class).hasMessageContaining("app.toolchain.java.h2");
    }

    @Test
    void h2WithAFrontendFailsBecauseNoTemplateExistsForTheCombination() {
        BaseTemplateResolver resolver = new BaseTemplateResolver(pinned(REPOSITORY, SHA));

        assertThatThrownBy(() -> resolver.resolveForPersistence(null, null, GLOBAL, GLOBAL_SHA,
                ProgrammingLanguage.JAVA, FrontendKind.ANGULAR, PersistenceKind.H2))
                .isInstanceOf(WorkspaceNotConfiguredException.class).hasMessageContaining("angular");
    }

    // ---- the deployment properties bind ---------------------------------------------------------------------------

    @Test
    void thePinBindsFromTheDeploymentProperties() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.toolchain.java.h2.base-template-repository", REPOSITORY)
                .withProperty("app.toolchain.java.h2.base-template-commit-sha", SHA);

        ToolchainProperties bound = ToolchainProperties.from(environment);

        assertThat(bound.h2BaseTemplateRepository(ProgrammingLanguage.JAVA)).contains(REPOSITORY);
        assertThat(bound.h2BaseTemplateCommitSha(ProgrammingLanguage.JAVA)).contains(SHA);
        assertThat(bound.h2PinIncomplete(ProgrammingLanguage.JAVA)).isFalse();
        assertThat(ToolchainProperties.from(new MockEnvironment()).h2BaseTemplateRepository(ProgrammingLanguage.JAVA))
                .isEmpty();
    }
}
