package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.inventory.EquipSummary;
import com.utn.tpi.roadmap.clients.inventory.InventoryAccountNotFoundException;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryItem;
import com.utn.tpi.roadmap.clients.inventory.InventoryProperties;
import com.utn.tpi.roadmap.clients.inventory.InventoryRequestRejectedException;
import com.utn.tpi.roadmap.clients.inventory.InventoryUnavailableException;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.support.BoundTestOrganization;
import com.utn.tpi.roadmap.dtos.InventoryDtos.InventoryView;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.InventoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * T-35.1 (HU-35 CA1/CA4): inventario del alumno como proxy de Accounting
 * con degradación al último dato conocido, marcado como desactualizado.
 */
@ExtendWith(BoundTestOrganization.class)
class InventoryServiceTest {

    /** Retención elegida solo para controlar el reloj del test. */
    private static final Duration RETENTION = Duration.ofHours(1);

    /** Aviso configurado en el MessageSource de prueba. */
    private static final String NOTICE = "dato desactualizado";

    /** Cohorte del escenario. */
    private final UUID course = UUID.randomUUID();

    /** Alumno del escenario. */
    private final UUID student = UUID.randomUUID();

    /** Puerto de Accounting simulado. */
    private final InventoryClient inventory = mock(InventoryClient.class);

    /** Matrícula activa con fallback, simulada. */
    private final EnrollmentResolver enrollmentResolver = mock(EnrollmentResolver.class);

    /** Reloj manual de Caffeine, en nanosegundos. */
    private final AtomicLong clock = new AtomicLong();

    /** Servicio bajo prueba. */
    private InventoryService service;

    @BeforeEach
    void setUp() {
        StaticMessageSource messages = new StaticMessageSource();
        messages.addMessage("inventory.stale-notice", Locale.getDefault(), NOTICE);
        InventoryProperties properties = new InventoryProperties("http://gateway", "/lives", "/summary",
                Duration.ofSeconds(2), Duration.ofSeconds(30), 100, RETENTION, "", "");
        service = new InventoryService(inventory, enrollmentResolver, messages, properties, clock::get);
        when(enrollmentResolver.requireEnrolled(course, student)).thenReturn(enrolled());
    }

    @Test
    @DisplayName("CA1: el alumno ve sus ítems con efecto, estado y condición, sin aviso")
    void freshInventoryHasNoNotice() {
        when(inventory.fetchEquipSummary(course, student)).thenReturn(summary());

        InventoryView view = service.inventoryFor(course, student);

        assertThat(view.stale()).isFalse();
        assertThat(view.notice()).isNull();
        assertThat(view.freeLives()).isEqualTo(1);
        assertThat(view.items()).singleElement().satisfies(item -> {
            assertThat(item.itemEffect()).isEqualTo("SCORE_MULTIPLIER");
            assertThat(item.status()).isEqualTo("AVAILABLE");
            assertThat(item.applicableChallengeScope()).isEqualTo("PRACTICAL_ONLY");
        });
    }

    @Test
    @DisplayName("CA4: sin respuesta de Accounting se muestra el último dato con aviso")
    void failureServesLastKnownWithNotice() {
        EquipSummary known = summary();
        when(inventory.fetchEquipSummary(course, student))
                .thenReturn(known)
                .thenThrow(new InventoryUnavailableException(new IllegalStateException("down")));
        service.inventoryFor(course, student);

        InventoryView view = service.inventoryFor(course, student);

        assertThat(view.stale()).isTrue();
        assertThat(view.notice()).isEqualTo(NOTICE);
        assertThat(view.retrievedAt()).isEqualTo(known.retrievedAt());
        assertThat(view.items()).hasSize(1);
    }

    @Test
    @DisplayName("Sin dato previo y con Accounting caído: 503 explícito, nunca un inventario vacío")
    void failureWithoutLastKnownIsServiceUnavailable() {
        when(inventory.fetchEquipSummary(course, student))
                .thenThrow(new InventoryUnavailableException(new IllegalStateException("down")));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.inventoryFor(course, student))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("#197: una cuenta ausente en Accounting es un 404, igual que en el Gate, no un 503")
    void missingAccountIsNotFoundAndNotAnOutage() {
        when(inventory.fetchEquipSummary(course, student))
                .thenReturn(summary())
                .thenThrow(new InventoryAccountNotFoundException(course, student,
                        new IllegalStateException("404")));
        service.inventoryFor(course, student);

        assertThatExceptionOfType(InventoryAccountNotFoundException.class)
                .isThrownBy(() -> service.inventoryFor(course, student))
                .satisfies(error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(error.getDetailMessageCode()).isEqualTo("error.inventory.account-not-found");
                });
    }

    @Test
    @DisplayName("#197: un 4xx de Accounting no es una caída: ni 503 ni último dato conocido")
    void rejectedRequestIsNotServedAsAnOutage() {
        when(inventory.fetchEquipSummary(course, student))
                .thenReturn(summary())
                .thenThrow(new InventoryRequestRejectedException(HttpStatus.FORBIDDEN,
                        new IllegalStateException("403")));
        service.inventoryFor(course, student);

        assertThatExceptionOfType(InventoryRequestRejectedException.class)
                .isThrownBy(() -> service.inventoryFor(course, student))
                .satisfies(error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(error.getDetailMessageCode()).isEqualTo("error.inventory.access-rejected");
                });
    }

    @Test
    @DisplayName("Vencida la retención, el último dato conocido ya no se muestra")
    void expiredLastKnownIsNotServed() {
        when(inventory.fetchEquipSummary(course, student))
                .thenReturn(summary())
                .thenThrow(new InventoryUnavailableException(new IllegalStateException("down")));
        service.inventoryFor(course, student);
        clock.addAndGet(RETENTION.plusSeconds(1).toNanos());

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.inventoryFor(course, student))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("HU-16 CA3 (T-31.3): el último dato de vidas se ve con aviso durante 24 h y después ya no")
    void lastKnownLivesAreShownDuringTwentyFourHoursAndThenNoMore() {
        Duration day = Duration.ofHours(24);
        StaticMessageSource messages = new StaticMessageSource();
        messages.addMessage("inventory.stale-notice", Locale.getDefault(), NOTICE);
        InventoryService dayService = new InventoryService(inventory, enrollmentResolver, messages,
                new InventoryProperties("http://gateway", "/lives", "/summary", Duration.ofSeconds(2),
                        Duration.ofSeconds(30), 100, day, "", ""),
                clock::get);
        when(inventory.fetchEquipSummary(course, student))
                .thenReturn(summary())
                .thenThrow(new InventoryUnavailableException(new IllegalStateException("down")));
        dayService.inventoryFor(course, student);

        clock.addAndGet(day.minusMinutes(1).toNanos());
        InventoryView almostADayLater = dayService.inventoryFor(course, student);
        assertThat(almostADayLater.stale()).isTrue();
        assertThat(almostADayLater.notice()).isEqualTo(NOTICE);
        assertThat(almostADayLater.freeLives()).isEqualTo(1);

        clock.addAndGet(Duration.ofMinutes(1).toNanos());
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> dayService.inventoryFor(course, student))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("El último dato de un alumno no se muestra a otro alumno")
    void lastKnownIsNotSharedBetweenStudents() {
        UUID other = UUID.randomUUID();
        when(enrollmentResolver.requireEnrolled(course, other)).thenReturn(enrolled());
        when(inventory.fetchEquipSummary(course, student)).thenReturn(summary());
        when(inventory.fetchEquipSummary(course, other))
                .thenThrow(new InventoryUnavailableException(new IllegalStateException("down")));
        service.inventoryFor(course, student);

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.inventoryFor(course, other));
    }

    @Test
    void anotherOrganizationCannotUseTheLastKnownInventoryDuringAnOutage() {
        when(inventory.fetchEquipSummary(course, student)).thenReturn(summary())
                .thenThrow(new InventoryUnavailableException(new IllegalStateException("down")));
        service.inventoryFor(course, student);

        assertThatExceptionOfType(ApiException.class).isThrownBy(() ->
                OrganizationContext.withOrganization(UUID.randomUUID(), () -> service.inventoryFor(course, student)))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(service.inventoryFor(course, student).stale()).isTrue();
    }

    @Test
    void eachOrganizationKeepsItsOwnLastKnownInventory() {
        UUID otherOrganization = UUID.randomUUID();
        EquipSummary other = new EquipSummary(course, student, 9, 0, BigDecimal.ZERO,
                List.of(), Instant.parse("2026-09-26T12:00:00Z"));
        when(inventory.fetchEquipSummary(course, student)).thenReturn(summary(), other)
                .thenThrow(new InventoryUnavailableException(new IllegalStateException("down")));
        service.inventoryFor(course, student);
        OrganizationContext.withOrganization(otherOrganization, () -> service.inventoryFor(course, student));

        assertThat(service.inventoryFor(course, student).freeLives()).isEqualTo(1);
        InventoryView otherFallback = OrganizationContext.withOrganization(otherOrganization,
                () -> service.inventoryFor(course, student));
        assertThat(otherFallback.freeLives()).isEqualTo(9);
        assertThat(otherFallback.stale()).isTrue();
    }

    @Test
    @DisplayName("Un alumno no inscripto recibe 403 y no se consulta a Accounting")
    void notEnrolledIsForbidden() {
        UUID stranger = UUID.randomUUID();
        when(enrollmentResolver.requireEnrolled(course, stranger))
                .thenThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", course));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.inventoryFor(course, stranger))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(inventory, never()).fetchEquipSummary(any(), any());
    }

    /** @return inscripción activa */
    private StudentCourseEntity enrolled() {
        StudentCourseEntity entity = new StudentCourseEntity();
        entity.setCourseCohortId(course);
        entity.setStudentId(student);
        entity.setActive(true);
        return entity;
    }

    /** @return resumen con 2 vidas (1 reservada) y un boost disponible */
    private EquipSummary summary() {
        InventoryItem boost = new InventoryItem(UUID.randomUUID(), "BOOST-007", "Doble puntos", "BOOST",
                "SCORE_MULTIPLIER", "PRACTICAL_ONLY", "AVAILABLE", 1, 1, null, null);
        return new EquipSummary(course, student, 2, 1, new BigDecimal("850.00"), List.of(boost),
                Instant.parse("2026-09-26T12:00:00Z"));
    }
}
