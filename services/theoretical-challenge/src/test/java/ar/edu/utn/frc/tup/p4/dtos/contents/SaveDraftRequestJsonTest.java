package ar.edu.utn.frc.tup.p4.dtos.contents;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * El borrador viaja en snake_case en los dos sentidos (skill snake-case-wire-java):
 * {@code item_version_id} es el unico nombre del wire, sin alias camelCase.
 */
class SaveDraftRequestJsonTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void theFrontSnakeCaseVersionIdIsRead() {
        SaveDraftRequest request = mapper.readValue(
                "{\"answers\": [{\"item_version_id\": 7, \"response\": {\"value\": true}}]}",
                SaveDraftRequest.class);

        assertEquals(7L, request.answers().getFirst().itemVersionId());
        assertEquals(true, request.answers().getFirst().response().path("value").asBoolean());
    }

    @Test
    void theOldCamelCaseVersionIdIsNoLongerRead() {
        SaveDraftRequest request = mapper.readValue(
                "{\"answers\": [{\"itemVersionId\": 9, \"response\": {}}]}", SaveDraftRequest.class);

        assertNull(request.answers().getFirst().itemVersionId());
    }

    @Test
    void theResponseWritesTheSnakeCaseName() {
        String json = mapper.writeValueAsString(new StudentContentResponse.Answer(7L, null));

        assertFalse(json.contains("itemVersionId"));
        assertTrue(json.contains("\"item_version_id\":7"));
    }
}
