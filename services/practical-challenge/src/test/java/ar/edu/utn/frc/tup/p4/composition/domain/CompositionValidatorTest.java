package ar.edu.utn.frc.tup.p4.composition.domain;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class CompositionValidatorTest {

    private static String fixture(String name) {
        try (InputStream stream = CompositionValidatorTest.class.getResourceAsStream("/composition/" + name)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private static List<CompositionDiagnostic> validated(CompositionDocument document) {
        return CompositionValidator.validate(document, new CompositionLimits(6));
    }

    private static CompositionDocument document(String text) {
        return CompositionParser.parsePublic(text.getBytes(StandardCharsets.UTF_8)).document();
    }

    private static List<String> codes(String text) {
        return validated(document(text)).stream().map(CompositionDiagnostic::code).distinct()
                .toList();
    }

    private static String twoBackends() {
        return fixture("two-java-backends.json");
    }

    @Test
    void theApprovedFixturesAreValid() {
        assertThat(validated(document(twoBackends()))).isEmpty();
        assertThat(validated(document(fixture("java-angular-v1-isomorphic.json")))).isEmpty();
        assertThat(validated(document(fixture("java-csharp-angular.json")))).isEmpty();
    }

    @Test
    void aDuplicateOrReservedOrMalformedIdIsRefused() {
        assertThat(codes(twoBackends().replace("\"api-b\"", "\"api-a\""))).contains("COMPONENT_ID_CONFLICT");
        assertThat(codes(twoBackends().replace("\"api-b\"", "\"gateway\""))).contains("COMPONENT_ID_INVALID");
        assertThat(codes(twoBackends().replace("\"api-b\"", "\"Api_B\""))).contains("COMPONENT_ID_INVALID");
    }

    @Test
    void rootsMayNotBeEqualNestedTraversingAbsoluteOrReserved() {
        assertThat(codes(twoBackends().replace("components/api-b", "components/api-a"))).contains("COMPONENT_ROOT_INVALID");
        assertThat(codes(twoBackends().replace("\"components/api-b\"", "\"components/api-a/inner\"")))
                .contains("COMPONENT_ROOT_INVALID");
        assertThat(codes(twoBackends().replace("\"components/api-b\"", "\"../outside\""))).contains("COMPONENT_ROOT_INVALID");
        assertThat(codes(twoBackends().replace("\"components/api-b\"", "\"/etc\""))).contains("COMPONENT_ROOT_INVALID");
        assertThat(codes(twoBackends().replace("\"components/api-b\"", "\"components\\\\api-b\"")))
                .contains("COMPONENT_ROOT_INVALID");
        assertThat(codes(twoBackends().replace("\"components/api-b\"", "\"tests/api-b\""))).contains("COMPONENT_ROOT_INVALID");
        assertThat(codes(twoBackends().replace("\"components/api-b\"", "\".tpi/api-b\""))).contains("COMPONENT_ROOT_INVALID");
        assertThat(codes(twoBackends().replace("\"components/api-b\"", "\".git/api-b\""))).contains("COMPONENT_ROOT_INVALID");
    }

    @Test
    void onlyOneComponentMayOwnTheLegacyRoot() {
        assertThat(codes(twoBackends().replace("components/api-a", ".").replace("components/api-b", ".")))
                .contains("COMPONENT_ROOT_INVALID");
    }

    @Test
    void aTechnologyThatIsNotAComponentOrNotInTheCatalogIsRefused() {
        assertThat(codes(twoBackends().replaceFirst("\"technology_id\": \"java\"", "\"technology_id\": \"h2\"")))
                .contains("COMPONENT_TECHNOLOGY_UNKNOWN");
        assertThat(codes(twoBackends().replaceFirst("\"technology_id\": \"java\"", "\"technology_id\": \"cobol\"")))
                .contains("COMPONENT_TECHNOLOGY_UNKNOWN");
    }

    @Test
    void theRuntimeMustBeTheApprovedOneAndNeverAnImageOrCommand() {
        assertThat(codes(twoBackends().replaceFirst("\"runtime_ref\": \"java\"", "\"runtime_ref\": \"maven@sha256:abc\"")))
                .contains("COMPONENT_RUNTIME_NOT_APPROVED");
    }

    @Test
    void functionAndModeMustBeAPairTheTechnologySupports() {
        assertThat(codes(twoBackends().replaceFirst("\"mode\": \"HTTP_SERVICE\"", "\"mode\": \"BROWSER_DEV_SERVER\"")))
                .contains("COMPONENT_EXECUTION_INVALID");
        assertThat(codes(twoBackends().replaceFirst("\"function\": \"BACKEND\"", "\"function\": \"FRONTEND\"")))
                .contains("COMPONENT_EXECUTION_INVALID");
    }

    @Test
    void aDependencyMustTargetAnotherExistingComponentAndAnHttpApiNeedsAServiceAndAUniquePrefix() {
        String httpApi = "\"depends_on\": [{\"component_id\": \"api-b\", \"kind\": \"HTTP_API\", \"proxy_prefix\": \"/b\"}]";
        String withDependency = twoBackends().replaceFirst("\"depends_on\": \\[\\]", httpApi);

        assertThat(codes(withDependency)).isEmpty();
        assertThat(codes(withDependency.replace("\"api-b\", \"kind\"", "\"ghost\", \"kind\""))).contains("COMPONENT_DEPENDENCY_INVALID");
        assertThat(codes(withDependency.replace("\"api-b\", \"kind\"", "\"api-a\", \"kind\""))).contains("COMPONENT_DEPENDENCY_INVALID");
        assertThat(codes(withDependency.replace(", \"proxy_prefix\": \"/b\"", ""))).contains("COMPONENT_DEPENDENCY_INVALID");
        assertThat(codes(withDependency.replace("\"/b\"", "\"/../b\""))).contains("COMPONENT_DEPENDENCY_INVALID");
        assertThat(codes(withDependency.replace("HTTP_API", "START_AFTER"))).contains("COMPONENT_DEPENDENCY_INVALID");
    }

    @Test
    void aDependencyOnAConsoleComponentIsRefusedWhateverItsKindBecauseOnlyAServerCanBeAwaited() {
        String toOrders = "{\"component_id\": \"orders\", \"kind\": \"HTTP_API\", \"proxy_prefix\": \"/orders\"}";
        String httpApi = fixture("java-csharp-angular.json").replace(toOrders,
                toOrders + ", {\"component_id\": \"ledger\", \"kind\": \"HTTP_API\", \"proxy_prefix\": \"/ledger\"}");
        String startAfter = fixture("java-csharp-angular.json").replace(toOrders,
                toOrders + ", {\"component_id\": \"ledger\", \"kind\": \"START_AFTER\"}");

        assertThat(httpApi).contains("\"ledger\", \"kind\": \"HTTP_API\"");
        assertThat(startAfter).contains("\"ledger\", \"kind\": \"START_AFTER\"");
        assertThat(codes(httpApi)).contains("COMPONENT_DEPENDENCY_INVALID");
        assertThat(codes(startAfter)).containsExactly("COMPONENT_DEPENDENCY_INVALID");
    }

    @Test
    void aComponentMayAwaitAtMostEightOthersLikeTheDesktopStack() {
        List<CompositionDocument.Component> servers = new ArrayList<>();
        List<CompositionDocument.Dependency> dependencies = new ArrayList<>();
        for (int index = 0; index < 9; index++) {
            servers.add(server("svc-" + index, List.of()));
            dependencies.add(new CompositionDocument.Dependency("svc-" + index, DependencyKind.START_AFTER, null));
        }
        List<CompositionDocument.Component> nine = new ArrayList<>(servers);
        nine.add(server("hub", dependencies));
        List<CompositionDocument.Component> eight = new ArrayList<>(servers);
        eight.add(server("hub", dependencies.subList(0, 8)));
        CompositionLimits roomy = new CompositionLimits(16);

        assertThat(CompositionValidator.validate(new CompositionDocument(2, 1, eight), roomy)).isEmpty();
        assertThat(CompositionValidator.validate(new CompositionDocument(2, 1, nine), roomy))
                .extracting(CompositionDiagnostic::code).containsExactly("COMPONENT_DEPENDENCY_INVALID");
    }

    private static CompositionDocument.Component server(String id, List<CompositionDocument.Dependency> dependsOn) {
        return new CompositionDocument.Component(id, "java", "java", ExecutionFunction.BACKEND,
                ExecutionMode.HTTP_SERVICE, "components/" + id, List.of(new CompositionDocument.Task("run",
                        TaskKind.RUN), new CompositionDocument.Task("test", TaskKind.TEST)), dependsOn,
                List.of(new CompositionDocument.VisibleTest(id + "-visible", "test",
                        "components/" + id + "/src/test/java")), null, null);
    }

    @Test
    void dependencyCyclesAreRefused() {
        String toB = "\"depends_on\": [{\"component_id\": \"api-b\", \"kind\": \"START_AFTER\"}]";
        String toA = "\"depends_on\": [{\"component_id\": \"api-a\", \"kind\": \"START_AFTER\"}]";
        String cyclic = twoBackends().replaceFirst("\"depends_on\": \\[\\]", toB)
                .replaceFirst("\"depends_on\": \\[\\](?![\\s\\S]*\"depends_on\": \\[\\])", toA);

        assertThat(codes(cyclic)).contains("COMPONENT_DEPENDENCY_CYCLE");
        assertThat(codes(twoBackends().replaceFirst("\"depends_on\": \\[\\]", toB))).isEmpty();
    }

    @Test
    void tasksNeedUniqueIdsAndKindsAndATestMustRunThroughATestTaskInsideItsRoot() {
        assertThat(codes(twoBackends().replace("{\"id\": \"run\", \"kind\": \"RUN\"}", "{\"id\": \"run\", \"kind\": \"BUILD\"}")))
                .contains("COMPONENT_TASK_INVALID");
        assertThat(codes(twoBackends().replace("\"task\": \"test\"", "\"task\": \"build\""))).contains("COMPONENT_TEST_INVALID");
        assertThat(codes(twoBackends().replace("\"path\": \"components/api-a/src/test/java\"",
                "\"path\": \"components/api-b/src/test/java\""))).contains("COMPONENT_TEST_INVALID");
        assertThat(codes(twoBackends().replace("components/api-a/src/test/java", "tests/components/api-a/Hidden.java")))
                .contains("COMPONENT_TEST_INVALID");
    }

    private static String components(int count) {
        StringBuilder many = new StringBuilder("{\"composition_version\": 2, \"catalog_version\": 1, \"components\": [");
        for (int index = 0; index < count; index++) {
            many.append(index == 0 ? "" : ",").append("{\"id\": \"svc-").append(index)
                    .append("\", \"technology_id\": \"java\", \"runtime_ref\": \"java\", \"function\": \"BACKEND\", ")
                    .append("\"mode\": \"CONSOLE\", \"root\": \"c/").append(index)
                    .append("\", \"tasks\": [], \"depends_on\": [], \"tests\": []}");
        }
        return many.append("]}").toString();
    }

    @Test
    void atMostFourOfTheDeclaredComponentsCanBeSelected() {
        CompositionDocument five = document(components(5));
        List<String> ids = five.components().stream().map(CompositionDocument.Component::id).toList();
        CompositionLimits defaults = new CompositionLimits(6);

        assertThat(CompositionValidator.validate(five,
                new EvaluationDocument(2, ids.subList(0, 4), List.of()), defaults)).isEmpty();
        List<CompositionDiagnostic> over = CompositionValidator.validate(five,
                new EvaluationDocument(2, ids, List.of()), defaults);
        assertThat(over).extracting(CompositionDiagnostic::code).containsExactly("COMPONENT_SELECTION_LIMIT_EXCEEDED");
        assertThat(over.get(0).componentId()).isNull();
        assertThat(over.get(0).message()).contains("5").contains("4")
                .contains("app.composition.max-selected-components");
    }

    @Test
    void sixComponentsMayBeDeclaredWhenOnlyFourAreSelected() {
        CompositionDocument six = document(components(6));
        List<String> ids = six.components().stream().map(CompositionDocument.Component::id).toList();
        CompositionLimits defaults = new CompositionLimits(6);

        assertThat(CompositionValidator.validate(six, defaults)).isEmpty();
        assertThat(CompositionValidator.validate(six, new EvaluationDocument(2, ids.subList(0, 4), List.of()), defaults))
                .isEmpty();
    }

    @Test
    void theNumberOfComponentsIsAConfiguredBudgetNotAFixedPedagogicalCeiling() {
        CompositionDocument seven = document(components(7));

        assertThat(CompositionValidator.validate(seven, new CompositionLimits(8))).isEmpty();
        List<CompositionDiagnostic> over = CompositionValidator.validate(seven, new CompositionLimits(6));
        assertThat(over).extracting(CompositionDiagnostic::code).containsExactly("COMPOSITION_RESOURCE_BUDGET_EXCEEDED");
        assertThat(over.get(0).message()).contains("7").contains("6").contains("app.composition.max-components");
    }

    @Test
    void aBudgetOverrunDoesNotHideTheOtherProblemsOfTheSameDocument() {
        CompositionDocument broken = document(components(3).replace("svc-1", "svc-0"));

        assertThat(CompositionValidator.validate(broken, new CompositionLimits(2))).extracting(CompositionDiagnostic::code)
                .contains("COMPOSITION_RESOURCE_BUDGET_EXCEEDED", "COMPONENT_ID_CONFLICT");
    }

    @Test
    void aBudgetBelowOneIsAConfigurationErrorNotARuntimeSurprise() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new CompositionLimits(0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void everyProblemIsReportedNotJustTheFirst() {
        String broken = twoBackends().replace("\"api-b\"", "\"api-a\"").replaceFirst("\"runtime_ref\": \"java\"",
                "\"runtime_ref\": \"x\"");

        assertThat(codes(broken)).contains("COMPONENT_ID_CONFLICT", "COMPONENT_RUNTIME_NOT_APPROVED");
    }

    @Test
    void hiddenTestsMustReferenceDeclaredComponentsTasksAndTheirOwnPrivateDirectory() {
        CompositionDocument topology = document(twoBackends());
        String valid = fixture("two-java-backends.evaluation.json");

        assertThat(evaluation(topology, valid)).isEmpty();
        assertThat(evaluation(topology, valid.replace("\"component_id\": \"api-b\"", "\"component_id\": \"ghost\""))).containsExactly("COMPONENT_TEST_INVALID");
        assertThat(evaluation(topology, valid.replace("\"task\": \"test\"", "\"task\": \"nope\"")))
                .containsExactly("COMPONENT_TEST_INVALID");
        assertThat(evaluation(topology, valid.replace("tests/components/api-b/", "tests/components/api-a/")))
                .containsExactly("COMPONENT_TEST_INVALID");
        assertThat(evaluation(topology, valid.replace("tests/components/api-b/src", "tests/components/api-b/../x/src")))
                .containsExactly("COMPONENT_TEST_INVALID");
    }

    @Test
    void aHiddenPathCannotBeAssignedToTwoTestsAndAComponentCannotBeEvaluatedTwice() {
        CompositionDocument topology = document(twoBackends());
        String duplicatePath = "{\"id\": \"again\", \"task\": \"test\", \"path\": "
                + "\"tests/components/api-b/src/test/java/SecretOrdersTest.java\"}";
        String twoTests = fixture("two-java-backends.evaluation.json").replace("}]\n    }",
                "}, " + duplicatePath + "]\n    }");
        String twoEntries = fixture("two-java-backends.evaluation.json").replace("]\n}",
                ", {\"component_id\": \"api-b\", \"hidden_tests\": []}]\n}");

        assertThat(evaluation(topology, twoTests)).containsExactly("COMPONENT_TEST_INVALID");
        assertThat(evaluation(topology, twoEntries)).containsExactly("COMPONENT_ID_CONFLICT");
    }

    private static List<String> blockers(CompositionDocument topology, String evaluationText) {
        EvaluationDocument evaluation = evaluationText == null ? null
                : CompositionParser.parseEvaluation(evaluationText.getBytes(StandardCharsets.UTF_8)).document();
        return CompositionValidator.publicationBlockers(topology, evaluation).stream()
                .map(blocker -> blocker.code() + (blocker.componentId() == null ? "" : ":" + blocker.componentId()))
                .toList();
    }

    private static String selection(String selected) {
        return "{\"composition_version\": 2, \"selected_components\": " + selected + ", \"components\": []}";
    }

    @Test
    void theProfessorChoosesWhichComponentsAreGradedAndASupportComponentNeedsNoTest() {
        CompositionDocument topology = document(fixture("java-csharp-angular.json"));

        assertThat(validated(topology)).isEmpty();
        assertThat(blockers(topology, selection("[\"orders\", \"ledger\"]"))).isEmpty();
        assertThat(blockers(topology, selection("[\"orders\"]"))).isEmpty();
    }

    @Test
    void aCompositionVersionOneCannotExpressNeverPublishesWithAComponentAtTheRepositoryRoot() {
        CompositionDocument atRoot = document(fixture("java-csharp-angular.json").replace("components/orders", "."));

        assertThat(blockers(atRoot, selection("[\"orders\"]"))).containsExactly("COMPONENT_ROOT_INVALID:orders");
        assertThat(blockers(atRoot, null)).containsExactly("COMPONENT_ROOT_INVALID:orders");
        assertThat(blockers(document(fixture("java-angular-v1-isomorphic.json")), null)).isEmpty();
    }

    @Test
    void aRootDesktopWouldRejectAsAWorkdirIsNeverPublishedButStaysAValidDraft() {
        for (String root : List.of("components/my orders", "components/órders", "components/orders~1")) {
            CompositionDocument odd = document(fixture("java-csharp-angular.json").replace("components/orders", root));

            assertThat(validated(odd)).as(root).isEmpty();
            assertThat(blockers(odd, selection("[\"orders\"]"))).as(root).containsExactly("COMPONENT_ROOT_INVALID:orders");
            assertThat(blockers(odd, null)).as(root).containsExactly("COMPONENT_ROOT_INVALID:orders");
        }
        CompositionDocument dotted = document(fixture("java-csharp-angular.json")
                .replace("components/orders", "components/orders_v1.2-b"));
        assertThat(blockers(dotted, selection("[\"orders\"]"))).isEmpty();
    }

    @Test
    void aSourceRootMustBeTheRootTheTopologyDeclaresForItsComponent() {
        CompositionDocument topology = document(twoBackends());
        String valid = fixture("two-java-backends.evaluation.json");
        String declaring = "\"component_id\": \"api-b\", \"source_root\": ";

        assertThat(evaluation(topology, valid.replace("\"component_id\": \"api-b\"",
                declaring + "\"components/api-b\""))).isEmpty();
        assertThat(evaluation(topology, valid.replace("\"component_id\": \"api-b\"",
                declaring + "\"components/api-a\""))).containsExactly("EVALUATION_SOURCE_ROOT_MISMATCH");
        assertThat(evaluation(topology, valid.replace("\"component_id\": \"api-b\"",
                declaring + "\".\""))).containsExactly("EVALUATION_SOURCE_ROOT_MISMATCH");
    }

    @Test
    void onceOneEntryDeclaresASourceRootEverySelectedComponentMustDeclareIt() {
        CompositionDocument topology = document(twoBackends());
        String valid = fixture("two-java-backends.evaluation.json");
        String oneDeclares = valid.replace("\"component_id\": \"api-b\"",
                "\"component_id\": \"api-b\", \"source_root\": \"components/api-b\"");
        String bothDeclare = oneDeclares.replaceFirst("\"components\":\\s*\\[",
                "\"components\": [{\"component_id\": \"api-a\", \"source_root\": \"components/api-a\", "
                        + "\"hidden_tests\": []}, ");

        assertThat(blockers(topology, valid)).isEmpty();
        assertThat(blockers(topology, oneDeclares)).containsExactly("EVALUATION_SOURCE_ROOT_REQUIRED:api-a");
        assertThat(blockers(topology, bothDeclare)).isEmpty();
        assertThat(evaluation(topology, oneDeclares)).isEmpty();
    }

    private static List<String> warnings(CompositionDocument topology, String evaluationText) {
        EvaluationDocument evaluation = evaluationText == null ? null
                : CompositionParser.parseEvaluation(evaluationText.getBytes(StandardCharsets.UTF_8)).document();
        return CompositionValidator.publicationWarnings(topology, evaluation).stream()
                .map(warning -> warning.code() + ":" + warning.componentId()).toList();
    }

    private static List<String> warnings(CompositionDocument topology, String evaluationText,
            String... scoringComponents) {
        EvaluationDocument evaluation = evaluationText == null ? null
                : CompositionParser.parseEvaluation(evaluationText.getBytes(StandardCharsets.UTF_8)).document();
        return CompositionValidator.publicationWarnings(topology, evaluation, Set.of(scoringComponents)).stream()
                .map(warning -> warning.code() + ":" + warning.componentId()).toList();
    }

    @Test
    void aSelectedAngularComponentWithoutTestsIsWarnedAndBlockedBecauseNoRunnerGradesIt() {
        CompositionDocument topology = document(fixture("java-csharp-angular.json"));
        String emptyEntry = "{\"composition_version\": 2, \"selected_components\": [\"web\"], \"components\": [{"
                + "\"component_id\": \"web\", \"hidden_tests\": []}]}";

        assertThat(blockers(topology, selection("[\"web\"]"))).containsExactly("COMPONENT_NOT_GRADABLE:web");
        assertThat(warnings(topology, selection("[\"web\"]"))).containsExactly("COMPONENT_NOT_SCORED:web");
        assertThat(blockers(topology, emptyEntry)).containsExactly("COMPONENT_NOT_GRADABLE:web");
        assertThat(warnings(topology, emptyEntry)).containsExactly("COMPONENT_NOT_SCORED:web");
    }

    @Test
    void aSelectedComponentWithVisibleTestsOnlyGetsTheSameWarning() {
        CompositionDocument topology = document(twoBackends());
        String visibleOnly = selection("[\"api-a\"]");

        assertThat(topology.components().get(0).tests()).isNotEmpty();
        assertThat(blockers(topology, visibleOnly)).isEmpty();
        assertThat(warnings(topology, visibleOnly)).containsExactly("COMPONENT_NOT_SCORED:api-a");
    }

    @Test
    void withoutSuiteInformationADeclaredHiddenTestIsTakenAsScoring() {
        CompositionDocument topology = document(twoBackends());
        String onlyBWithHidden = fixture("two-java-backends.evaluation.json").replace("\"api-a\", ", "");

        assertThat(warnings(topology, onlyBWithHidden)).isEmpty();
    }

    @Test
    void aHiddenTestNoSuiteScoresKeepsTheWarning() {
        CompositionDocument topology = document(twoBackends());
        String onlyBWithHidden = fixture("two-java-backends.evaluation.json").replace("\"api-a\", ", "");

        assertThat(warnings(topology, onlyBWithHidden, "api-a")).containsExactly("COMPONENT_NOT_SCORED:api-b");
        assertThat(warnings(topology, onlyBWithHidden, "api-b")).isEmpty();
    }

    @Test
    void onlyTheSelectedComponentsSomeSuiteScoresAreNotWarned() {
        CompositionDocument topology = document(twoBackends());
        String bothThisTime = "{\"composition_version\": 2, \"selected_components\": [\"api-a\", \"api-b\"], "
                + "\"components\": [{\"component_id\": \"api-a\", \"hidden_tests\": [{\"id\": \"a1\", \"task\": "
                + "\"test\", \"path\": \"tests/components/api-a/A.java\"}]}, {\"component_id\": \"api-b\", "
                + "\"hidden_tests\": [{\"id\": \"b1\", \"task\": \"test\", \"path\": "
                + "\"tests/components/api-b/B.java\"}]}]}";

        assertThat(warnings(topology, bothThisTime, "api-b")).containsExactly("COMPONENT_NOT_SCORED:api-a");
        assertThat(warnings(topology, bothThisTime, "api-a", "api-b")).isEmpty();
    }

    @Test
    void withoutASelectionThereIsNothingToWarnAbout() {
        CompositionDocument topology = document(fixture("java-angular-v1-isomorphic.json"));

        assertThat(warnings(topology, null)).isEmpty();
        assertThat(warnings(topology, "{\"composition_version\": 2, \"components\": []}")).isEmpty();
    }

    @Test
    void aSelectedComponentWithoutTestsStillFollowsTheSourceRootRule() {
        CompositionDocument topology = document(twoBackends());
        String declared = "{\"composition_version\": 2, \"selected_components\": [\"api-a\", \"api-b\"], \"components\": [{"
                + "\"component_id\": \"api-b\", \"source_root\": \"components/api-b\", \"hidden_tests\": []}]}";

        assertThat(blockers(topology, declared)).containsExactly("EVALUATION_SOURCE_ROOT_REQUIRED:api-a");
    }

    @Test
    void aSelectionThatNamesNobodyOrEverybodyUnknownIsNeverReadAsTheWholeComposition() {
        CompositionDocument topology = document(fixture("java-csharp-angular.json"));

        assertThat(blockers(topology, selection("[]"))).containsExactly("EVALUATION_SELECTION_EMPTY");
        assertThat(evaluation(topology, selection("[\"ghost\"]"))).containsExactly("COMPONENT_SELECTION_INVALID");
        assertThat(evaluation(topology, selection("[\"orders\", \"orders\"]"))).containsExactly("COMPONENT_SELECTION_INVALID");
    }

    @Test
    void hiddenTestsOfAComponentTheProfessorDidNotSelectAreRefusedNotSilentlyDropped() {
        CompositionDocument topology = document(twoBackends());
        String valid = fixture("two-java-backends.evaluation.json");

        assertThat(evaluation(topology, valid.replace("[\"api-a\", \"api-b\"]", "[\"api-a\"]")))
                .containsExactly("EVALUATION_TESTS_ON_SUPPORT_COMPONENT");
    }

    @Test
    void withoutAnExplicitSelectionOnlyTheLegacyShapeKeepsItsVersionOneEvaluation() {
        CompositionDocument legacy = document(fixture("java-angular-v1-isomorphic.json"));
        CompositionDocument several = document(twoBackends());

        assertThat(blockers(legacy, null)).isEmpty();
        assertThat(blockers(legacy, "{\"composition_version\": 2, \"components\": []}")).isEmpty();
        assertThat(blockers(several, null)).containsExactly("EVALUATION_SELECTION_REQUIRED");
        assertThat(blockers(several, "{\"composition_version\": 2, \"components\": []}"))
                .containsExactly("EVALUATION_SELECTION_REQUIRED");
    }

    @Test
    void theJavaAngularLayoutOfVersionOneProjectsFaithfully() {
        V1Projection projection = V1Projection.of(document(fixture("java-angular-v1-isomorphic.json")));

        assertThat(projection.compatible()).isTrue();
        assertThat(projection.language()).isEqualTo(ProgrammingLanguage.JAVA);
        assertThat(projection.frontendKind()).isEqualTo(FrontendKind.ANGULAR);
        assertThat(projection.executionFunction()).isNull();
    }

    @Test
    void versionOneRunsJavaAsConsoleAndTestsSoAnHttpServiceIsNotItsMeaningEvenWhenTheShapeFits() {
        String http = fixture("java-angular-v1-isomorphic.json").replaceFirst("\"mode\": \"CONSOLE\"",
                "\"mode\": \"HTTP_SERVICE\"");
        String standaloneHttp = "{\"composition_version\": 2, \"catalog_version\": 1, \"components\": [{\"id\": \"app\", "
                + "\"technology_id\": \"java\", \"runtime_ref\": \"java\", \"function\": \"BACKEND\", "
                + "\"mode\": \"HTTP_SERVICE\", \"root\": \".\", \"tasks\": [], \"depends_on\": [], \"tests\": []}]}";

        assertThat(validated(document(http))).isEmpty();
        assertThat(V1Projection.of(document(http)).compatible()).isFalse();
        assertThat(V1Projection.of(document(standaloneHttp)).compatible()).isFalse();
        assertThat(V1Projection.of(document(standaloneHttp.replace("HTTP_SERVICE", "CONSOLE"))).language())
                .isEqualTo(ProgrammingLanguage.JAVA);
    }

    @Test
    void aFrontendThatCallsTheBackendOverHttpIsNotSomethingVersionOneStacksCarry() {
        String withApi = fixture("java-angular-v1-isomorphic.json").replace("\"depends_on\": []\n    },\n    {\n      \"id\": \"web\"",
                "\"depends_on\": []\n    },\n    {\n      \"id\": \"web\"").replaceFirst(
                "(\"id\": \"web\"[\\s\\S]*?)\"depends_on\": \\[\\]",
                "$1\"depends_on\": [{\"component_id\": \"api\", \"kind\": \"START_AFTER\"}]");

        assertThat(withApi).contains("START_AFTER");
        assertThat(V1Projection.of(document(withApi)).compatible()).isFalse();
    }

    @Test
    void standaloneJavaScriptBackendIsAConsoleProgramInVersionOneAndAnHttpServiceIsNot() {
        String backend = "{\"composition_version\": 2, \"catalog_version\": 1, \"components\": [{\"id\": \"app\", "
                + "\"technology_id\": \"javascript\", \"runtime_ref\": \"node\", \"function\": \"BACKEND\", "
                + "\"mode\": \"CONSOLE\", \"root\": \".\", \"tasks\": [], \"depends_on\": [], \"tests\": []}]}";

        assertThat(V1Projection.of(document(backend)).executionFunction()).isEqualTo(ExecutionFunction.BACKEND);
        assertThat(V1Projection.of(document(backend.replace("CONSOLE", "HTTP_SERVICE"))).compatible()).isFalse();
    }

    @Test
    void aCompositionVersionOneCannotExpressIsNeverTruncatedToAMainBackend() {
        for (String name : List.of("two-java-backends.json", "java-csharp-angular.json")) {
            V1Projection projection = V1Projection.of(document(fixture(name)));

            assertThat(projection.compatible()).as(name).isFalse();
            assertThat(projection.language()).isNull();
            assertThat(projection.frontendKind()).isNull();
            assertThat(projection.executionFunction()).isNull();
            assertThat(projection.reason()).isNotBlank();
        }
    }

    @Test
    void standaloneJavaScriptKeepsItsFunctionAndStandaloneCSharpIsAConsoleProgram() {
        String javascript = "{\"composition_version\": 2, \"catalog_version\": 1, \"components\": [{\"id\": \"app\", "
                + "\"technology_id\": \"javascript\", \"runtime_ref\": \"node\", \"function\": \"FRONTEND\", "
                + "\"mode\": \"BROWSER_DEV_SERVER\", \"root\": \".\", \"tasks\": [], \"depends_on\": [], \"tests\": []}]}";
        String csharp = "{\"composition_version\": 2, \"catalog_version\": 1, \"components\": [{\"id\": \"app\", "
                + "\"technology_id\": \"csharp\", \"runtime_ref\": \"dotnet\", \"function\": \"BACKEND\", "
                + "\"mode\": \"HTTP_SERVICE\", \"root\": \".\", \"tasks\": [], \"depends_on\": [], \"tests\": []}]}";

        V1Projection script = V1Projection.of(document(javascript));
        assertThat(script.compatible()).isTrue();
        assertThat(script.language()).isEqualTo(ProgrammingLanguage.JAVASCRIPT);
        assertThat(script.executionFunction()).isEqualTo(ExecutionFunction.FRONTEND);
        assertThat(V1Projection.of(document(csharp)).compatible()).isFalse();
        assertThat(V1Projection.of(document(csharp.replace("HTTP_SERVICE", "CONSOLE"))).language())
                .isEqualTo(ProgrammingLanguage.CSHARP);
    }

    @Test
    void theTopologyAStudentReceivesNeverContainsAHiddenReference() {
        String publicBytes = twoBackends();
        EvaluationDocument hidden = CompositionParser
                .parseEvaluation(fixture("two-java-backends.evaluation.json").getBytes(StandardCharsets.UTF_8)).document();
        String hiddenPath = hidden.components().get(0).hiddenTests().get(0).path();
        String hiddenId = hidden.components().get(0).hiddenTests().get(0).id();
        String canonical = new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(document(publicBytes)).toString();

        assertThat(canonical).doesNotContain(hiddenPath).doesNotContain(hiddenId).doesNotContain("hidden")
                .doesNotContain(EvaluationDocument.PATH).doesNotContain(EvaluationDocument.HIDDEN_ROOT);
        assertThat(publicBytes).doesNotContain(hiddenPath).doesNotContain(hiddenId);
    }

    private static List<String> evaluation(CompositionDocument topology, String text) {
        return CompositionValidator.validate(topology, CompositionParser
                .parseEvaluation(text.getBytes(StandardCharsets.UTF_8)).document(), new CompositionLimits(6))
                .stream().map(CompositionDiagnostic::code).toList();
    }
}
