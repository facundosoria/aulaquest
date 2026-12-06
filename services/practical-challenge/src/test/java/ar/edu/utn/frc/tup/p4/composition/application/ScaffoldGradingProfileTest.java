package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingDescriptor;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ScaffoldGradingProfileTest {

    private static final String DRAFT_COMPOSITION = """
            {
              "composition_version": 2,
              "components": [
                {
                  "id": "root",
                  "technology_id": "java",
                  "function": "BACKEND",
                  "mode": "CONSOLE"
                }
              ]
            }
            """;

    private static final String PROPOSED_COMPOSITION = """
            {
              "composition_version": 2,
              "components": [
                {
                  "id": "root",
                  "technology_id": "java",
                  "function": "BACKEND",
                  "mode": "CONSOLE"
                },
                {
                  "id": "api",
                  "technology_id": "java",
                  "function": "BACKEND",
                  "mode": "HTTP_SERVICE",
                  "stack_id": "spring-boot"
                }
              ]
            }
            """;

    private static final String INITIAL_GRADING = """
            schemaVersion: 1
            profile: java21-junit
            limits:
              timeoutSec: 60
              memoryMb: 512
            suites:
              - id: root-test
                points: 10
            """;

    @Test
    void rewritesTheProfileWhenTheProposalChangesTheDispatchProfile() {
        WorkspaceFile proposedComp = new WorkspaceFile(CompositionDocument.PATH, PROPOSED_COMPOSITION);
        RootComponentMove.Applied applied = new RootComponentMove.Applied(
                List.of(proposedComp), List.of(), List.of(), List.of());

        List<WorkspaceFile> drafted = List.of(
                new WorkspaceFile(CompositionDocument.PATH, DRAFT_COMPOSITION),
                new WorkspaceFile(GradingDescriptor.PATH, INITIAL_GRADING));

        RootComponentMove.Applied aligned = ScaffoldGradingProfile.aligned(
                applied, "api", drafted, DRAFT_COMPOSITION,
                json -> json.contains("spring-boot") ? "java21-spring" : "java21-junit");

        assertThat(aligned.files()).extracting(WorkspaceFile::path)
                .contains(GradingDescriptor.PATH);
        WorkspaceFile gradingFile = aligned.files().stream()
                .filter(f -> GradingDescriptor.PATH.equals(f.path()))
                .findFirst().orElseThrow();
        assertThat(gradingFile.content()).contains("profile: java21-spring");
        assertThat(aligned.warnings()).extracting(ComponentScaffoldPlanner.ScaffoldDiagnostic::code)
                .contains(ScaffoldGradingProfile.GRADING_PROFILE_CHANGED);
        assertThat(aligned.warnings()).anySatisfy(w -> {
            assertThat(w.code()).isEqualTo(ScaffoldGradingProfile.GRADING_PROFILE_CHANGED);
            assertThat(w.componentId()).isEqualTo("api");
            assertThat(w.repairable()).isTrue();
            assertThat(w.message()).contains("java21-junit", "java21-spring");
        });
    }

    @Test
    void rewritesTheGradingFileTheProposalAlreadyCarries() {
        String proposedGradingWithStarter = INITIAL_GRADING + """
            suite_to_component:
              root-test: root
              starter: api
            """;
        WorkspaceFile proposedComp = new WorkspaceFile(CompositionDocument.PATH, PROPOSED_COMPOSITION);
        WorkspaceFile proposedGrading = new WorkspaceFile(GradingDescriptor.PATH, proposedGradingWithStarter);
        RootComponentMove.Applied applied = new RootComponentMove.Applied(
                List.of(proposedComp, proposedGrading), List.of(), List.of(), List.of());

        List<WorkspaceFile> drafted = List.of(
                new WorkspaceFile(CompositionDocument.PATH, DRAFT_COMPOSITION),
                new WorkspaceFile(GradingDescriptor.PATH, INITIAL_GRADING));

        RootComponentMove.Applied aligned = ScaffoldGradingProfile.aligned(
                applied, "api", drafted, DRAFT_COMPOSITION,
                json -> json.contains("spring-boot") ? "java21-spring" : "java21-junit");

        long count = aligned.files().stream()
                .filter(f -> GradingDescriptor.PATH.equals(f.path()))
                .count();
        assertThat(count).isEqualTo(1);

        WorkspaceFile resultFile = aligned.files().stream()
                .filter(f -> GradingDescriptor.PATH.equals(f.path()))
                .findFirst().orElseThrow();
        assertThat(resultFile.content()).contains("profile: java21-spring");
        assertThat(resultFile.content()).contains("starter: api");
    }

    @Test
    void leavesADraftThatWasAlreadyInconsistent() {
        String inconsistentGrading = """
                schemaVersion: 1
                profile: node22-vitest
                suites:
                  - id: test
                """;
        WorkspaceFile proposedComp = new WorkspaceFile(CompositionDocument.PATH, PROPOSED_COMPOSITION);
        RootComponentMove.Applied applied = new RootComponentMove.Applied(
                List.of(proposedComp), List.of(), List.of(), List.of());

        List<WorkspaceFile> drafted = List.of(
                new WorkspaceFile(CompositionDocument.PATH, DRAFT_COMPOSITION),
                new WorkspaceFile(GradingDescriptor.PATH, inconsistentGrading));

        RootComponentMove.Applied aligned = ScaffoldGradingProfile.aligned(
                applied, "api", drafted, DRAFT_COMPOSITION,
                json -> json.contains("spring-boot") ? "java21-spring" : "java21-junit");

        assertThat(aligned.files()).extracting(WorkspaceFile::path)
                .doesNotContain(GradingDescriptor.PATH);
        assertThat(aligned.warnings()).isEmpty();
    }

    @Test
    void leavesTheProposalWhenTheDispatchProfileDoesNotChange() {
        WorkspaceFile proposedComp = new WorkspaceFile(CompositionDocument.PATH, PROPOSED_COMPOSITION);
        RootComponentMove.Applied applied = new RootComponentMove.Applied(
                List.of(proposedComp), List.of(), List.of(), List.of());

        List<WorkspaceFile> drafted = List.of(
                new WorkspaceFile(CompositionDocument.PATH, DRAFT_COMPOSITION),
                new WorkspaceFile(GradingDescriptor.PATH, INITIAL_GRADING));

        RootComponentMove.Applied aligned = ScaffoldGradingProfile.aligned(
                applied, "api", drafted, DRAFT_COMPOSITION,
                json -> "java21-junit");

        assertThat(aligned.files()).extracting(WorkspaceFile::path)
                .doesNotContain(GradingDescriptor.PATH);
        assertThat(aligned.warnings()).isEmpty();
    }

    @Test
    void leavesTheProposalWhenDispatchComponentStacksIsDisabled() {
        WorkspaceFile proposedComp = new WorkspaceFile(CompositionDocument.PATH, PROPOSED_COMPOSITION);
        RootComponentMove.Applied applied = new RootComponentMove.Applied(
                List.of(proposedComp), List.of(), List.of(), List.of());

        List<WorkspaceFile> drafted = List.of(
                new WorkspaceFile(CompositionDocument.PATH, DRAFT_COMPOSITION),
                new WorkspaceFile(GradingDescriptor.PATH, INITIAL_GRADING));

        // When dispatch-component-stacks=false, both draft and proposed compositions resolve to java21-junit
        RootComponentMove.Applied aligned = ScaffoldGradingProfile.aligned(
                applied, "api", drafted, DRAFT_COMPOSITION,
                json -> "java21-junit");

        assertThat(aligned.files()).extracting(WorkspaceFile::path)
                .doesNotContain(GradingDescriptor.PATH);
        assertThat(aligned.warnings()).isEmpty();
    }

    @Test
    void leavesTheProposalWhenTheLineCannotBeRewritten() {
        String multiDoc = INITIAL_GRADING + "\n---\nother: doc\n";
        WorkspaceFile proposedComp = new WorkspaceFile(CompositionDocument.PATH, PROPOSED_COMPOSITION);
        RootComponentMove.Applied applied = new RootComponentMove.Applied(
                List.of(proposedComp), List.of(), List.of(), List.of());

        List<WorkspaceFile> drafted = List.of(
                new WorkspaceFile(CompositionDocument.PATH, DRAFT_COMPOSITION),
                new WorkspaceFile(GradingDescriptor.PATH, multiDoc));

        RootComponentMove.Applied aligned = ScaffoldGradingProfile.aligned(
                applied, "api", drafted, DRAFT_COMPOSITION,
                json -> json.contains("spring-boot") ? "java21-spring" : "java21-junit");

        assertThat(aligned.files()).extracting(WorkspaceFile::path)
                .doesNotContain(GradingDescriptor.PATH);
        assertThat(aligned.warnings()).isEmpty();
    }
}
