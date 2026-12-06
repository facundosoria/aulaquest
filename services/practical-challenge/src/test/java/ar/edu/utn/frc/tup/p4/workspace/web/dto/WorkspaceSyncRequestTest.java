package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceSyncRequestTest {

    @Test
    void rejectsAnEmptyFileList() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();

            assertThat(validator.validate(new WorkspaceSyncRequest(List.of()))).isNotEmpty();
        }
    }

    @Test
    void acceptsANonEmptyFileList() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            WorkspaceSyncRequest request = new WorkspaceSyncRequest(
                    List.of(new WorkspaceFilePayload("template/Main.java", "class Main {}")));

            assertThat(validator.validate(request)).isEmpty();
        }
    }

    @Test
    void rejectsAFileWithAParentTraversal() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            WorkspaceSyncRequest request = new WorkspaceSyncRequest(
                    List.of(new WorkspaceFilePayload("../../etc/passwd", "code")));

            assertThat(validator.validate(request)).isNotEmpty();
        }
    }

    @Test
    void rejectsAnAbsoluteFilePath() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            WorkspaceSyncRequest request = new WorkspaceSyncRequest(
                    List.of(new WorkspaceFilePayload("/etc/passwd", "code")));

            assertThat(validator.validate(request)).isNotEmpty();
        }
    }

    @Test
    void rejectsABlankFilePath() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            WorkspaceSyncRequest request = new WorkspaceSyncRequest(
                    List.of(new WorkspaceFilePayload(" ", "code")));

            assertThat(validator.validate(request)).isNotEmpty();
        }
    }

    @Test
    void rejectsANullFileContent() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            WorkspaceSyncRequest request = new WorkspaceSyncRequest(
                    List.of(new WorkspaceFilePayload("template/Main.java", null)));

            assertThat(validator.validate(request)).isNotEmpty();
        }
    }
}
