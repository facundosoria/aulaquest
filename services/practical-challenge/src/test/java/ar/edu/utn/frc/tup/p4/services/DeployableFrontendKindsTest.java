package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The one rule that decides which frontend kinds a backend language offers: a configured pin or a template bound
 * on every creatable challenge type of a language whose runtime serves a frontend. A kind whose pin is missing is
 * never advertised, and a language that cannot run a frontend never gets one from a binding either.
 */
class DeployableFrontendKindsTest {

    private static FrontendStackAvailabilityPort csharpAngular() {
        return language -> language == ProgrammingLanguage.CSHARP
                ? List.of(FrontendKind.NONE, FrontendKind.ANGULAR) : List.of(FrontendKind.NONE);
    }

    private static FrontendStackAvailabilityPort everyLanguageAngular() {
        return language -> List.of(FrontendKind.NONE, FrontendKind.ANGULAR);
    }

    @Test
    void aConfiguredPinOffersTheKindForCsharpExactlyAsForJava() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.toolchain.csharp.frontend.angular.base-template-repository", "org/csharp-angular")
                .withProperty("app.toolchain.java.frontend.angular.base-template-repository", "org/java-angular");
        DeployableFrontendKinds kinds = new DeployableFrontendKinds(everyLanguageAngular(),
                ToolchainProperties.from(environment), null);

        assertThat(kinds.of(ProgrammingLanguage.CSHARP)).containsExactly(FrontendKind.NONE, FrontendKind.ANGULAR);
        assertThat(kinds.wireValues(ProgrammingLanguage.JAVA)).containsExactly("none", "angular");
    }

    @Test
    void theStaticFrontendIsNeverOfferedAndTheOtherKindsStillAre() {
        MockEnvironment environment = new MockEnvironment();
        for (String language : List.of("java", "csharp")) {
            for (String kind : List.of("angular", "typescript", "javascript", "static")) {
                environment.withProperty("app.toolchain." + language + ".frontend." + kind
                        + ".base-template-repository", "org/" + language + "-" + kind);
            }
        }
        DeployableFrontendKinds kinds = new DeployableFrontendKinds(language -> List.of(FrontendKind.values()),
                ToolchainProperties.from(environment), null);

        assertThat(kinds.wireValues(ProgrammingLanguage.JAVA))
                .containsExactly("none", "angular", "typescript", "javascript");
        assertThat(kinds.wireValues(ProgrammingLanguage.CSHARP))
                .containsExactly("none", "angular", "typescript", "javascript");
    }

    @Test
    void aKindWhosePinIsMissingIsNotAdvertisedForCsharp() {
        DeployableFrontendKinds withoutAnyPin = new DeployableFrontendKinds(csharpAngular(),
                ToolchainProperties.from(new MockEnvironment()), null);

        assertThat(withoutAnyPin.of(ProgrammingLanguage.CSHARP)).containsExactly(FrontendKind.NONE);
    }

    @Test
    void aTemplateBoundOnEveryCreatableTypeOffersTheKindForCsharpToo() {
        PracticalChallengeCatalog catalog = mock(PracticalChallengeCatalog.class);
        when(catalog.hasBoundFrontendTemplates(ProgrammingLanguage.CSHARP, FrontendKind.ANGULAR)).thenReturn(true);
        DeployableFrontendKinds kinds = new DeployableFrontendKinds(csharpAngular(), ToolchainProperties.none(),
                catalog);

        assertThat(kinds.of(ProgrammingLanguage.CSHARP)).containsExactly(FrontendKind.NONE, FrontendKind.ANGULAR);
        verify(catalog).hasBoundFrontendTemplates(ProgrammingLanguage.CSHARP, FrontendKind.ANGULAR);
    }

    @Test
    void aLanguageThatCannotRunAFrontendNeverBindsOne() {
        PracticalChallengeCatalog catalog = mock(PracticalChallengeCatalog.class);
        when(catalog.hasBoundFrontendTemplates(ProgrammingLanguage.JAVASCRIPT, FrontendKind.ANGULAR))
                .thenReturn(true);
        DeployableFrontendKinds kinds = new DeployableFrontendKinds(everyLanguageAngular(),
                ToolchainProperties.none(), catalog);

        assertThat(kinds.of(ProgrammingLanguage.JAVASCRIPT)).containsExactly(FrontendKind.NONE);
        assertThat(kinds.of(ProgrammingLanguage.JAVA)).containsExactly(FrontendKind.NONE);
        verify(catalog, never()).hasBoundFrontendTemplates(ProgrammingLanguage.JAVASCRIPT, FrontendKind.ANGULAR);
    }

    @Test
    void theStackStillDecidesWhichKindsExistAtAll() {
        DeployableFrontendKinds withoutTheStackReportingTheKind = new DeployableFrontendKinds(
                language -> List.of(FrontendKind.NONE),
                ToolchainProperties.from(new MockEnvironment()
                        .withProperty("app.toolchain.csharp.frontend.angular.base-template-repository",
                                "org/csharp-angular")), null);

        assertThat(withoutTheStackReportingTheKind.of(ProgrammingLanguage.CSHARP))
                .containsExactly(FrontendKind.NONE);
    }

    @Test
    void theShippedDefaultsAdvertiseTheCsharpFrontendWhoseTemplateShips() throws IOException {
        DeployableFrontendKinds kinds = new DeployableFrontendKinds(csharpAngular(),
                ToolchainProperties.from(shippedEnvironment()), null);

        assertThat(kinds.of(ProgrammingLanguage.CSHARP)).containsExactly(FrontendKind.NONE, FrontendKind.ANGULAR);
    }

    @Test
    void aDeploymentThatNamesAnotherCsharpTemplateKeepsAdvertisingTheKind() throws IOException {
        MockEnvironment environment = shippedEnvironment()
                .withProperty("app.toolchain.csharp.frontend.angular.base-template-repository",
                        "org/csharp-angular");
        DeployableFrontendKinds kinds = new DeployableFrontendKinds(csharpAngular(),
                ToolchainProperties.from(environment), null);

        assertThat(kinds.of(ProgrammingLanguage.CSHARP))
                .containsExactly(FrontendKind.NONE, FrontendKind.ANGULAR);
    }

    /**
     * Reads the shipped application.yml rather than duplicating its defaults in a mock, so a default
     * that points a C# frontend at a Java composite fails here instead of in production.
     */
    private static MockEnvironment shippedEnvironment() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        List<PropertySource<?>> sources = new YamlPropertySourceLoader()
                .load("shippedApplicationYml", new FileSystemResource("src/main/resources/application.yml"));
        for (PropertySource<?> source : sources) {
            environment.getPropertySources().addLast(source);
        }
        return environment;
    }
}