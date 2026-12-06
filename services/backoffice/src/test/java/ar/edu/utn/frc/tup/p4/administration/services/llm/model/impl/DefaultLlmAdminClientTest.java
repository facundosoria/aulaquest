package ar.edu.utn.frc.tup.p4.administration.services.llm.model.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.DeployModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.model.LlmModelException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests of {@link DefaultLlmAdminClient}: reads answer with empty values and
 * every mutation fails with 503 instead of faking a success.
 */
@Tag("unit")
@DisplayName("DefaultLlmAdminClient")
class DefaultLlmAdminClientTest {

    private static final UUID MODEL_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private final DefaultLlmAdminClient client = new DefaultLlmAdminClient();

    @Test
    @DisplayName("listEvaluatorModels returns an empty list")
    void listEvaluatorModels_noClientConfigured_returnsEmptyList() {
        // GIVEN / WHEN / THEN
        assertTrue(client.listEvaluatorModels().isEmpty());
    }

    @Test
    @DisplayName("findActiveModel returns empty")
    void findActiveModel_noClientConfigured_returnsEmpty() {
        // GIVEN / WHEN / THEN
        assertTrue(client.findActiveModel().isEmpty());
    }

    @Test
    @DisplayName("activateModel fails with 503 instead of reporting a fake activation")
    void activateModel_noClientConfigured_throwsServiceUnavailable() {
        // GIVEN / WHEN
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.activateModel(MODEL_ID));

        // THEN
        assertNotConfigured(exception);
    }

    @Test
    @DisplayName("deleteModel fails with 503 instead of reporting a fake deletion")
    void deleteModel_noClientConfigured_throwsServiceUnavailable() {
        // GIVEN / WHEN
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.deleteModel(MODEL_ID));

        // THEN
        assertNotConfigured(exception);
    }

    @Test
    @DisplayName("deployModel fails with 503 instead of returning a model that does not exist")
    void deployModel_noClientConfigured_throwsServiceUnavailable() {
        // GIVEN
        DeployModelRequestDto request = DeployModelRequestDto.builder().modelName("claude-sonnet").build();

        // WHEN
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.deployModel(request));

        // THEN
        assertNotConfigured(exception);
    }

    private void assertNotConfigured(LlmModelException exception) {
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        assertEquals(DefaultLlmAdminClient.NOT_CONFIGURED_MESSAGE, exception.getReason());
    }
}
