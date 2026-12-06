package com.utn.socialnotifications.notifications.templates.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import com.utn.socialnotifications.support.WireMockMvc;

class NotificationRenderInternalControllerTest {

    private final NotificationTemplateEngine engine = mock(NotificationTemplateEngine.class);
    private final MockMvc mvc = WireMockMvc.standalone(new NotificationRenderInternalController(engine))
            .addPlaceholderValue("app.api.private-path", "/api/notifications")
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @Test
    @DisplayName("POST /render returns 200 with rendered title and body when template exists")
    void shouldReturn200WithRenderedNotification() throws Exception {
        RenderedNotification rendered = RenderedNotification.success(
                "CHALLENGE_COMPLETED", "tmpl_1", 1, "Desafío completado", "Hola Juan, aprobaste el curso");
        when(engine.render(eq("CHALLENGE_COMPLETED"), any())).thenReturn(rendered);

        String requestBody = "{\"event_type\":\"CHALLENGE_COMPLETED\",\"payload\":{\"nombre_usuario\":\"Juan\"}}";

        mvc.perform(post("/api/notifications/internal/render")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.template_found").value(true))
                .andExpect(jsonPath("$.event_type").value("CHALLENGE_COMPLETED"))
                .andExpect(jsonPath("$.template_id").value("tmpl_1"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.title").value("Desafío completado"))
                .andExpect(jsonPath("$.body").value("Hola Juan, aprobaste el curso"));
    }

    @Test
    @DisplayName("BR-01: POST /render returns 200 with templateFound=false when no template exists (never 5xx)")
    void shouldReturn200WithNotFoundIndicatorWhenNoTemplate() throws Exception {
        RenderedNotification notFound = RenderedNotification.notFound("UNKNOWN_EVENT");
        when(engine.render(eq("UNKNOWN_EVENT"), any())).thenReturn(notFound);

        String requestBody = "{\"event_type\":\"UNKNOWN_EVENT\",\"payload\":{}}";

        mvc.perform(post("/api/notifications/internal/render")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.template_found").value(false))
                .andExpect(jsonPath("$.event_type").value("UNKNOWN_EVENT"))
                .andExpect(jsonPath("$.title").doesNotExist())
                .andExpect(jsonPath("$.body").doesNotExist());
    }

    @Test
    @DisplayName("POST /render returns 400 when eventType is blank")
    void shouldReturn400WhenEventTypeIsBlank() throws Exception {
        String requestBody = "{\"event_type\":\"\",\"payload\":{}}";

        mvc.perform(post("/api/notifications/internal/render")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /render returns 400 when body is not valid JSON")
    void shouldReturn400WhenJsonIsMalformed() throws Exception {
        String malformedJson = "{invalid_json:";

        mvc.perform(post("/api/notifications/internal/render")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(malformedJson))
                .andExpect(status().isBadRequest());
    }
}
