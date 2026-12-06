package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locks the snake_case wire contract of the template save DTO and its nested
 * ref expectation, including the one-word keys that the serializer naming
 * strategy alone could hide.
 */
class TemplateSyncRequestWireContractTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void pendingSaveUsesSnakeCaseAndDoesNotClaimACommit() {
        JsonNode response = mapper.valueToTree(new TemplateSavePendingResponse("save-1", "execution-1"));
        assertThat(response.fieldNames()).toIterable().containsExactlyInAnyOrder("operation_id", "validation_id");
        assertThat(response.has("commit_sha")).isFalse();
    }

    @Test
    void everyOuterComponentDeclaresItsWireName() {
        assertThat(wireNames(TemplateSyncRequest.class))
                .containsExactlyInAnyOrder("files", "deleted_paths", "expected_refs", "operation_id", "commit_message");
    }

    @Test
    void everyNestedRefComponentDeclaresItsWireName() {
        assertThat(wireNames(TemplateSyncRequest.TemplateRefExpectation.class))
                .containsExactlyInAnyOrder("ref", "sha");
    }

    @Test
    void serializationAndDeserializationUseTheSnakeCaseKeys() throws Exception {
        String json = mapper.writeValueAsString(new TemplateSyncRequest(
                List.of(new WorkspaceFilePayload("template/Main.java", "class Main {}")),
                List.of("old.md"), List.of(new TemplateSyncRequest.TemplateRefExpectation(
                        "refs/heads/main", "a".repeat(40))), "operation-1", "Save content"));

        JsonNode tree = mapper.readTree(json);
        assertThat(tree.fieldNames()).toIterable().containsExactlyInAnyOrder(
                "files", "deleted_paths", "expected_refs", "operation_id", "commit_message");
        assertThat(tree.at("/expected_refs/0").fieldNames()).toIterable()
                .containsExactlyInAnyOrder("ref", "sha");
        assertThat(tree.at("/files/0").fieldNames()).toIterable().containsExactlyInAnyOrder("path", "content");
        assertThat(tree.has("deletedPaths")).isFalse();
        assertThat(tree.has("expectedRefs")).isFalse();
        assertThat(tree.has("operationId")).isFalse();

        TemplateSyncRequest parsed = mapper.readValue(json, TemplateSyncRequest.class);
        assertThat(parsed.expectedRefs()).hasSize(1);
        assertThat(parsed.expectedRefs().get(0).ref()).isEqualTo("refs/heads/main");
        assertThat(parsed.operationId()).isEqualTo("operation-1");
        assertThat(parsed.commitMessage()).isEqualTo("Save content");
    }

    private static List<String> wireNames(Class<?> type) {
        return Arrays.stream(type.getRecordComponents())
                .map(RecordComponent::getAccessor)
                .map(method -> method.getAnnotation(JsonProperty.class))
                .map(annotation -> annotation == null ? null : annotation.value())
                .toList();
    }
}
