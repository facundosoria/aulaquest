package com.utn.tpi.roadmap.controllers;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.events.outbox.OutboxClaimService;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contrato web del redrive manual del outbox: sólo el ADMIN puede devolver
 * eventos FAILED a PENDING.
 */
@WebMvcTest(OutboxAdminController.class)
@Import(SecurityConfig.class)
@EnableWebSecurity
class OutboxAdminControllerTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** MVC con la cadena de seguridad real. */
    @Autowired
    private MockMvc mvc;

    /** Servicio de redrive simulado. */
    @MockitoBean
    private OutboxClaimService claimService;

    @Nested
    class RetryOne {

        @Test
        void theAdminRetriesAFailedEvent() throws Exception {
            UUID eventId = UUID.randomUUID();
            when(claimService.redrive(eventId)).thenReturn(1);

            mvc.perform(post(API + "/admin/outbox/" + eventId + "/retry").with(as(Roles.ADMIN)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.redriven").value(1));
        }

        @Test
        void anEventThatIsNotFailedIs409() throws Exception {
            UUID eventId = UUID.randomUUID();
            when(claimService.redrive(eventId)).thenReturn(0);

            mvc.perform(post(API + "/admin/outbox/" + eventId + "/retry").with(as(Roles.ADMIN)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ROADMAP_OUTBOX_NOT_REDRIVABLE"));
        }

        @Test
        void aProfessorIs403() throws Exception {
            mvc.perform(post(API + "/admin/outbox/" + UUID.randomUUID() + "/retry")
                            .with(as(Roles.COURSE_PROFESSOR)))
                    .andExpect(status().isForbidden());

            verifyNoInteractions(claimService);
        }

        @Test
        void aStudentIs403() throws Exception {
            mvc.perform(post(API + "/admin/outbox/" + UUID.randomUUID() + "/retry").with(as(Roles.STUDENT)))
                    .andExpect(status().isForbidden());

            verifyNoInteractions(claimService);
        }

        @Test
        void withoutGatewayIdentityIs401() throws Exception {
            mvc.perform(post(API + "/admin/outbox/" + UUID.randomUUID() + "/retry"))
                    .andExpect(status().isUnauthorized());

            verifyNoInteractions(claimService);
        }
    }

    @Nested
    class RetryAllFailed {

        @Test
        void theAdminRetriesEveryFailedEvent() throws Exception {
            when(claimService.redriveAllFailed()).thenReturn(3);

            mvc.perform(post(API + "/admin/outbox/retry-failed").with(as(Roles.ADMIN)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.redriven").value(3));
        }

        @Test
        void aGestorIs403() throws Exception {
            mvc.perform(post(API + "/admin/outbox/retry-failed").with(as(Roles.GESTOR)))
                    .andExpect(status().isForbidden());

            verifyNoInteractions(claimService);
        }
    }

    private static RequestPostProcessor as(String role) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", UUID.randomUUID().toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
