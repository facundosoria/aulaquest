package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinition;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinitions;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Availability of the Angular composition: a frontend is offered when the stack composes it for a backend
 * language whose runtime serves it and a resolvable pin exists, as the frontend rule states.
 */
class TechnologyAvailabilityTest {

    private static final TechnologyDefinition ANGULAR = TechnologyDefinitions.byId("angular").orElseThrow();

    private static TechnologyAvailability availability(FrontendStackAvailabilityPort stacks,
            MockEnvironment environment) {
        ToolchainProperties templates = ToolchainProperties.from(environment);
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule()));
        DeployableFrontendKinds frontendKinds = new DeployableFrontendKinds(stacks, templates, null);
        return new TechnologyAvailability(registry, SqlFeature.disabled(), frontendKinds,
                new BaseTemplatePrerequisite(templates, null, new ChallengeLanguagePolicy(registry)));
    }

    private static FrontendStackAvailabilityPort javaAngular() {
        return language -> language == ProgrammingLanguage.JAVA
                ? List.of(FrontendKind.NONE, FrontendKind.ANGULAR) : List.of(FrontendKind.NONE);
    }

    private static FrontendStackAvailabilityPort csharpAngular() {
        return language -> language == ProgrammingLanguage.CSHARP
                ? List.of(FrontendKind.NONE, FrontendKind.ANGULAR) : List.of(FrontendKind.NONE);
    }

    private static FrontendStackAvailabilityPort everyLanguageAngular() {
        return language -> List.of(FrontendKind.NONE, FrontendKind.ANGULAR);
    }

    @Test
    void angularIsOfferedForACsharpBackendAsItAlreadyIsForJava() {
        MockEnvironment javaPin = new MockEnvironment()
                .withProperty("app.toolchain.java.frontend.angular.base-template-repository", "org/java-angular");
        MockEnvironment csharpPin = new MockEnvironment()
                .withProperty("app.toolchain.csharp.frontend.angular.base-template-repository", "org/csharp-angular");

        assertThat(availability(javaAngular(), javaPin).isAvailable(ANGULAR)).isTrue();
        assertThat(availability(csharpAngular(), csharpPin).isAvailable(ANGULAR)).isTrue();
    }

    @Test
    void angularIsNotOfferedWhenNoBackendThatCanRunItHasAPin() {
        MockEnvironment csharpPin = new MockEnvironment()
                .withProperty("app.toolchain.csharp.frontend.angular.base-template-repository", "org/csharp-angular");

        assertThat(availability(javaAngular(), new MockEnvironment()).isAvailable(ANGULAR)).isFalse();
        assertThat(availability(javaAngular(), csharpPin).isAvailable(ANGULAR)).isFalse();
    }

    @Test
    void aFrontendCompositionIsNeverOfferedForALanguageThatCannotRunOne() {
        MockEnvironment pin = new MockEnvironment()
                .withProperty("app.toolchain.javascript.frontend.angular.base-template-repository", "org/js-angular");
        MockEnvironment csharpPin = new MockEnvironment()
                .withProperty("app.toolchain.csharp.frontend.angular.base-template-repository", "org/csharp-angular");

        assertThat(availability(everyLanguageAngular(), pin).isAvailable(ANGULAR)).isFalse();
        assertThat(availability(everyLanguageAngular(), csharpPin).isAvailable(ANGULAR)).isTrue();
    }
}
