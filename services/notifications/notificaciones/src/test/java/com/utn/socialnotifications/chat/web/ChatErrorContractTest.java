package com.utn.socialnotifications.chat.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.controller.ConversationExceptionHandler;
import com.utn.socialnotifications.chat.conversation.ConversationDeniedException;
import com.utn.socialnotifications.chat.conversation.DenyReason;
import com.utn.socialnotifications.chat.directory.DirectoryExceptionHandler;
import com.utn.socialnotifications.chat.directory.UserDirectoryException;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.support.WireMockMvc;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Chat refusals keep the legacy {@code reason} and add the common contract fields.
 */
class ChatErrorContractTest {

    private final MockMvc mvc = WireMockMvc.standalone(new ChatProbeController())
            .setControllerAdvice(new GlobalExceptionHandler(), new DirectoryExceptionHandler(),
                    new ConversationExceptionHandler())
            .build();

    @Test
    void deniedRoomCarriesCodeAndLegacyReason() throws Exception {
        mvc.perform(get("/chat-probe/denied"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_CHAT_COURSE_ARCHIVED"))
                .andExpect(jsonPath("$.reason").value("COURSE_ARCHIVED"))
                .andExpect(jsonPath("$.params").isEmpty())
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void missingBodyFieldIsValidationErrorWithLegacyReason() throws Exception {
        mvc.perform(get("/chat-probe/invalid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.reason").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.errors[0].field").value("peer"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"));
    }

    @Test
    void strayIllegalArgumentInChatIsNoLonger400() throws Exception {
        mvc.perform(get("/chat-probe/iae"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.reason").doesNotExist())
                .andExpect(content().string(not(containsString("secret"))));
    }

    @Test
    void channelDenialKeepsForbiddenReason() throws Exception {
        mvc.perform(get("/chat-probe/channel"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_CHAT_CHANNEL_ACCESS_DENIED"))
                .andExpect(jsonPath("$.reason").value("FORBIDDEN"));
    }

    @Test
    void unavailableDirectoryKeepsItsStatusAndReason() throws Exception {
        mvc.perform(get("/chat-probe/directory"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_DIRECTORY_UNAVAILABLE"))
                .andExpect(jsonPath("$.reason").value("UNAVAILABLE"));
    }

    @Test
    void rateLimitedDirectoryHasItsOwnCode() throws Exception {
        mvc.perform(get("/chat-probe/directory-limited"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_DIRECTORY_RATE_LIMITED"))
                .andExpect(jsonPath("$.reason").value("RATE_LIMITED"));
    }

    @RestController
    static class ChatProbeController {

        @GetMapping("/chat-probe/denied")
        String denied() {
            throw new ConversationDeniedException(DenyReason.COURSE_ARCHIVED);
        }

        @GetMapping("/chat-probe/invalid")
        String invalid() {
            throw InvalidChatRequestException.required("peer");
        }

        @GetMapping("/chat-probe/iae")
        String iae() {
            throw new IllegalArgumentException("secret");
        }

        @GetMapping("/chat-probe/channel")
        String channel() {
            throw new ChannelAccessDeniedException();
        }

        @GetMapping("/chat-probe/directory")
        String directory() {
            throw new UserDirectoryException(503, "UNAVAILABLE");
        }

        @GetMapping("/chat-probe/directory-limited")
        String directoryLimited() {
            throw new UserDirectoryException(429, "RATE_LIMITED");
        }
    }
}
