package com.utn.socialnotifications.chat.message;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.chat.message.ratelimit.RateLimitedException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class MessageRateLimitHttpTest {

    private static final UUID CHANNEL = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID AUTHOR = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    @Test
    void anAuthorOverTheLimitGets429WithRetryAfterAndNothingElse() throws Exception {
        SendMessageUseCase useCase = mock(SendMessageUseCase.class);
        when(useCase.submit(new SendMessageCommand(CHANNEL, AUTHOR, "hello", null)))
                .thenThrow(new RateLimitedException(3));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new MessageController(useCase))
                .setControllerAdvice(new MessageExceptionHandler())
                .build();

        mockMvc.perform(post("/api/notifications/chat/channels/" + CHANNEL + "/messages")
                        .header("X-User-Id", AUTHOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"hello\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "3"))
                .andExpect(jsonPath("$.reason").value("RATE_LIMITED"));
    }
}
