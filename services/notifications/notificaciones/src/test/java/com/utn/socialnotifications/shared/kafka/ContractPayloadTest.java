package com.utn.socialnotifications.shared.kafka;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ContractPayloadTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final UUID ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final FieldAliases USER = new FieldAliases("user_id", "userId", "id_user");

    private static ContractPayload payload(final String json) throws Exception {
        return new ContractPayload(MAPPER.readTree(json));
    }

    @Test
    @DisplayName("FieldAliases puts the canonical name first and rejects non snake_case canonicals")
    void fieldAliasesContract() {
        assertEquals(List.of("user_id", "userId", "id_user"), USER.names());
        assertThrows(IllegalArgumentException.class, () -> new FieldAliases("userId"));
        assertThrows(IllegalArgumentException.class, () -> new FieldAliases("User_id"));
        assertThrows(IllegalArgumentException.class, () -> new FieldAliases("user__id"));
    }

    @Test
    @DisplayName("The canonical name wins over an alias when both are present")
    void canonicalWins() throws Exception {
        final String other = "22222222-2222-2222-2222-222222222222";
        assertEquals(ID, payload("{\"userId\":\"" + other + "\",\"user_id\":\"" + ID + "\"}").uuid(USER));
    }

    @Test
    @DisplayName("A legacy alias is read when the canonical name is absent")
    void aliasFallback() throws Exception {
        assertEquals(ID, payload("{\"id_user\":\"" + ID + "\"}").uuid(USER));
    }

    @Test
    @DisplayName("Fields outside the declared aliases are invisible")
    void undeclaredFieldsAreInvisible() throws Exception {
        assertNull(payload("{\"other\":\"" + ID + "\"}").uuid(USER));
    }

    @Test
    @DisplayName("Null, non-object payloads and null aliases return null instead of throwing")
    void degenerateInputs() throws Exception {
        assertNull(new ContractPayload(null).node(USER));
        assertNull(payload("[1,2]").node(USER));
        assertNull(payload("\"text\"").text(USER));
        assertNull(payload("{}").node(null));
    }

    @Test
    @DisplayName("text() maps JSON null to null but keeps scalar values as text")
    void textHandling() throws Exception {
        final FieldAliases name = new FieldAliases("name");
        assertNull(payload("{\"name\":null}").text(name));
        assertEquals("42", payload("{\"name\":42}").text(name));
        assertEquals("", payload("{\"name\":\"\"}").text(name));
    }

    @Test
    @DisplayName("uuid() returns null for blank or malformed values")
    void uuidInvalid() throws Exception {
        assertNull(payload("{\"user_id\":\"   \"}").uuid(USER));
        assertNull(payload("{\"user_id\":\"nope\"}").uuid(USER));
        assertNull(payload("{\"user_id\":null}").uuid(USER));
    }

    @Test
    @DisplayName("uuidSet() keeps valid ids in order, drops invalid and duplicate ones")
    void uuidSetFiltering() throws Exception {
        final FieldAliases ids = new FieldAliases("ids");
        final String second = "22222222-2222-2222-2222-222222222222";
        final var set = payload("{\"ids\":[\"" + ID + "\",\"bad\",\"" + second + "\",\"" + ID + "\"]}").uuidSet(ids);
        assertEquals(List.of(ID, UUID.fromString(second)), List.copyOf(set));
    }

    @Test
    @DisplayName("uuidSet() is empty when the field is missing or not an array")
    void uuidSetNotArray() throws Exception {
        final FieldAliases ids = new FieldAliases("ids");
        assertTrue(payload("{}").uuidSet(ids).isEmpty());
        assertTrue(payload("{\"ids\":\"" + ID + "\"}").uuidSet(ids).isEmpty());
    }

    @Test
    @DisplayName("instant() parses ISO-8601 and returns null for anything else")
    void instantParsing() throws Exception {
        final FieldAliases at = new FieldAliases("occurred_at");
        assertEquals(Instant.parse("2026-10-15T12:30:00Z"),
                payload("{\"occurred_at\":\"2026-10-15T12:30:00Z\"}").instant(at));
        assertNull(payload("{\"occurred_at\":\"15/10/2026\"}").instant(at));
        assertNull(payload("{\"occurred_at\":\"2026-10-15T12:30:00\"}").instant(at));
        assertNull(payload("{\"occurred_at\":\" \"}").instant(at));
        assertNull(payload("{}").instant(at));
    }

    @Test
    @DisplayName("node() exposes the raw node of nested structures")
    void rawNode() throws Exception {
        final JsonNode node = payload("{\"user_id\":{\"a\":1}}").node(USER);
        assertTrue(node.isObject());
    }
}
