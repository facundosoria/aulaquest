package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.AssistantTokenCapsResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.services.AssistantTokenCapsService;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AssistantTokenCapsControllerTest {
    private final AssistantTokenCapsService service = mock(AssistantTokenCapsService.class);
    private final Authentication auth = mock(Authentication.class);
    private final AssistantTokenCapsController controller = new AssistantTokenCapsController(service);
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void acceptsExplicitNullAndBoundaries() {
        when(auth.getName()).thenReturn("teacher");
        when(service.put(anyString(), anyString(), any())).thenReturn(
                new AssistantTokenCapsResponse("id", null, 1, 100000000, null));
        var response = controller.put("id", json.readTree("""
                {"socratic_tutor_max_tokens":null,"assisted_max_tokens":1,"agent_max_tokens":100000000}
                """), auth);
        assertEquals(200, response.getStatusCode().value());
        String wire = json.writeValueAsString(response.getBody());
        assertTrue(wire.contains("\"challenge_id\""));
        assertTrue(wire.contains("\"socratic_tutor_max_tokens\""));
        assertTrue(wire.contains("\"updated_at\""));
        assertFalse(wire.contains("challengeId"));
    }

    @Test
    void rejectsUnknownMissingAndOutOfRangeFields() {
        assertEquals(400, controller.put("id", json.readTree("{\"other\":1}"), auth).getStatusCode().value());
        var missing = controller.put("id", json.readTree("{}"), auth);
        assertEquals(422, missing.getStatusCode().value());
        assertNotNull(((ErrorApi) missing.getBody()).getParams().get("field"));
        for (String invalid : new String[]{"0", "100000001", "1.5", "\"1\"", "999999999999999999999"}) {
            var result = controller.put("id", json.readTree("{\"socratic_tutor_max_tokens\":" + invalid
                    + ",\"assisted_max_tokens\":null,\"agent_max_tokens\":null}"), auth);
            assertEquals(422, result.getStatusCode().value());
            assertEquals("socratic_tutor_max_tokens", ((ErrorApi) result.getBody()).getParams().get("field"));
        }
        verifyNoInteractions(service);
    }
}
