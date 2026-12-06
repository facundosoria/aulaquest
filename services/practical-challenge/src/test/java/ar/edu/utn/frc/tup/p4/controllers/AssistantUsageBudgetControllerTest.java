package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.AssistantUsageBudgetRequest;
import ar.edu.utn.frc.tup.p4.dtos.AssistantUsageBudgetResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.services.AssistantUsageBudgetService;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AssistantUsageBudgetControllerTest {
    private final AssistantUsageBudgetService service = mock(AssistantUsageBudgetService.class);
    private final Authentication auth = mock(Authentication.class);
    private final AssistantUsageBudgetController controller = new AssistantUsageBudgetController(service);
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void acceptsExplicitNullAndBoundariesAndAnswersSnakeCase() {
        when(auth.getName()).thenReturn("teacher");
        when(service.put(anyString(), anyString(), any())).thenReturn(
                new AssistantUsageBudgetResponse("id", 200, null));
        var response = controller.put("id", json.readTree("{\"max_turns\":200}"), auth);
        assertEquals(200, response.getStatusCode().value());
        String wire = json.writeValueAsString(response.getBody());
        assertTrue(wire.contains("\"challenge_id\""));
        assertTrue(wire.contains("\"max_turns\":200"));
        assertTrue(wire.contains("\"updated_at\""));
        assertFalse(wire.contains("max_steps"));
        assertFalse(wire.contains("challengeId"));
        var unlimited = controller.put("id", json.readTree("{\"max_turns\":null}"), auth);
        assertEquals(200, unlimited.getStatusCode().value());
        var lowest = controller.put("id", json.readTree("{\"max_turns\":1}"), auth);
        assertEquals(200, lowest.getStatusCode().value());
    }

    @Test
    void acceptsAnyPositiveTurnBudgetWithoutACeiling() {
        when(auth.getName()).thenReturn("teacher");
        when(service.put(anyString(), anyString(), any())).thenReturn(
                new AssistantUsageBudgetResponse("id", 5000, null));
        for (String large : new String[]{"201", "5000", String.valueOf(Integer.MAX_VALUE)}) {
            var result = controller.put("id", json.readTree("{\"max_turns\":" + large + "}"), auth);
            assertEquals(200, result.getStatusCode().value(), large);
        }
        verify(service).put("id", "teacher", new AssistantUsageBudgetRequest(5000));
    }

    @Test
    void rejectsUnknownMissingAndOutOfRangeFields() {
        assertEquals(400, controller.put("id", json.readTree("{\"other\":1}"), auth).getStatusCode().value());
        assertEquals(400, controller.put("id", json.readTree("[]"), auth).getStatusCode().value());
        assertEquals(400, controller.put("id", json.readTree(
                "{\"max_turns\":1,\"assisted_max_tokens\":1}"), auth).getStatusCode().value());
        assertEquals(400, controller.put("id", json.readTree(
                "{\"max_turns\":1,\"max_steps\":null}"), auth).getStatusCode().value());
        assertEquals(400, controller.put("id", json.readTree("{\"max_steps\":5}"), auth).getStatusCode().value());
        var missing = controller.put("id", json.readTree("{}"), auth);
        assertEquals(422, missing.getStatusCode().value());
        assertEquals("max_turns", ((ErrorApi) missing.getBody()).getParams().get("field"));
        for (String invalid : new String[]{"0", "-1", "1.5", "\"1\"", "true", "999999999999999999999"}) {
            var result = controller.put("id", json.readTree("{\"max_turns\":" + invalid + "}"), auth);
            assertEquals(422, result.getStatusCode().value(), invalid);
            assertEquals("max_turns", ((ErrorApi) result.getBody()).getParams().get("field"));
        }
        verifyNoInteractions(service);
    }

    @Test
    void readsAndWritesUseTheRubricPermissions() throws Exception {
        assertEquals("practical-challenge.rubric.read",
                AssistantUsageBudgetController.class.getAnnotation(RequirePermission.class).value());
        var put = AssistantUsageBudgetController.class.getMethod("put", String.class,
                tools.jackson.databind.JsonNode.class, Authentication.class);
        assertEquals("practical-challenge.rubric.write", put.getAnnotation(RequirePermission.class).value());
        assertArrayEquals(new String[]{"PROFESSOR"}, put.getAnnotation(RequirePermission.class).legacyRoles());
    }
}
