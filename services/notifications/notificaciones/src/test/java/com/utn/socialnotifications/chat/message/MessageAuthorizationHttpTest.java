package com.utn.socialnotifications.chat.message;

import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * A sent message cannot be edited or deleted over HTTP. Its text is immutable, so an edit would answer
 * success and store nothing, and a delete would take with it the reports and blocks that point at the
 * message. Neither route exists; this keeps them from coming back without a decision.
 */
class MessageAuthorizationHttpTest {

    private static final String MESSAGE_PATH = "/api/notifications/chat/channels/" + UUID.randomUUID()
            + "/messages/" + UUID.randomUUID();

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new MessageController(mock(SendMessageUseCase.class))).build();
    }

    @Test
    void aMessageCannotBeDeleted() throws Exception {
        mockMvc.perform(delete(MESSAGE_PATH).header("X-User-Id", UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void aMessageCannotBeEdited() throws Exception {
        mockMvc.perform(put(MESSAGE_PATH)
                        .header("X-User-Id", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"edited\"}"))
                .andExpect(status().isNotFound());
    }
}
