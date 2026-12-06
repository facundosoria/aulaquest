package com.utn.socialnotifications.notifications.channels.mail.controllers;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.notifications.channels.mail.core.MailBounceService;
import com.utn.socialnotifications.notifications.channels.mail.dto.BounceReport;
import com.utn.socialnotifications.notifications.channels.mail.entities.BounceKind;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import com.utn.socialnotifications.support.WireMockMvc;

class MailBounceControllerTest {

    private final MailBounceService service = mock(MailBounceService.class);
    private final MockMvc mvc = WireMockMvc.standalone(new MailBounceController(service))
            .addPlaceholderValue("app.api.private-path", "/api/notifications")
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @Test
    void bounceEndpointRequiresTheMailReadScopeOnAServicePrincipal() throws NoSuchMethodException {
        String expression = MailBounceController.class.getMethod("receive", BounceReport.class)
                .getAnnotation(PreAuthorize.class).value();

        assertTrue(expression.contains("authentication.principal.isService()"));
        assertTrue(expression.contains("hasAuthority('notifications.mail.read')"));
    }

    @Test
    void simulatedHardBounceIsAccepted() throws Exception {
        when(service.record(org.mockito.ArgumentMatchers.any(BounceReport.class)))
                .thenReturn(MailBounceService.BounceResult.RECORDED);

        mvc.perform(post("/api/notifications/mailing/bounces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"kind":"HARD","reason":"550 user unknown","correlation_id":"roster-1"}
                                """))
                .andExpect(status().isOk());

        verify(service).record(org.mockito.ArgumentMatchers.argThat(report ->
                report.kind() == BounceKind.HARD && "roster-1".equals(report.correlationId())));
    }

    @Test
    void unmatchedBounceDoesNotFailTheCall() throws Exception {
        when(service.record(org.mockito.ArgumentMatchers.any(BounceReport.class)))
                .thenReturn(MailBounceService.BounceResult.UNMATCHED);

        mvc.perform(post("/api/notifications/mailing/bounces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"SOFT\",\"reason\":\"full\"}"))
                .andExpect(status().isAccepted());
    }

    @Test
    void missingKindIsRejected() throws Exception {
        mvc.perform(post("/api/notifications/mailing/bounces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"550\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("kind"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"));
    }
}
