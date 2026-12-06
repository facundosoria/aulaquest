package com.utn.socialnotifications.chat.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ConversationPageTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("ConversationPage exposes getters and aliases matching contract")
    void pagePropertiesAndAliases() {
        ConversationPage page = new ConversationPage(List.of(), 1, 20, 42L, 3);

        assertEquals(1, page.page());
        assertEquals(20, page.size());
        assertEquals(42L, page.totalElements());
        assertEquals(42L, page.totalElementsCamel());
        assertEquals(3, page.totalPages());
        assertEquals(3, page.totalPagesCamel());
        assertTrue(page.content().isEmpty());
    }

    @Test
    @DisplayName("ConversationPage serializes with both snake_case and camelCase aliases")
    void jsonSerializationContainsAliases() throws Exception {
        ConversationPage page = new ConversationPage(List.of(), 0, 10, 5L, 1);
        String json = objectMapper.writeValueAsString(page);

        assertTrue(json.contains("\"total_elements\":5"));
        assertTrue(json.contains("\"totalElements\":5"));
        assertTrue(json.contains("\"total_pages\":1"));
        assertTrue(json.contains("\"totalPages\":1"));
        assertTrue(json.contains("\"page\":0"));
        assertTrue(json.contains("\"size\":10"));
        assertTrue(json.contains("\"content\":[]"));
    }
}
