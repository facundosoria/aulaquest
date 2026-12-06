package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse.Capability;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionValidationResponse;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingSuites;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class CompositionServicesTest {

    private static final CompositionLimits LIMITS = new CompositionLimits(6);

    private static CompositionCapabilityService capabilities(String unavailableTechnology) {
        return new CompositionCapabilityService(definition -> definition.id().equals(unavailableTechnology)
                ? Optional.of("not configured here") : Optional.empty(), LIMITS);
    }

    private static Capability find(CompositionCapabilitiesResponse response, String technology, String function,
            String mode) {
        return response.capabilities().stream().filter(item -> item.technologyId().equals(technology)
                && item.function().equals(function) && item.mode().equals(mode)).findFirst().orElseThrow();
    }

    private static CompositionValidationResponse validate(String composition, String evaluation) {
        return new CompositionValidationService(capabilities(null), LIMITS).validate(composition, evaluation);
    }

    private static CompositionValidationResponse validate(String composition, String evaluation, String grading) {
        CompositionValidationService service = new CompositionValidationService(capabilities(null), LIMITS);
        service.setScoringSuites(new GradingSuites());
        return service.validate(composition, evaluation, grading);
    }

    private static List<String> codes(CompositionValidationResponse response) {
        return response.diagnostics().stream().map(CompositionDiagnostic::code).distinct().toList();
    }

    private static String fixture(String name) {
        return CompositionParserTest.fixture(name);
    }

    private static String console(String name) {
        return fixture(name).replace("HTTP_SERVICE", "CONSOLE");
    }

    @Test
    void onlyModesTheRuntimeRunsAreAdvertisedAndNoHttpServiceWithoutADeclaredPort() {
        CompositionCapabilitiesResponse response = capabilities(null).capabilities();

        assertThat(find(response, "java", "BACKEND", "CONSOLE").available()).isTrue();
        assertThat(find(response, "javascript", "BACKEND", "CONSOLE").available()).isTrue();
        assertThat(find(response, "javascript", "FRONTEND", "BROWSER_DEV_SERVER").available()).isTrue();
        assertThat(find(response, "angular", "FRONTEND", "BROWSER_DEV_SERVER").available()).isTrue();
        assertThat(find(response, "csharp", "BACKEND", "CONSOLE").available()).isTrue();
        for (String technology : List.of("java", "csharp", "javascript")) {
            Capability http = find(response, technology, "BACKEND", "HTTP_SERVICE");
            assertThat(http.available()).as(technology).isFalse();
            assertThat(http.unavailableReason()).contains("declares http-port");
        }
        assertThat(response.capabilities()).extracting(Capability::technologyId).doesNotContain("h2", "sql-query");
    }

    @Test
    void anHttpServiceIsAdvertisedOnlyWhereTheToolchainOfItsTechnologyRunsOne() {
        CompositionCapabilitiesResponse response = new CompositionCapabilityService(definition -> definition.id()
                .equals("csharp") ? Optional.of("not configured here") : Optional.empty(), LIMITS,
                definition -> List.of("java", "csharp").contains(definition.id())).capabilities();

        assertThat(find(response, "java", "BACKEND", "HTTP_SERVICE").available()).isTrue();
        assertThat(find(response, "java", "BACKEND", "HTTP_SERVICE").unavailableReason()).isNull();
        assertThat(find(response, "javascript", "BACKEND", "HTTP_SERVICE").available()).isFalse();
        assertThat(find(response, "csharp", "BACKEND", "HTTP_SERVICE").unavailableReason())
                .isEqualTo("not configured here");
        assertThat(find(response, "java", "BACKEND", "CONSOLE").available()).isTrue();
    }

    @Test
    void aTechnologyThisDeploymentDoesNotConfigureIsUnavailableInEveryMode() {
        CompositionCapabilitiesResponse response = capabilities("csharp").capabilities();

        Capability console = find(response, "csharp", "BACKEND", "CONSOLE");
        assertThat(console.available()).isFalse();
        assertThat(console.unavailableReason()).isEqualTo("not configured here");
        assertThat(find(response, "java", "BACKEND", "CONSOLE").available()).isTrue();
    }

    @Test
    void theResponseCarriesTheDocumentVersionTheBudgetAndThatPublicationIsNotEnabled() {
        CompositionCapabilitiesResponse response = capabilities(null).capabilities();

        assertThat(response.documentVersion()).isEqualTo(2);
        assertThat(response.maxComponents()).isEqualTo(6);
        assertThat(response.publication()).isEqualTo("DISABLED_PENDING_SHARED_CONTRACT");
    }

    @Test
    void aDraftThatDeclaresAnHttpServiceIsInvalidForItsCapabilityNotForItsStructure() {
        CompositionValidationResponse response = validate(fixture("two-java-backends.json"), null);

        assertThat(response.status()).isEqualTo("INVALID");
        assertThat(response.publishable()).isFalse();
        assertThat(codes(response)).contains("COMPONENT_CAPABILITY_UNAVAILABLE");
        assertThat(response.compositionSha256()).hasSize(64);
    }

    @Test
    void aLegacyShapedCompositionWithoutAnySelectionIsPublishableAndProjectsToVersionOne() {
        CompositionValidationResponse response = validate(fixture("java-angular-v1-isomorphic.json"), null);

        assertThat(response.status()).isEqualTo("VALID");
        assertThat(response.publishable()).isTrue();
        assertThat(response.v1Projection().compatible()).isTrue();
        assertThat(response.v1Projection().language()).isEqualTo("JAVA");
        assertThat(response.v1Projection().frontendKind()).isEqualTo("ANGULAR");
    }

    @Test
    void severalComponentsNeedTheProfessorsSelectionBeforeTheyCanBePublished() {
        String topology = console("two-java-backends.json");

        CompositionValidationResponse without = validate(topology, null);
        assertThat(without.status()).isEqualTo("INVALID");
        assertThat(codes(without)).containsExactly("EVALUATION_SELECTION_REQUIRED");
        assertThat(without.v1Projection().compatible()).isFalse();

        CompositionValidationResponse selected = validate(topology, fixture("two-java-backends.evaluation.json"));
        assertThat(selected.status()).isEqualTo("VALID");
        assertThat(selected.publishable()).isTrue();
        assertThat(selected.evaluationSha256()).hasSize(64);
    }

    @Test
    void aSelectedComponentWithoutTestsIsPublishableWithAWarningThatItDoesNotScore() {
        String selection = "{\"composition_version\": 2, \"selected_components\": [\"api-a\", \"api-b\"], "
                + "\"components\": []}";

        CompositionValidationResponse response = validate(console("two-java-backends.json"), selection);

        assertThat(response.status()).isEqualTo("VALID");
        assertThat(response.publishable()).isTrue();
        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.warnings()).extracting(item -> item.code()).containsOnly("COMPONENT_NOT_SCORED");
        assertThat(response.warnings()).extracting(item -> item.componentId()).containsExactly("api-a", "api-b");
    }

    @Test
    void aSelectionOverTheConfiguredLimitIsNotPublishable() {
        CompositionLimits one = new CompositionLimits(6, 1, 1);

        CompositionValidationResponse response = new CompositionValidationService(capabilities(null), one)
                .validate(console("two-java-backends.json"), fixture("two-java-backends.evaluation.json"));

        assertThat(response.status()).isEqualTo("INVALID");
        assertThat(response.publishable()).isFalse();
        assertThat(codes(response)).containsExactly("COMPONENT_SELECTION_LIMIT_EXCEEDED");
    }

    @Test
    void theNumberOfHttpServicesComesFromTheConfiguredLimits() {
        var topology = CompositionParser.parsePublic(
                fixture("two-java-backends.json").getBytes(java.nio.charset.StandardCharsets.UTF_8)).document();

        assertThat(new CompositionCapabilityService(definition -> Optional.empty(), LIMITS).stackProblems(topology))
                .extracting(CompositionDiagnostic::code).containsOnly("STACK_MULTI_SERVICE_UNAVAILABLE");
        assertThat(new CompositionCapabilityService(definition -> Optional.empty(), new CompositionLimits(6, 2, 4))
                .stackProblems(topology)).isEmpty();
    }

    @Test
    void aFullyTestedCompositionHasNoWarnings() {
        String evaluation = fixture("two-java-backends.evaluation.json").replace("\"api-a\", ", "");

        CompositionValidationResponse response = validate(console("two-java-backends.json"), evaluation);

        assertThat(response.status()).isEqualTo("VALID");
        assertThat(response.publishable()).isTrue();
        assertThat(response.warnings()).isEmpty();
    }

    @Test
    void aHiddenTestNoSuiteScoresIsStillWarnedAndTheChallengeStaysPublishable() {
        String evaluation = fixture("two-java-backends.evaluation.json").replace("\"api-a\", ", "");
        String withoutSuites = "schemaVersion: 1\nprofile: java21-junit\nsuites: []\n";

        CompositionValidationResponse response = validate(console("two-java-backends.json"), evaluation,
                withoutSuites);

        assertThat(response.status()).isEqualTo("VALID");
        assertThat(response.publishable()).isTrue();
        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.warnings()).extracting(item -> item.code() + ":" + item.componentId())
                .containsExactly("COMPONENT_NOT_SCORED:api-b");
    }

    @Test
    void aSuiteThatResolvesToTheComponentSilencesTheWarning() {
        String evaluation = fixture("two-java-backends.evaluation.json").replace("\"api-a\", ", "");
        String withSuite = "schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: students\n    points: 100\n";

        CompositionValidationResponse response = validate(console("two-java-backends.json"), evaluation, withSuite);

        assertThat(response.status()).isEqualTo("VALID");
        assertThat(response.publishable()).isTrue();
        assertThat(response.warnings()).isEmpty();
    }

    @Test
    void aSuiteThatResolvesToAnotherComponentDoesNotMakeTheDeclaredTestsScore() {
        String evaluation = fixture("two-java-backends.evaluation.json");
        String onTheFirst = "schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: students\n    points: 100\n"
                + "suite_to_component:\n  students: api-a\n";

        CompositionValidationResponse response = validate(console("two-java-backends.json"), evaluation, onTheFirst);

        assertThat(response.publishable()).isTrue();
        assertThat(response.warnings()).extracting(item -> item.code() + ":" + item.componentId())
                .containsExactly("COMPONENT_NOT_SCORED:api-b");
    }

    @Test
    void aBrokenFileIsReportedAsDiagnosticsWithoutProjectionOrEchoingItsContent() {
        CompositionValidationResponse response = validate("{\"composition_version\": 2, \"SECRET\": 1}", null);

        assertThat(response.status()).isEqualTo("INVALID");
        assertThat(codes(response)).containsExactly("COMPOSITION_DOCUMENT_INVALID");
        assertThat(response.v1Projection()).isNull();
        assertThat(response.diagnostics().toString()).doesNotContain("SECRET");
        assertThat(validate(null, null).status()).isEqualTo("INVALID");
    }

    @Test
    void aBrokenEvaluationFileIsReportedAndNeverEchoesHiddenContent() {
        CompositionValidationResponse response = validate(console("two-java-backends.json"),
                "{\"composition_version\": 2, \"components\": [], \"HIDDEN-LEAK\": 1}");

        assertThat(response.status()).isEqualTo("INVALID");
        assertThat(response.diagnostics().toString()).doesNotContain("HIDDEN-LEAK");
    }

    @Test
    void theAnswerNeverRepeatsAHiddenPathOrTestId() {
        String evaluation = fixture("two-java-backends.evaluation.json");
        CompositionValidationResponse response = validate(console("two-java-backends.json"), evaluation);
        String wrong = evaluation.replace("tests/components/api-b/", "tests/components/api-a/");
        CompositionValidationResponse refused = validate(console("two-java-backends.json"), wrong);

        for (CompositionValidationResponse answer : List.of(response, refused)) {
            assertThat(answer.toString()).doesNotContain("SecretOrdersTest").doesNotContain("api-b-secret-orders");
        }
        assertThat(codes(refused)).contains("COMPONENT_TEST_INVALID");
    }

    @Test
    void theBudgetComesFromConfigurationAndIsReportedWithItsReason() {
        CompositionValidationService small = new CompositionValidationService(capabilities(null),
                new CompositionLimits(1));

        CompositionValidationResponse response = small.validate(console("two-java-backends.json"), null);

        assertThat(codes(response)).contains("COMPOSITION_RESOURCE_BUDGET_EXCEEDED");
    }
}
