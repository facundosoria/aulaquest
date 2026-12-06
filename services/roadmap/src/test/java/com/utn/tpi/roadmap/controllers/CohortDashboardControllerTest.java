package com.utn.tpi.roadmap.controllers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.CohortSummaryView;
import com.utn.tpi.roadmap.services.dashboard.CohortSummaryService;
import com.utn.tpi.roadmap.services.dashboard.XpTimelineService;
import java.time.Instant;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

/** Verifica validación de parámetros y serialización del contrato web. */
class CohortDashboardControllerTest {
    /** Rechaza granularidad no soportada con el código estable del API. */
    @Test
    void rejectsUnsupportedGranularity() {
        CohortDashboardController controller = controller();
        assertThatThrownBy(() -> controller.timeline(UUID.randomUUID(), "day", null, null, UUID.randomUUID()))
                .isInstanceOf(ApiException.class);
    }

    /** Resumen del contrato se serializa con claves snake_case y sin identidades. */
    @Test
    void summaryContractIsAnonymousAndSnakeCase() throws Exception {
        String json = new ObjectMapper().findAndRegisterModules().writeValueAsString(new CohortSummaryView(
                UUID.randomUUID(), UUID.randomUUID(), Instant.EPOCH, "NO_DATA", 0, null,
                null, null, null, null, null, List.of()));
        assertThat(json).contains("course_id", "total_enrolled", "generated_at").doesNotContain("student_id");
    }

    /** Un profesor ajeno no puede consultar la cohorte. */
    @Test
    void rejectsNonOwnerProfessor() {
        CohortOwnershipClient ownership = mock(CohortOwnershipClient.class);
        CohortDashboardController controller = new CohortDashboardController(new LegacyRolePlatformAccess(), mock(CohortSummaryService.class),
                mock(XpTimelineService.class), ownership, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        auth("ROLE_PROFESSOR");
        org.mockito.Mockito.when(ownership.isOwner(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(false);
        assertThatThrownBy(() -> controller.summary(UUID.randomUUID(), null, null, null, UUID.randomUUID()))
                .isInstanceOf(ApiException.class).extracting(error -> ((ApiException) error).getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.FORBIDDEN);
    }

    /** ADMIN accede al resumen. */
    @Test
    void adminCanReadSummary() {
        auth("ROLE_ADMIN");
        assertThat(controller().summary(UUID.randomUUID(), null, null, null, UUID.randomUUID())).isNull();
    }

    /** GESTOR accede al resumen. */
    @Test
    void gestorCanReadSummary() {
        auth("ROLE_GESTOR");
        assertThat(controller().summary(UUID.randomUUID(), null, null, null, UUID.randomUUID())).isNull();
    }

    /** Un profesor dueño accede al resumen. */
    @Test
    void ownerProfessorCanReadSummary() {
        CohortOwnershipClient ownership = mock(CohortOwnershipClient.class);
        when(ownership.isOwner(any(), any())).thenReturn(true);
        CohortDashboardController controller = new CohortDashboardController(new LegacyRolePlatformAccess(), mock(CohortSummaryService.class),
                mock(XpTimelineService.class), ownership, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        auth("ROLE_PROFESSOR");
        assertThat(controller.summary(UUID.randomUUID(), null, null, null, UUID.randomUUID())).isNull();
    }

    /** Un estudiante no puede consultar el resumen. */
    @Test
    void studentCannotReadSummary() {
        auth("ROLE_STUDENT");
        assertThatThrownBy(() -> controller().summary(UUID.randomUUID(), null, null, null, UUID.randomUUID()))
                .isInstanceOf(ApiException.class).extracting(error -> ((ApiException) error).getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.FORBIDDEN);
    }

    /** Construye el controller con dependencias aisladas. */
    private static CohortDashboardController controller() {
        return new CohortDashboardController(new LegacyRolePlatformAccess(), mock(CohortSummaryService.class), mock(XpTimelineService.class),
                mock(CohortOwnershipClient.class), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
    }
    /** Crea autenticación con el rol indicado. */
    private static UsernamePasswordAuthenticationToken auth(String role) {
        var token = new UsernamePasswordAuthenticationToken(UUID.randomUUID(), "", List.of(new SimpleGrantedAuthority(role)));
        SecurityContextHolder.getContext().setAuthentication(token);
        return token;
    }

    /** Leaves no authentication behind for the next test. */
    @org.junit.jupiter.api.AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }
}
