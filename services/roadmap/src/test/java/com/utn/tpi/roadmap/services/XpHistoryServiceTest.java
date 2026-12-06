package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Historial de XP: acota la página, rechaza órdenes desconocidos y siempre
 * termina con un desempate estable por id.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class XpHistoryServiceTest {

    /** Cohorte del escenario. */
    private static final UUID COHORT = UUID.randomUUID();

    /** Alumno del escenario. */
    private static final UUID STUDENT = UUID.randomUUID();

    /** Movimientos de XP, simulados. */
    @Mock
    private XpMovementRepository movements;

    /** Servicio bajo prueba. */
    @InjectMocks
    private XpHistoryService service;

    @BeforeEach
    void emptyHistory() {
        when(movements.findAll(ArgumentMatchers.<Specification<XpMovementEntity>>any(), any(Pageable.class)))
                .thenReturn(Page.empty());
    }

    private Pageable requested(Pageable pageable) {
        service.historyOf(COHORT, STUDENT, pageable);
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(movements).findAll(ArgumentMatchers.<Specification<XpMovementEntity>>any(), captor.capture());
        return captor.getValue();
    }

    @ParameterizedTest
    @CsvSource({"1, 1", "20, 20", "200, 200", "201, 200", "5000, 200"})
    @DisplayName("acota el tamaño de página a 200")
    void boundsThePageSize(int size, int expected) {
        assertThat(requested(PageRequest.of(0, size)).getPageSize()).isEqualTo(expected);
    }

    @Test
    @DisplayName("sin orden usa recordedAt DESC con desempate por id DESC")
    void defaultsToRecordedAtThenId() {
        assertThat(requested(PageRequest.of(0, 20)).getSort())
                .isEqualTo(Sort.by(Sort.Order.desc("recordedAt"), Sort.Order.desc("id")));
    }

    @Test
    @DisplayName("agrega el desempate por id a un orden pedido")
    void appendsTheIdTieBreaker() {
        assertThat(requested(PageRequest.of(0, 20, Sort.by(Sort.Order.asc("xp")))).getSort())
                .isEqualTo(Sort.by(Sort.Order.asc("xp"), Sort.Order.desc("id")));
    }

    @Test
    @DisplayName("respeta un orden que ya incluye id")
    void keepsARequestedIdOrder() {
        assertThat(requested(PageRequest.of(0, 20, Sort.by(Sort.Order.asc("id")))).getSort())
                .isEqualTo(Sort.by(Sort.Order.asc("id")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"recordedAt", "xp", "resultRevision", "id"})
    @DisplayName("admite los campos de orden publicados")
    void acceptsTheSortableFields(String field) {
        assertThat(requested(PageRequest.of(0, 20, Sort.by(field))).getSort().getOrderFor(field)).isNotNull();
    }

    @Test
    @DisplayName("un campo de orden desconocido es 400 y no llega al repositorio")
    void unknownSortIsBadRequest() {
        Pageable unknown = PageRequest.of(0, 20, Sort.by("studentId"));

        assertThatThrownBy(() -> service.historyOf(COHORT, STUDENT, unknown))
                .isInstanceOfSatisfying(ApiException.class, e ->
                        assertThat(e.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value()));

        verifyNoInteractions(movements);
    }

    @ParameterizedTest
    @CsvSource({"2026-10-01T00:00:00Z, 2026-09-01T00:00:00Z", "2026-10-01T00:00:00Z, 2026-10-01T00:00:00Z"})
    @DisplayName("un período con from igual o posterior a to es 400 y no llega al repositorio")
    void periodStartingAtOrAfterItsEndIsBadRequest(OffsetDateTime from, OffsetDateTime to) {
        Pageable page = PageRequest.of(0, 20);

        assertThatThrownBy(() -> service.historyOf(COHORT, STUDENT, from, to, page))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value());
                    assertThat(e.getMessageKey()).isEqualTo("xp-history.range-invalid");
                });

        verifyNoInteractions(movements);
    }

    @Test
    @DisplayName("acepta un período abierto por un extremo o por ambos")
    void acceptsOpenEndedPeriods() {
        OffsetDateTime from = OffsetDateTime.parse("2026-09-01T00:00:00Z");
        OffsetDateTime to = OffsetDateTime.parse("2026-10-01T00:00:00Z");
        Pageable page = PageRequest.of(0, 20);

        service.historyOf(COHORT, STUDENT, from, null, page);
        service.historyOf(COHORT, STUDENT, null, to, page);
        service.historyOf(COHORT, STUDENT, from, to, page);
        service.historyOf(COHORT, STUDENT, null, null, page);

        verify(movements, times(4)).findAll(ArgumentMatchers.<Specification<XpMovementEntity>>any(),
                any(Pageable.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"+999999-01-01T00:00:00Z", "-999999-01-01T00:00:00Z"})
    @DisplayName("rechaza extremos que PostgreSQL no puede consultar con un 400")
    void rejectsTimestampsOutsideSupportedRange(String rawBound) {
        OffsetDateTime bound = OffsetDateTime.parse(rawBound);

        assertThatThrownBy(() -> service.historyOf(COHORT, STUDENT, bound, null, PageRequest.of(0, 20)))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value());
                    assertThat(e.getArgs()).containsExactly(bound, null);
                });

        verifyNoInteractions(movements);
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
        "null, +999999-01-01T00:00:00Z",
        "null, -999999-01-01T00:00:00Z",
        "2026-01-01T00:00:00Z, +999999-01-01T00:00:00Z"})
    @DisplayName("rechaza un extremo to fuera de rango, con from nulo o válido")
    void rejectsAnOutOfRangeEnd(String rawFrom, String rawTo) {
        OffsetDateTime from = rawFrom == null ? null : OffsetDateTime.parse(rawFrom);
        OffsetDateTime to = OffsetDateTime.parse(rawTo);

        assertThatThrownBy(() -> service.historyOf(COHORT, STUDENT, from, to, PageRequest.of(0, 20)))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value());
                    assertThat(e.getMessageKey()).isEqualTo("xp-history.range-invalid");
                    assertThat(e.getArgs()).containsExactly(from, to);
                });

        verifyNoInteractions(movements);
    }

    @ParameterizedTest
    @ValueSource(strings = {"9999-12-31T22:00:00-03:00", "0001-01-01T00:00:00+03:00"})
    @DisplayName("el rango de años se mide en UTC y no sobre el offset recibido")
    void theSupportedRangeIsMeasuredInUtc(String rawBound) {
        OffsetDateTime bound = OffsetDateTime.parse(rawBound);

        assertThatThrownBy(() -> service.historyOf(COHORT, STUDENT, null, bound, PageRequest.of(0, 20)))
                .isInstanceOfSatisfying(ApiException.class, e ->
                        assertThat(e.getMessageKey()).isEqualTo("xp-history.range-invalid"));
        assertThatThrownBy(() -> service.historyOf(COHORT, STUDENT, bound, null, PageRequest.of(0, 20)))
                .isInstanceOfSatisfying(ApiException.class, e ->
                        assertThat(e.getMessageKey()).isEqualTo("xp-history.range-invalid"));

        verifyNoInteractions(movements);
    }

    @Test
    @DisplayName("acepta los extremos exactos del rango 0001..9999 en UTC")
    void acceptsTheExactLimitsOfTheSupportedRange() {
        OffsetDateTime from = OffsetDateTime.parse("0001-01-01T00:00:00Z");
        OffsetDateTime to = OffsetDateTime.parse("9999-12-31T23:59:59.999999999Z");

        service.historyOf(COHORT, STUDENT, from, to, PageRequest.of(0, 20));

        verify(movements).findAll(ArgumentMatchers.<Specification<XpMovementEntity>>any(), any(Pageable.class));
    }

    @Test
    @DisplayName("conserva el offset original en los parámetros del error")
    void invalidRangeErrorKeepsTheOriginalOffsets() {
        OffsetDateTime from = OffsetDateTime.parse("2026-10-01T00:00:00-03:00");
        OffsetDateTime to = OffsetDateTime.parse("2026-10-01T00:00:00-03:00");

        assertThatThrownBy(() -> service.historyOf(COHORT, STUDENT, from, to, PageRequest.of(0, 20)))
                .isInstanceOfSatisfying(ApiException.class, e ->
                        assertThat(e.getArgs()).containsExactly(from, to));
    }
}
