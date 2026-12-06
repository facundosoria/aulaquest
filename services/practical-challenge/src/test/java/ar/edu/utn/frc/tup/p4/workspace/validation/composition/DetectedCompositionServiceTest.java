package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.application.ChallengeStacks.ChallengeStack;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentLayouts;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionCapabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Stack;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionService;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.web.InitialCompositionRequest;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.DetectedCompositionRequest.Choice;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest.TemplateRefExpectation;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The service that proposes a manifest from the detected projects: the guards it shares with initial-preview and the
 * rule that, for a repository version 1 describes, its proposal is the one of initial-preview, byte for byte.
 */
class DetectedCompositionServiceTest {

    private static final String MAIN = "a".repeat(40);

    private static final String TESTS = "b".repeat(40);

    private static final CompositionLimits LIMITS = new CompositionLimits(6);

    private static final ComponentLayouts LAYOUTS = (technologyId, function) -> switch (technologyId) {
        case "java" -> List.of("pom.xml", "src/main/java/ar/edu/utn/Main.java");
        case "angular" -> List.of("package.json", "angular.json");
        default -> List.of("package.json");
    };

    private final CompositionCapabilityService capabilities = new CompositionCapabilityService(
            definition -> Optional.empty(), LIMITS);

    // ---- guards ------------------------------------------------------------------------------------------------

    @Test
    void aLegacyChallengeIsNeverAdoptedImplicitly() {
        DetectedCompositionResponse response = service(fresh(), false, javaFiles()).preview("c1", "p1",
                request(MAIN, TESTS));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(response.diagnostics()).extracting(diagnostic -> diagnostic.code())
                .containsExactly("COMPOSITION_ABSENT_LEGACY");
        assertThat(response.proposedFiles()).isEmpty();
    }

    @Test
    void theObservedRefsAreCheckedLikeTheSave() {
        assertThat(codes(service(fresh(), true, javaFiles()).preview("c1", "p1", request("c".repeat(40), TESTS))))
                .containsExactly("BASELINE_STALE");
        assertThat(codes(service(fresh(), true, javaFiles()).preview("c1", "p1",
                new DetectedCompositionRequest(null, null, null)))).containsExactly("EXPECTED_REFS_REQUIRED");
        assertThat(codes(service(null, true, javaFiles()).preview("c1", "p1", request(MAIN, TESTS))))
                .containsExactly("BASELINE_UNAVAILABLE");
    }

    @Test
    void aDraftThatAlreadyHasAManifestIsNotRewritten() {
        List<WorkspaceFile> files = new java.util.ArrayList<>(javaFiles());
        files.add(new WorkspaceFile(".tpi/composition.json", "{}"));

        DetectedCompositionResponse response = service(fresh(), true, files).preview("c1", "p1", request(MAIN, TESTS));

        assertThat(codes(response)).containsExactly("COMPOSITION_ALREADY_PRESENT");
        assertThat(response.proposedFiles()).isEmpty();
    }

    // ---- consistency with initial-preview ----------------------------------------------------------------------

    @Test
    void aSingleJavaProjectGetsExactlyTheManifestOfInitialPreview() {
        Stack stack = new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null);

        DetectedCompositionResponse detected = service(fresh(), true, stack, javaFiles()).preview("c1", "p1",
                request(MAIN, TESTS));
        ScaffoldPreviewResponse initial = initialService(fresh(), stack, javaFiles()).preview("c1", "p1",
                new InitialCompositionRequest(request(MAIN, TESTS).expectedRefs(), null));

        assertThat(detected.status()).isEqualTo("PROPOSED");
        assertThat(detected.proposedFiles()).hasSize(1);
        assertThat(detected.proposedFiles().get(0).content()).isEqualTo(initial.proposedFiles().get(0).content());
    }

    // An adopted repository keeps its hidden tests in the version 1 layout, where an evaluation whose components
    // declare a source_root would make the Sandbox look for them under tests/components/<id>/ instead.
    @Test
    void aVersionOneRepositoryWithAGradingDescriptorGetsNeitherAnEvaluationNorASuiteMap() {
        Stack stack = new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null);
        List<WorkspaceFile> files = new java.util.ArrayList<>(javaFiles());
        files.add(new WorkspaceFile("tests/grading.yml", "schemaVersion: 1\nprofile: java21-junit\nsuites:\n"
                + "  - id: students\n    points: 100\n    select:\n      classes: [ar.edu.utn.hidden.T]\n"));
        files.add(new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/T.java", "class T {}"));

        DetectedCompositionResponse detected = service(fresh(), true, stack, files).preview("c1", "p1",
                request(MAIN, TESTS));

        assertThat(detected.status()).isEqualTo("PROPOSED");
        assertThat(detected.proposedFiles()).extracting(file -> file.path())
                .containsExactly(".tpi/composition.json")
                .doesNotContain("tests/composition-evaluation.json", "tests/grading.yml");
    }

    @Test
    void javaWithAnAngularFrontendGetsExactlyTheManifestOfInitialPreview() {
        Stack stack = new Stack(ProgrammingLanguage.JAVA, FrontendKind.ANGULAR, null);
        List<WorkspaceFile> files = new java.util.ArrayList<>(javaFiles());
        files.add(new WorkspaceFile("frontend/package.json", "{}"));
        files.add(new WorkspaceFile("frontend/angular.json", "{}"));

        DetectedCompositionResponse detected = service(fresh(), true, stack, files).preview("c1", "p1",
                request(MAIN, TESTS));
        ScaffoldPreviewResponse initial = initialService(fresh(), stack, files).preview("c1", "p1",
                new InitialCompositionRequest(request(MAIN, TESTS).expectedRefs(), null));

        assertThat(detected.status()).isEqualTo("PROPOSED");
        assertThat(detected.proposedFiles().get(0).content()).isEqualTo(initial.proposedFiles().get(0).content());
    }

    @Test
    void aSingleProjectThatInitialPreviewRefusesIsRefusedWithItsDiagnostic() {
        Stack stack = new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null);
        List<WorkspaceFile> noMain = List.of(new WorkspaceFile("pom.xml", "<project/>"));

        DetectedCompositionResponse detected = service(fresh(), true, stack, noMain).preview("c1", "p1",
                request(MAIN, TESTS));

        assertThat(detected.status()).isEqualTo("REJECTED");
        assertThat(codes(detected)).containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
    }

    // ---- beyond version 1 --------------------------------------------------------------------------------------

    @Test
    void severalProjectsAskForTheRoleAndThenAreProposedFromTheDraftAlone() {
        List<WorkspaceFile> files = List.of(new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("Svc/Svc.csproj", "<Project/>"), new WorkspaceFile("ui/package.json", "{}"));

        DetectedCompositionResponse asked = service(fresh(), true, files).preview("c1", "p1", request(MAIN, TESTS));
        DetectedCompositionResponse answered = service(fresh(), true, files).preview("c1", "p1",
                new DetectedCompositionRequest(request(MAIN, TESTS).expectedRefs(), null,
                        List.of(new Choice("ui", "FRONTEND", null))));

        assertThat(asked.status()).isEqualTo("NEEDS_CHOICES");
        assertThat(asked.proposedFiles()).isEmpty();
        assertThat(asked.baseline().mainSha()).isEqualTo(MAIN);
        assertThat(answered.status()).isEqualTo("PROPOSED");
        assertThat(answered.proposedFiles()).extracting(file -> file.path()).containsExactly(".tpi/composition.json");
    }

    @Test
    void thePathsOfTheEditorDraftDecideWhatIsDetectedNotTheSavedOnes() {
        List<WorkspaceFile> saved = javaFiles();
        DetectedCompositionRequest request = new DetectedCompositionRequest(request(MAIN, TESTS).expectedRefs(),
                new ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Draft(null, null,
                        List.of("pom.xml", "src/main/java/ar/edu/utn/Main.java", "ui/package.json",
                                "ui/angular.json")),
                null);

        DetectedCompositionResponse response = service(fresh(), true, saved).preview("c1", "p1", request);

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles().get(0).content()).contains("\"root\" : \"ui\"");
    }

    // ---- helpers -----------------------------------------------------------------------------------------------

    private static Baseline fresh() {
        return new Baseline(UUID.fromString("00000000-0000-0000-0000-000000000001"), MAIN, TESTS);
    }

    private static List<WorkspaceFile> javaFiles() {
        return List.of(new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"));
    }

    private static DetectedCompositionRequest request(String main, String tests) {
        return new DetectedCompositionRequest(List.of(new TemplateRefExpectation("refs/heads/main", main),
                new TemplateRefExpectation("refs/heads/tests", tests)), null, null);
    }

    private static List<String> codes(DetectedCompositionResponse response) {
        return response.diagnostics().stream().map(diagnostic -> diagnostic.code()).toList();
    }

    private DetectedCompositionService service(Baseline baseline, boolean composed, List<WorkspaceFile> files) {
        return service(baseline, composed, new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null), files);
    }

    private DetectedCompositionService service(Baseline baseline, boolean composed, Stack stack,
            List<WorkspaceFile> files) {
        return new DetectedCompositionService((challengeId, professorId) -> new CanonicalTemplate(baseline, files),
                challengeId -> Optional.of(new ChallengeStack(composed, stack)), capabilities, LAYOUTS,
                new InitialCompositionPlanner(LIMITS), new DetectedCompositionPlanner(LIMITS));
    }

    private InitialCompositionService initialService(Baseline baseline, Stack stack, List<WorkspaceFile> files) {
        return new InitialCompositionService((challengeId, professorId) -> new CanonicalTemplate(baseline, files),
                challengeId -> Optional.of(new ChallengeStack(true, stack)), capabilities, LAYOUTS,
                new InitialCompositionPlanner(LIMITS));
    }
}
