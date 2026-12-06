package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.Chosen;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldIntent;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldProposal;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/** Proposing the files of a new component without ever touching Git or an existing file. */
class ComponentScaffoldPlannerTest {

    private static final String SHA = "adf8a365d58dfd577eb287cebcd34d536cfd3e3f";
    private static final TemplateSource ANGULAR = TemplateSource.of("Org/base-template-java-angular", SHA, "frontend/");
    private static final TemplateSource JAVA = TemplateSource.of("Org/base-template", SHA, "");
    private static final TemplateSource SPRING = TemplateSource.of("Org/spring-boot-template", SHA, "");
    private static final Chosen FRONTEND = new Chosen("node", ExecutionMode.BROWSER_DEV_SERVER);
    private static final Chosen BACKEND = new Chosen("java", ExecutionMode.CONSOLE);
    private static final Set<String> DRAFT_PATHS = Set.of(".tpi/composition.json", "pom.xml", "src/main/java/Main.java",
            "frontend/package.json");

    private static String draft() {
        return CompositionParserTest.fixture("java-angular-v1-isomorphic.json");
    }

    private static ComponentScaffoldPlanner planner(int maxComponents) {
        return new ComponentScaffoldPlanner(new CompositionLimits(maxComponents));
    }

    private static Supplier<List<WorkspaceFile>> files(WorkspaceFile... files) {
        return () -> List.of(files);
    }

    private static Supplier<List<WorkspaceFile>> neverRead() {
        return () -> {
            throw new AssertionError("the template must not be read");
        };
    }

    private static final Supplier<List<WorkspaceFile>> ANGULAR_FILES = files(
            new WorkspaceFile("frontend/package.json", "{}"),
            new WorkspaceFile("frontend/src/app/app.component.ts", "export class A {}"),
            new WorkspaceFile("pom.xml", "<project/>"),
            new WorkspaceFile("tests/grading.yml", "hidden"),
            new WorkspaceFile("grading.yml", "hidden"));

    private static ScaffoldProposal plan(ScaffoldIntent intent, String composition, Set<String> paths,
            Chosen chosen, TemplateSource source, Supplier<List<WorkspaceFile>> template, List<String> required) {
        return planner(6).plan(intent, composition, paths, chosen, source, template, required);
    }

    private static List<String> codes(ScaffoldProposal proposal) {
        return proposal.diagnostics().stream().map(ScaffoldDiagnostic::code).toList();
    }

    @Test
    void aFrontendIsProposedUnderItsRootWithOnlyPublicFilesAndTheUpdatedComposition() {
        ScaffoldProposal proposal = plan(new ScaffoldIntent("angular", ExecutionFunction.FRONTEND, "web-2",
                "components/web-2"), draft(), DRAFT_PATHS, FRONTEND, ANGULAR, ANGULAR_FILES,
                List.of("package.json"));

        assertThat(proposal.proposed()).isTrue();
        assertThat(proposal.files()).extracting(WorkspaceFile::path).containsExactly(".tpi/composition.json",
                "tests/composition-evaluation.json", "components/web-2/package.json",
                "components/web-2/src/app/app.component.ts");
        CompositionDocument updated = CompositionParser.parsePublic(proposal.files().get(0).content()
                .getBytes(StandardCharsets.UTF_8)).document();
        assertThat(updated.components()).extracting(CompositionDocument.Component::id)
                .containsExactly("api", "web", "web-2");
        CompositionDocument.Component added = updated.components().get(2);
        assertThat(added.root()).isEqualTo("components/web-2");
        assertThat(added.mode()).isEqualTo(ExecutionMode.BROWSER_DEV_SERVER);
        assertThat(added.runtimeRef()).isEqualTo("node");
        assertThat(added.tests()).isEmpty();
        assertThat(proposal.files().get(0).content()).contains("\"api\"").contains("\"technology_id\"");
    }

    @Test
    void aBackendMayRepeatAnExistingLanguageAndFunction() {
        ScaffoldProposal proposal = plan(new ScaffoldIntent("java", ExecutionFunction.BACKEND, "api-2",
                "components/api-2"), draft(), DRAFT_PATHS, BACKEND, JAVA,
                files(new WorkspaceFile("pom.xml", "<project/>")), List.of("pom.xml"));

        assertThat(proposal.proposed()).isTrue();
        assertThat(proposal.files()).extracting(WorkspaceFile::path)
                .contains("components/api-2/pom.xml");
    }

    @Test
    void aDestinationThatAlreadyExistsIsNeverOverwritten() {
        ScaffoldProposal proposal = plan(new ScaffoldIntent("java", ExecutionFunction.BACKEND, "api-2", "."),
                draft().replace("\"api\"", "\"api-x\"").replace("\"root\": \".\"", "\"root\": \"legacy\""),
                DRAFT_PATHS, BACKEND, JAVA, files(new WorkspaceFile("pom.xml", "<project/>")), List.of("pom.xml"));

        assertThat(proposal.proposed()).isFalse();
        assertThat(codes(proposal)).contains("PATH_EXISTS");
        assertThat(proposal.files()).isEmpty();
    }

    @Test
    void aRootThatAlreadyHoldsDraftFilesOrNestsAnotherRootIsAConflict() {
        ScaffoldProposal occupied = plan(new ScaffoldIntent("angular", ExecutionFunction.FRONTEND, "web-2",
                "frontend/extra"), draft(), DRAFT_PATHS, FRONTEND, ANGULAR, neverRead(), List.of());
        ScaffoldProposal folder = plan(new ScaffoldIntent("angular", ExecutionFunction.FRONTEND, "web-3", "src"),
                draft(), DRAFT_PATHS, FRONTEND, ANGULAR, neverRead(), List.of());

        assertThat(codes(occupied)).containsExactly("ROOT_PATH_CONFLICT");
        assertThat(occupied.diagnostics().get(0).field()).isEqualTo("root_path");
        assertThat(occupied.diagnostics().get(0).repairable()).isTrue();
        assertThat(codes(folder)).containsExactly("ROOT_PATH_CONFLICT");
    }

    @Test
    void anExistingComponentIdIsAConflict() {
        ScaffoldProposal proposal = plan(new ScaffoldIntent("angular", ExecutionFunction.FRONTEND, "web",
                "components/web-2"), draft(), DRAFT_PATHS, FRONTEND, ANGULAR, neverRead(), List.of());

        assertThat(codes(proposal)).containsExactly("COMPONENT_ID_CONFLICT");
        assertThat(proposal.diagnostics().get(0).field()).isEqualTo("name");
    }

    @Test
    void traversalAbsoluteAndReservedRootsAreRejectedBeforeAnyRead() {
        for (String root : List.of("../outside", "/abs", "a/../b", "tests/x", ".tpi/x", "a\\b", "", "a//b")) {
            ScaffoldProposal proposal = plan(new ScaffoldIntent("angular", ExecutionFunction.FRONTEND, "web-9",
                    root), draft(), DRAFT_PATHS, FRONTEND, ANGULAR, neverRead(), List.of());

            assertThat(proposal.proposed()).as(root).isFalse();
            assertThat(proposal.files()).as(root).isEmpty();
            assertThat(codes(proposal)).as(root).isNotEmpty();
        }
    }

    @Test
    void anUnavailableSourceIsReportedWithItsCodeAndNothingIsRead() {
        ScaffoldProposal proposal = plan(new ScaffoldIntent("java", ExecutionFunction.BACKEND, "svc",
                "components/svc"), draft(), DRAFT_PATHS, BACKEND,
                TemplateSource.unavailable("TEMPLATE_PIN_MISSING", "Org/x is not pinned"), neverRead(), List.of());

        assertThat(proposal.proposed()).isFalse();
        assertThat(codes(proposal)).containsExactly("TEMPLATE_PIN_MISSING");
        assertThat(proposal.diagnostics().get(0).repairable()).isFalse();
        assertThat(proposal.diagnostics().get(0).field()).isEqualTo("technology_id");
    }

    @Test
    void aTemplateMissingItsRequiredFilesIsNotScaffolded() {
        ScaffoldProposal proposal = plan(new ScaffoldIntent("angular", ExecutionFunction.FRONTEND, "web-2",
                "components/web-2"), draft(), DRAFT_PATHS, FRONTEND, ANGULAR, ANGULAR_FILES,
                List.of("package.json", "angular.json", "src/main.ts"));

        assertThat(codes(proposal)).containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
        assertThat(proposal.diagnostics().get(0).message()).contains("angular.json").contains("src/main.ts")
                .doesNotContain("package.json");
        assertThat(proposal.files()).isEmpty();
    }

    @Test
    void aDraftWithoutAnyCompositionIsALegacyProjectThatIsNotAdoptedSilently() {
        ScaffoldProposal absent = plan(new ScaffoldIntent("angular", ExecutionFunction.FRONTEND, "web-2",
                "components/web-2"), null, DRAFT_PATHS, FRONTEND, ANGULAR, neverRead(), List.of());
        ScaffoldProposal invalid = plan(new ScaffoldIntent("angular", ExecutionFunction.FRONTEND, "web-2",
                "components/web-2"), "{\"composition_version\": 2, \"mystery\": true}", DRAFT_PATHS, FRONTEND,
                ANGULAR, neverRead(), List.of());

        assertThat(codes(absent)).containsExactly("COMPOSITION_ABSENT_LEGACY");
        assertThat(codes(invalid)).containsExactly("COMPOSITION_DOCUMENT_INVALID");
        assertThat(invalid.diagnostics().get(0).message()).doesNotContain("mystery");
        assertThat(invalid.diagnostics().get(0).repairable()).isTrue();
    }

    @Test
    void theResourceBudgetIsConfigurableAndNotAPedagogicalCap() {
        ScaffoldIntent intent = new ScaffoldIntent("angular", ExecutionFunction.FRONTEND, "web-2", "components/web-2");

        ScaffoldProposal tight = planner(2).plan(intent, draft(), DRAFT_PATHS, FRONTEND, ANGULAR, ANGULAR_FILES,
                List.of());
        ScaffoldProposal roomy = planner(3).plan(intent, draft(), DRAFT_PATHS, FRONTEND, ANGULAR, ANGULAR_FILES,
                List.of());

        assertThat(codes(tight)).containsExactly("COMPOSITION_RESOURCE_BUDGET_EXCEEDED");
        assertThat(roomy.proposed()).isTrue();
    }

    @Test
    void theSameInputAlwaysYieldsTheSameProposal() {
        ScaffoldIntent intent = new ScaffoldIntent("angular", ExecutionFunction.FRONTEND, "web-2", "components/web-2");

        ScaffoldProposal first = plan(intent, draft(), DRAFT_PATHS, FRONTEND, ANGULAR, ANGULAR_FILES, List.of());
        ScaffoldProposal second = plan(intent, draft(), DRAFT_PATHS, FRONTEND, ANGULAR, ANGULAR_FILES, List.of());

        assertThat(first).isEqualTo(second);
    }

    @Test
    void aProblemAlreadyInTheDraftDoesNotBlockAddingAnUnrelatedComponent() {
        String broken = draft().replace("\"tests\": [{\"id\": \"api-visible\", \"task\": \"test\","
                + " \"path\": \"src/test/java\"}]", "\"tests\": [{\"id\": \"api-visible\", \"task\": \"ghost\","
                + " \"path\": \"src/test/java\"}]");
        assertThat(broken).isNotEqualTo(draft());

        ScaffoldProposal proposal = plan(new ScaffoldIntent("angular", ExecutionFunction.FRONTEND, "web-2",
                "components/web-2"), broken, DRAFT_PATHS, FRONTEND, ANGULAR, ANGULAR_FILES, List.of());

        assertThat(proposal.proposed()).isTrue();
    }

    private static String draftWithAnHttpBackend() {
        return draft().replace("\"CONSOLE\"", "\"HTTP_SERVICE\"");
    }

    private static ScaffoldProposal withPolicy(String composition, String name, Chosen chosen,
            Supplier<List<WorkspaceFile>> template) {
        return planner(6).plan(new ComponentScaffoldPlanner.PlanContext(
                new ScaffoldIntent("java", ExecutionFunction.BACKEND, name, "components/" + name), composition,
                DRAFT_PATHS, chosen, JAVA, template, List.of("pom.xml"), new ComponentStackPolicy(null)::problems, null, null, null));
    }

    private static final Chosen HTTP_BACKEND = new Chosen("java", ExecutionMode.HTTP_SERVICE);

    @Test
    void aSecondHttpBackendWithoutAStackIsRefusedWhenItIsAdded() {
        ScaffoldProposal proposal = withPolicy(draftWithAnHttpBackend(), "orders", HTTP_BACKEND, neverRead());

        assertThat(proposal.proposed()).isFalse();
        assertThat(proposal.files()).isEmpty();
        assertThat(codes(proposal)).containsOnly("STACK_MULTI_SERVICE_UNAVAILABLE");
        assertThat(proposal.diagnostics()).extracting(ScaffoldDiagnostic::componentId)
                .containsExactly("api", "orders");
        assertThat(proposal.diagnostics()).extracting(ScaffoldDiagnostic::field).containsOnly("technology_id");
        assertThat(proposal.diagnostics()).extracting(ScaffoldDiagnostic::repairable).containsOnly(true);
    }

    @Test
    void aConsoleBackendWithoutAStackIsStillAcceptedNextToAnHttpBackend() {
        ScaffoldProposal proposal = withPolicy(draftWithAnHttpBackend(), "batch", BACKEND,
                files(new WorkspaceFile("pom.xml", "<project/>")));

        assertThat(proposal.proposed()).isTrue();
        assertThat(proposal.diagnostics()).isEmpty();
        assertThat(parse(proposal).components().get(2).mode()).isEqualTo(ExecutionMode.CONSOLE);
    }

    @Test
    void theFirstHttpBackendWithoutAStackIsStillAccepted() {
        ScaffoldProposal proposal = withPolicy(draft(), "orders", HTTP_BACKEND,
                files(new WorkspaceFile("pom.xml", "<project/>")));

        assertThat(proposal.proposed()).isTrue();
        assertThat(parse(proposal).components().get(2).mode()).isEqualTo(ExecutionMode.HTTP_SERVICE);
    }

    @Test
    void aDraftAlreadyOverTheServiceLimitOnlyBlocksAnotherService() {
        String twoServices = withPolicyDraftOfTwoServices();

        ScaffoldProposal unrelated = withPolicy(twoServices, "batch", BACKEND,
                files(new WorkspaceFile("pom.xml", "<project/>")));
        ScaffoldProposal third = withPolicy(twoServices, "orders", HTTP_BACKEND, neverRead());

        assertThat(unrelated.proposed()).isTrue();
        assertThat(third.proposed()).isFalse();
        assertThat(codes(third)).containsExactly("STACK_MULTI_SERVICE_UNAVAILABLE");
        assertThat(third.diagnostics().get(0).componentId()).isEqualTo("orders");
    }

    private static String withPolicyDraftOfTwoServices() {
        return draftWithAnHttpBackend().replace("\"components\": [", "\"components\": [{\"id\": \"billing\","
                + " \"technology_id\": \"java\", \"runtime_ref\": \"java\", \"function\": \"BACKEND\","
                + " \"mode\": \"HTTP_SERVICE\", \"root\": \"components/billing\","
                + " \"tasks\": [{\"id\": \"run\", \"kind\": \"RUN\"}], \"depends_on\": [], \"tests\": []},");
    }

    private static CompositionDocument parse(ScaffoldProposal proposal) {
        return CompositionParser.parsePublic(proposal.files().get(0).content().getBytes(StandardCharsets.UTF_8))
                .document();
    }

    private static ScaffoldIntent stacked(String root) {
        return new ScaffoldIntent("java", ExecutionFunction.BACKEND, "orders", root, false, "spring-boot");
    }

    /** Plans a stacked component, with the stack check the service layer would supply. */
    private static ScaffoldProposal stackedPlan(ScaffoldIntent intent, TemplateSource source,
            Supplier<List<WorkspaceFile>> templateFiles, List<String> requiredFiles,
            Function<CompositionDocument, List<CompositionDiagnostic>> stackCheck) {
        return planner(6).plan(new ComponentScaffoldPlanner.PlanContext(intent, draft(), DRAFT_PATHS, HTTP_BACKEND,
                source, templateFiles, requiredFiles, stackCheck, null, null, null));
    }

    @Test
    void aChosenStackIsWrittenOnTheNewComponentWhichRunsAsAnHttpServiceAtItsFolder() {
        ScaffoldProposal proposal = stackedPlan(stacked("orders"), JAVA,
                files(new WorkspaceFile("pom.xml", "<project/>")), List.of("pom.xml"), document -> List.of());

        assertThat(proposal.proposed()).isTrue();
        CompositionDocument.Component added = parse(proposal).components().get(2);
        assertThat(added.id()).isEqualTo("orders");
        assertThat(added.stackId()).isEqualTo("spring-boot");
        assertThat(added.mode()).isEqualTo(ExecutionMode.HTTP_SERVICE);
        assertThat(added.root()).isEqualTo("components/orders");
        assertThat(proposal.files()).extracting(WorkspaceFile::path)
                .containsExactly(".tpi/composition.json", "tests/composition-evaluation.json",
                        "components/orders/pom.xml");
        assertThat(proposal.files().get(0).content()).contains("\"stack_id\" : \"spring-boot\"");
    }

    @Test
    void withoutAStackIdTheNewComponentNamesNoStackAndKeepsItsChosenMode() {
        ScaffoldProposal proposal = planner(6).plan(new ComponentScaffoldPlanner.PlanContext(
                new ScaffoldIntent("java", ExecutionFunction.BACKEND, "api-2", "components/api-2"), draft(),
                DRAFT_PATHS, BACKEND, JAVA, files(new WorkspaceFile("pom.xml", "<project/>")), List.of("pom.xml"),
                document -> List.of(), null, null, "java"));

        CompositionDocument.Component added = parse(proposal).components().get(2);
        assertThat(added.stackId()).isNull();
        assertThat(added.mode()).isEqualTo(ExecutionMode.CONSOLE);
        assertThat(added.root()).isEqualTo("components/api-2");
        assertThat(proposal.files().get(0).content()).doesNotContain("stack_id");
    }

    @Test
    void theProblemsTheStackCheckReportsRefuseTheProposalBeforeTheTemplateIsRead() {
        ScaffoldProposal proposal = stackedPlan(stacked("components/orders"), JAVA, neverRead(), List.of(),
                document -> document.components().stream()
                        .anyMatch(component -> "orders".equals(component.id()))
                                ? List.of(new CompositionDiagnostic("STACK_UNAVAILABLE", "orders",
                                        "the stack spring-boot is not enabled here"))
                                : List.of());

        assertThat(proposal.proposed()).isFalse();
        assertThat(codes(proposal)).containsExactly("STACK_UNAVAILABLE");
        assertThat(proposal.diagnostics().get(0).repairable()).isFalse();
        assertThat(proposal.diagnostics().get(0).field()).isEqualTo("stack_id");
        assertThat(proposal.files()).isEmpty();
    }

    @Test
    void theOtherStackProblemsStayRepairableByTheAuthor() {
        ScaffoldProposal proposal = stackedPlan(stacked("components/orders"), JAVA, neverRead(), List.of(),
                document -> document.components().stream()
                        .anyMatch(component -> "orders".equals(component.id()))
                                ? List.of(new CompositionDiagnostic("STACK_MULTI_SERVICE_UNAVAILABLE", "orders",
                                        "more than one HTTP service"),
                                        new CompositionDiagnostic("STACK_ID_UNKNOWN", "orders", "unknown"))
                                : List.of());

        assertThat(proposal.proposed()).isFalse();
        assertThat(codes(proposal)).containsExactly("STACK_MULTI_SERVICE_UNAVAILABLE", "STACK_ID_UNKNOWN");
        assertThat(proposal.diagnostics()).allSatisfy(item -> assertThat(item.repairable()).isTrue());
    }

    @Test
    void aStackProblemTheDraftAlreadyHadDoesNotBlockTheNewComponent() {
        CompositionDiagnostic already = new CompositionDiagnostic("STACK_ID_UNKNOWN", "legacy-api",
                "stack_id is not a stack of the stack contract");

        ScaffoldProposal proposal = stackedPlan(stacked("components/orders"), JAVA,
                files(new WorkspaceFile("pom.xml", "<project/>")), List.of("pom.xml"),
                document -> List.of(already));

        assertThat(proposal.proposed()).isTrue();
    }

    @Test
    void aMalformedStackIdIsRefusedUnderTheStackField() {
        ScaffoldProposal proposal = stackedPlan(
                new ScaffoldIntent("java", ExecutionFunction.BACKEND, "orders", "orders", false, "Not A Stack"),
                JAVA, neverRead(), List.of(), document -> List.of());

        assertThat(proposal.proposed()).isFalse();
        assertThat(codes(proposal)).containsExactly("STACK_ID_INVALID");
        assertThat(proposal.diagnostics().get(0).field()).isEqualTo("stack_id");
    }

    @Test
    void anUnpinnedStackTemplateIsReportedUnderTheStackField() {
        ScaffoldProposal proposal = stackedPlan(stacked("components/orders"),
                TemplateSource.unavailable("TEMPLATE_PIN_MISSING", "Org/spring is not pinned"), neverRead(),
                List.of(), document -> List.of());

        assertThat(proposal.proposed()).isFalse();
        assertThat(codes(proposal)).containsExactly("TEMPLATE_PIN_MISSING");
        assertThat(proposal.diagnostics().get(0).field()).isEqualTo("stack_id");
    }

    @Test
    void aStackTemplateThatDoesNotFitIsReportedUnderTheStackField() {
        ScaffoldProposal proposal = stackedPlan(stacked("components/orders"), SPRING,
                files(new WorkspaceFile("pom.xml", "<project/>")), List.of("pom.xml", "mvnw"),
                document -> List.of());

        assertThat(proposal.proposed()).isFalse();
        assertThat(codes(proposal)).containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
        assertThat(proposal.diagnostics().get(0).field()).isEqualTo("stack_id");
        assertThat(proposal.diagnostics().get(0).message()).contains("mvnw");
        assertThat(proposal.files()).isEmpty();
    }

    @Test
    void aStackTemplateWithoutPublicFilesIsRefusedInsteadOfProposingOnlyTheComposition() {
        ScaffoldProposal proposal = stackedPlan(stacked("components/orders"), SPRING,
                files(new WorkspaceFile("tests/Hidden.java", "class Hidden {}")), List.of(),
                document -> List.of());

        assertThat(proposal.proposed()).isFalse();
        assertThat(codes(proposal)).containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
        assertThat(proposal.diagnostics().get(0).field()).isEqualTo("stack_id");
        assertThat(proposal.diagnostics().get(0).message()).contains("no public files");
    }

    @Test
    void aTechnologyTemplateThatDoesNotFitStaysUnderTheTechnologyField() {
        ScaffoldProposal proposal = plan(new ScaffoldIntent("java", ExecutionFunction.BACKEND, "svc",
                "components/svc"), draft(), DRAFT_PATHS, BACKEND,
                TemplateSource.of("Org/base-template", SHA, ""), files(new WorkspaceFile("pom.xml", "<project/>")),
                List.of("pom.xml", "mvnw"));

        assertThat(codes(proposal)).containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
        assertThat(proposal.diagnostics().get(0).field()).isEqualTo("technology_id");
    }

    @Test
    void aFrontendWithAFrontendStackRunsAsTheBrowserDevServerOfItsStack() {
        ScaffoldIntent intent = new ScaffoldIntent("javascript", ExecutionFunction.FRONTEND, "web-2",
                "components/web-2", false, "javascript-frontend");

        ScaffoldProposal proposal = planner(6).plan(new ComponentScaffoldPlanner.PlanContext(intent, draft(),
                DRAFT_PATHS, FRONTEND, JAVA, files(new WorkspaceFile("package.json", "{}")), List.of("package.json"),
                document -> List.of(), null, null, null));

        assertThat(proposal.proposed()).isTrue();
        CompositionDocument.Component added = parse(proposal).components().get(2);
        assertThat(added.stackId()).isEqualTo("javascript-frontend");
        assertThat(added.mode()).isEqualTo(ExecutionMode.BROWSER_DEV_SERVER);
    }
}
