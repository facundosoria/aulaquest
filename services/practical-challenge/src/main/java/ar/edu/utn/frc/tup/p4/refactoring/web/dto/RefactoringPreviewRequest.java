package ar.edu.utn.frc.tup.p4.refactoring.web.dto;

import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.WorkspaceFilePayload;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Files from the professor's editor. With {@code test_source: saved} (the
 * default) they are the non-test files and the saved private tests run; with
 * {@code draft} they are the complete draft snapshot: sources, visible tests,
 * private tests under {@code tests/} and the grading configuration.
 * @param files editor files of the snapshot
 * @param testSource where the executed tests come from; saved when absent
 */
public record RefactoringPreviewRequest(
        @NotEmpty @Size(max = RefactoringPreviewRequest.MAX_FILES) @Valid List<WorkspaceFilePayload> files,
        @JsonProperty("test_source") PreviewTestSource testSource) {

    /** Maximum files accepted in one retained preview snapshot. */
    private static final int MAX_FILES = 100;

    /**
     * Resolves the test source, keeping source-only clients on saved tests.
     * @return the requested test source, or SAVED when absent
     */
    public PreviewTestSource effectiveTestSource() {
        return testSource == null ? PreviewTestSource.SAVED : testSource;
    }
}
