package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSavePendingResponse;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locks the published OpenAPI contract of the 202 answer of the template sync: a resumable-save
 * signal with its own schema, deliberately not the shared error body.
 */
class TemplateSavePendingOpenApiTest {

    private static Method operation() throws NoSuchMethodException {
        return TemplateAuthoringController.class.getDeclaredMethod("sync", String.class,
                TemplateSyncRequest.class, String.class);
    }

    @Test
    void theAcceptedResponseExposesTheSavePendingSchema() throws Exception {
        ApiResponse accepted = operation().getAnnotation(ApiResponse.class);

        assertThat(accepted).isNotNull();
        assertThat(accepted.responseCode()).isEqualTo("202");
        assertThat(accepted.content()).hasSize(1);
        assertThat(accepted.content()[0].schema().implementation())
                .isEqualTo(TemplateSavePendingResponse.class);
    }

    @Test
    void theSavePendingSchemaUsesOnlyTheTwoSnakeCaseMembers() {
        var members = Arrays.stream(TemplateSavePendingResponse.class.getRecordComponents())
                .map(component -> component.getAccessor().getAnnotation(JsonProperty.class).value())
                .toList();

        assertThat(members).containsExactly("operation_id", "validation_id");
    }
}
