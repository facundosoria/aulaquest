package com.utn.tpi.roadmap.controllers;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import com.utn.tpi.roadmap.services.dashboard.CohortSummaryService;
import com.utn.tpi.roadmap.services.dashboard.SummaryPeriod;
import com.utn.tpi.roadmap.services.dashboard.XpTimelineService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Parámetros from/to del resumen de cohorte (#355). */
class CohortDashboardControllerPeriodTest {
    /** Hoy en StudentZone: el reloj marca el 28/10 al mediodía UTC. */
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 28);
    /** Primer día de octubre. */
    private static final LocalDate OCT_1 = LocalDate.of(2026, 10, 1);

    private final CohortSummaryService summaries = mock(CohortSummaryService.class);
    private final CohortOwnershipClient ownership = mock(CohortOwnershipClient.class);
    private final CohortDashboardController controller = new CohortDashboardController(new LegacyRolePlatformAccess(),
            summaries, mock(XpTimelineService.class), ownership,
            Clock.fixed(Instant.parse("2026-10-28T12:00:00Z"), ZoneOffset.UTC));
    private final UUID course = UUID.randomUUID();

    /** No deja autenticación para el test siguiente. */
    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    /** Sin from ni to pide el resumen sin período. */
    @Test
    void withoutDatesAsksForTheAccumulatedSummary() {
        authenticate("ROLE_ADMIN");
        controller.summary(course, null, null, null, UUID.randomUUID());
        verify(summaries).summaryOf(course, null, null);
    }

    /** Con las dos fechas pasa el período tal cual. */
    @Test
    void passesTheRequestedPeriod() {
        authenticate("ROLE_ADMIN");
        LocalDate to = LocalDate.of(2026, 10, 31);
        controller.summary(course, null, OCT_1, to, UUID.randomUUID());
        verify(summaries).summaryOf(course, null, new SummaryPeriod(OCT_1, to));
    }

    /** Sin to, el período termina hoy en StudentZone. */
    @Test
    void missingToEndsToday() {
        authenticate("ROLE_ADMIN");
        controller.summary(course, null, OCT_1, null, UUID.randomUUID());
        verify(summaries).summaryOf(course, null, new SummaryPeriod(OCT_1, TODAY));
    }

    /** Respeta la comisión junto con el período. */
    @Test
    void keepsTheCommission() {
        authenticate("ROLE_GESTOR");
        UUID group = UUID.randomUUID();
        controller.summary(course, group, OCT_1, TODAY, UUID.randomUUID());
        verify(summaries).summaryOf(course, group, new SummaryPeriod(OCT_1, TODAY));
    }

    /** El profesor dueño también puede pedir un período. */
    @Test
    void ownerProfessorCanAskForAPeriod() {
        authenticate("ROLE_PROFESSOR");
        when(ownership.isOwner(any(), any())).thenReturn(true);
        controller.summary(course, null, OCT_1, TODAY, UUID.randomUUID());
        verify(summaries).summaryOf(course, null, new SummaryPeriod(OCT_1, TODAY));
    }

    /** Un rango invertido es 400 y no llega al servicio. */
    @Test
    void invertedRangeIsBadRequest() {
        authenticate("ROLE_ADMIN");
        assertThatThrownBy(() -> controller.summary(course, null, TODAY, OCT_1, UUID.randomUUID()))
                .isInstanceOf(ApiException.class)
                .extracting(error -> ((ApiException) error).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(summaries);
    }

    /** Un to sin from es 400 y no llega al servicio. */
    @Test
    void toWithoutFromIsBadRequest() {
        authenticate("ROLE_ADMIN");
        assertThatThrownBy(() -> controller.summary(course, null, null, TODAY, UUID.randomUUID()))
                .isInstanceOf(ApiException.class)
                .extracting(error -> ((ApiException) error).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(summaries);
    }

    /** Un profesor ajeno recibe 403 aunque el rango también sea inválido: se autoriza primero. */
    @Test
    void authorizationComesBeforeRangeValidation() {
        authenticate("ROLE_PROFESSOR");
        when(ownership.isOwner(any(), any())).thenReturn(false);
        assertThatThrownBy(() -> controller.summary(course, null, TODAY, OCT_1, UUID.randomUUID()))
                .isInstanceOf(ApiException.class)
                .extracting(error -> ((ApiException) error).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verifyNoInteractions(summaries);
    }

    private static void authenticate(String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                UUID.randomUUID(), "", List.of(new SimpleGrantedAuthority(role))));
    }
}
