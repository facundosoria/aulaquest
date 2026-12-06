package ar.edu.utn.frc.tup.p4.bugfix.web.dto;

import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.WorkspaceFilePayload;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Files of the professor's editor. With {@code test_source: saved} (the
 * default) they are the non-test sources and the saved private tests run; with
 * {@code draft} they are the complete draft: sources, visible tests, private
 * tests under {@code tests/} and {@code tests/grading.yml}.
 * @param files editor files of the snapshot
 * @param testSource where the executed tests come from; saved when absent
 */
public record BugFixPreviewRequest(
        @NotEmpty @Size(max = BugFixPreviewRequest.MAX_FILES) @Valid List<WorkspaceFilePayload> files,
        @JsonProperty("test_source") PreviewTestSource testSource) {

    /** Maximum files accepted in one retained preview snapshot. */
    private static final int MAX_FILES = 100;
}
