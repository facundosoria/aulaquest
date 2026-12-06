package com.utn.socialnotifications.notifications.channels.mail.controllers;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailLog;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailStatus;
import com.utn.socialnotifications.notifications.channels.mail.repositories.MailLogRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import com.utn.socialnotifications.support.WireMockMvc;

class MailLogControllerTest {

    private final MailLogRepository repository = mock(MailLogRepository.class);
    private final MockMvc mvc = WireMockMvc.standalone(new MailLogController(repository))
            .addPlaceholderValue("app.api.private-path", "/api/notifications")
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    private final UUID eventId = UUID.randomUUID();

    @Test
    void returnsMailLogWhenExists() throws Exception {
        MailLog log = new MailLog(UUID.randomUUID(), eventId, "user@example.com", "EMAIL_2FA", "producer-a",
                Instant.now());
        log.markRetrying(FailureReason.RENDER_ERROR, "missing code");
        when(repository.findByEventId(eventId)).thenReturn(Optional.of(log));

        mvc.perform(get("/api/notifications/ms-1/mailing/logs/" + eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.event_id").value(eventId.toString()))
                .andExpect(jsonPath("$.recipient").value("user@example.com"))
                .andExpect(jsonPath("$.template_id").value("EMAIL_2FA"))
                .andExpect(jsonPath("$.status").value(MailStatus.RETRYING.name()));

        verify(repository).findByEventId(eventId);
    }

    @Test
    void returnsProblemDetailWhenMailLogIsMissing() throws Exception {
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());

        mvc.perform(get("/api/notifications/ms-1/mailing/logs/" + eventId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Mail not found"));
    }
}
