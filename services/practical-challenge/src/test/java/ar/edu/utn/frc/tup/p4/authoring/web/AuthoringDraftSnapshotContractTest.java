package ar.edu.utn.frc.tup.p4.authoring.web;

import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.SnapshotFile;
import ar.edu.utn.frc.tup.p4.authoring.web.dto.AuthoringDraftFileRequest;
import ar.edu.utn.frc.tup.p4.authoring.web.dto.AuthoringOperationRequest;
import ar.edu.utn.frc.tup.p4.authoring.web.dto.AuthoringSnapshotResponse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.validation.Validation;
import jakarta.validation.Validator;

import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locks the additive authoring draft/snapshot wire: every new name is explicit
 * snake_case, null and empty draft lists stay distinguishable, and the recovery
 * body carries only the approved immutable fields.
 */
class AuthoringDraftSnapshotContractTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void everyDraftRequestComponentDeclaresItsWireName() {
        assertThat(wireNames(AuthoringOperationRequest.class))
                .containsExactly("instruction", "base_revision", "draft_files");
        assertThat(wireNames(AuthoringDraftFileRequest.class)).containsExactly("path", "content");
    }

    @Test
    void everySnapshotResponseComponentDeclaresItsWireName() {
        assertThat(wireNames(AuthoringSnapshotResponse.class))
                .containsExactly("operation_id", "challenge_id", "base_revision", "snapshot_sha256", "files");
    }

    @Test
    void absentNullAndEmptyDraftListsAreDistinguishable() throws Exception {
        assertThat(read("{\"instruction\":\"x\"}").draftFiles()).isNull();
        assertThat(read("{\"instruction\":\"x\",\"draft_files\":null}").draftFiles()).isNull();
        assertThat(read("{\"instruction\":\"x\",\"draft_files\":[]}").draftFiles()).isEmpty();
    }

    @Test
    void beanValidationDoesNotDuplicateTheConfiguredDraftLimits() {
        // The service validator owns the count, path and size rules and answers
        // the documented 422, so these values must pass the DTO untouched.
        assertThat(violationPaths(request(files(101)))).isEmpty();
        assertThat(violationPaths(request(List.of(new AuthoringDraftFileRequest("p".repeat(1_001), "x")))))
                .isEmpty();
        assertThat(violationPaths(request(
                List.of(new AuthoringDraftFileRequest("frontend/package-lock.json", "x".repeat(192_814))))))
                .isEmpty();
    }

    @Test
    void beanValidationRejectsNullEntriesAndNullContentButAllowsEmptyOnes() {
        assertThat(violationPaths(request(List.of()))).isEmpty();
        assertThat(violationPaths(request(List.of(new AuthoringDraftFileRequest("a.txt", ""))))).isEmpty();
        assertThat(violationPaths(request(
                Arrays.asList(new AuthoringDraftFileRequest("a.txt", null)))))
                .anyMatch(path -> path.endsWith(".content"));
        assertThat(violationPaths(request(Arrays.asList((AuthoringDraftFileRequest) null))))
                .anyMatch(path -> path.startsWith("draftFiles["));
    }

    @Test
    void draftRequestSerializesOnlySnakeCaseKeysAndPreservesExactBytes() throws Exception {
        String json = mapper.writeValueAsString(new AuthoringOperationRequest("Add validation", "base",
                List.of(new AuthoringDraftFileRequest("src/Main.java", "class Main {\r\n}\r\n"),
                        new AuthoringDraftFileRequest("empty.txt", ""))));

        JsonNode tree = mapper.readTree(json);
        assertThat(tree.fieldNames()).toIterable()
                .containsExactlyInAnyOrder("instruction", "base_revision", "draft_files");
        assertThat(tree.has("baseRevision")).isFalse();
        assertThat(tree.has("draftFiles")).isFalse();
        assertThat(tree.at("/draft_files/0").fieldNames()).toIterable().containsExactly("path", "content");
        assertThat(tree.at("/draft_files/0/path").asText()).isEqualTo("src/Main.java");
        assertThat(tree.at("/draft_files/0/content").asText()).isEqualTo("class Main {\r\n}\r\n");
        assertThat(tree.at("/draft_files/1/content").asText()).isEmpty();
    }

    @Test
    void snapshotResponseCarriesOnlyTheApprovedRecoveryFields() throws Exception {
        AuthoringSnapshotResponse response = new AuthoringSnapshotResponse("operation", "challenge", "base",
                "snapshot", List.of(new SnapshotFile("README.md", "Draft only\n", "readme-sha"),
                        new SnapshotFile("empty.txt", "", "empty-sha")));

        JsonNode tree = mapper.readTree(mapper.writeValueAsString(response));
        assertThat(tree.fieldNames()).toIterable().containsExactlyInAnyOrder("operation_id", "challenge_id",
                "base_revision", "snapshot_sha256", "files");
        assertThat(tree.has("instruction")).isFalse();
        assertThat(tree.has("proposal_id")).isFalse();
        assertThat(tree.at("/files/0").fieldNames()).toIterable().containsExactly("path", "content", "sha256");
        assertThat(tree.at("/files/0/content").asText()).isEqualTo("Draft only\n");
        assertThat(tree.at("/files/1/content").asText()).isEmpty();
    }

    @Test
    void snapshotResponseDoesNotSerializeCamelCaseSiblings() throws Exception {
        String json = mapper.writeValueAsString(new AuthoringSnapshotResponse("operation", "challenge", "base",
                "snapshot", List.of()));

        assertThat(json).doesNotContain("operationId").doesNotContain("challengeId")
                .doesNotContain("baseRevision").doesNotContain("snapshotSha256");
    }

    private AuthoringOperationRequest read(String json) throws Exception {
        return mapper.readValue(json, AuthoringOperationRequest.class);
    }

    private static AuthoringOperationRequest request(List<AuthoringDraftFileRequest> files) {
        return new AuthoringOperationRequest("Add validation", "base", files);
    }

    private List<String> violationPaths(AuthoringOperationRequest request) {
        return validator.validate(request).stream()
                .map(violation -> violation.getPropertyPath().toString())
                .toList();
    }

    private static List<AuthoringDraftFileRequest> files(int count) {
        List<AuthoringDraftFileRequest> files = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            files.add(new AuthoringDraftFileRequest("file-" + index + ".txt", ""));
        }
        return files;
    }

    private static List<String> wireNames(Class<?> type) {
        return Arrays.stream(type.getRecordComponents())
                .map(RecordComponent::getAccessor)
                .map(method -> method.getAnnotation(com.fasterxml.jackson.annotation.JsonProperty.class))
                .map(annotation -> annotation == null ? null : annotation.value())
                .toList();
    }
}
