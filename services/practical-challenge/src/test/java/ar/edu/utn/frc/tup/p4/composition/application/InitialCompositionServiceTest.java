package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.application.ChallengeStacks.ChallengeStack;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Stack;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.web.InitialCompositionRequest;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest.TemplateRefExpectation;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Initial composition preview: legacy refusal, expected-refs CAS and a proposal that never writes. */
class InitialCompositionServiceTest {

    private static final String MAIN = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);

    private static Baseline fresh() {
        return new Baseline(UUID.fromString("00000000-0000-0000-0000-000000000001"), MAIN, TESTS);
    }

    private static InitialCompositionService service(Baseline baseline, boolean composed, String composition) {
        List<WorkspaceFile> files = composition == null ? List.of(new WorkspaceFile("pom.xml", "<project/>"))
                : List.of(new WorkspaceFile("pom.xml", "<project/>"),
                        new WorkspaceFile(".tpi/composition.json", composition));
        CompositionLimits limits = new CompositionLimits(6);
        return new InitialCompositionService((challengeId, professorId) -> new CanonicalTemplate(baseline, files),
                challengeId -> Optional.of(new ChallengeStack(composed,
                        new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null))),
                new CompositionCapabilityService(definition -> Optional.empty(), limits),
                (technologyId, function) -> List.of("pom.xml"), new InitialCompositionPlanner(limits));
    }

    private static InitialCompositionRequest request(String main, String tests) {
        return new InitialCompositionRequest(List.of(new TemplateRefExpectation("refs/heads/main", main),
                new TemplateRefExpectation("refs/heads/tests", tests)), null);
    }

    private static List<String> codes(ScaffoldPreviewResponse response) {
        return response.diagnostics().stream().map(item -> item.code()).toList();
    }

    @Test
    void aNewDraftOnTheCurrentRefsGetsOnlyTheCompositionFile() {
        ScaffoldPreviewResponse response = service(fresh(), true, null).preview("c1", "p1", request(MAIN, TESTS));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(".tpi/composition.json");
        assertThat(response.proposedDeletedPaths()).isEmpty();
        assertThat(response.baseline().mainSha()).isEqualTo(MAIN);
    }

    @Test
    void aLegacyDraftIsNeverAdoptedImplicitly() {
        ScaffoldPreviewResponse response = service(fresh(), false, null).preview("c1", "p1", request(MAIN, TESTS));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(codes(response)).containsExactly("COMPOSITION_ABSENT_LEGACY");
        assertThat(response.diagnostics().get(0).repairable()).isFalse();
        assertThat(response.proposedFiles()).isEmpty();
    }

    @Test
    void aStaleOrIncompleteBaselineIsRefusedLikeTheSave() {
        assertThat(codes(service(fresh(), true, null).preview("c1", "p1", request("c".repeat(40), TESTS))))
                .containsExactly("BASELINE_STALE");
        assertThat(codes(service(fresh(), true, null).preview("c1", "p1",
                new InitialCompositionRequest(null, null)))).containsExactly("EXPECTED_REFS_REQUIRED");
    }

    @Test
    void aDraftStillProvisioningHasNoBaselineToProposeAgainst() {
        assertThat(codes(service(null, true, null).preview("c1", "p1", request(MAIN, TESTS))))
                .containsExactly("BASELINE_UNAVAILABLE");
    }

    @Test
    void aDraftThatAlreadyHasACompositionIsNotRewritten() {
        ScaffoldPreviewResponse response = service(fresh(), true, "{}").preview("c1", "p1", request(MAIN, TESTS));

        assertThat(codes(response)).containsExactly("COMPOSITION_ALREADY_PRESENT");
        assertThat(response.proposedFiles()).isEmpty();
    }
}
