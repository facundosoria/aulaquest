package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The editor contract and the unknown-outcome classifier of the web write path.
 */
class WorkspaceServiceRefContractTest {

    private static final String MAIN = "refs/heads/main";
    private static final String SHA = "a".repeat(40);

    @Test
    void anOmittedTouchedRefIsAConflictEvenWhenItIsCurrentlyAbsent() {
        assertThatThrownBy(() -> WorkspaceService.requiredRefs(Map.of(), TemplateRefMap.empty(), List.of(MAIN)))
                .isInstanceOf(TemplateRefConflictException.class);
    }

    @Test
    void anExplicitZeroIsHowTheEditorSaysTheBranchWasAbsent() {
        Map<String, String> required = WorkspaceService.requiredRefs(Map.of(MAIN, "0".repeat(40)),
                TemplateRefMap.empty(), List.of(MAIN));

        assertThat(required).containsEntry(MAIN, "0".repeat(40));
    }

    @Test
    void aTransientFailureNestedInAPartialCommitIsStillUnknown() {
        RuntimeException unknown = new RuntimeException("main", new ProviderTransientException("timeout"));
        RuntimeException wrapped = new RuntimeException("hidden branch was committed", unknown);

        assertThat(WorkspaceService.isUnknownOutcome(wrapped)).isTrue();
        assertThat(WorkspaceService.isUnknownOutcome(new IllegalArgumentException("rejected"))).isFalse();
    }
}
