package com.utn.socialnotifications.notifications.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import com.utn.socialnotifications.support.WireMockMvc;

class PublicNotificationProbeControllerTest {

    private final MockMvc mvc = WireMockMvc.standalone(new PublicNotificationProbeController())
            .addPlaceholderValue("app.api.public-path", "/api/notifications/public")
            .build();

    @Test
    void returnsPong() throws Exception {
        mvc.perform(get("/api/notifications/public/ping"))
                .andExpect(status().isOk())
                .andExpect(content().string("pong"));
    }
}
