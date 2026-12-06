package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.TimeLimitSubmitSweepSettings;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.IntStream;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.junit.jupiter.api.Nested;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU107-CA1 - Tests unitarios de {@link TimeLimitSubmitSweep} (HU102).
 *
 * <p>El barrido usa su entrada local ({@code expireOverdue(id, cutoff)}), cuenta solo
 * lo que cerro de verdad y un intento que falla no frena al resto del lote.</p>
 */
@ExtendWith(MockitoExtension.class)
class TimeLimitSubmitSweepTest {

    /** Instante fijo del barrido. */
    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");

    /** Donde se buscan los intentos vencidos. */
    @Mock
    private DraftAttemptRepository drafts;

    /** El cierre. */
    @Mock
    private EvaluationService evaluations;

    @Mock
    private TenantJobOrganizations organizations;

    /** Servicio bajo prueba. */
    private TimeLimitSubmitSweep sweep;

    @BeforeEach
    void setUp() {
        sweep = new TimeLimitSubmitSweep(drafts, evaluations, Clock.fixed(NOW, ZoneOffset.UTC),
                new TimeLimitSubmitSweepSettings(Duration.ofMinutes(5), 20), organizations);
        when(organizations.findAll()).thenReturn(List.of(TestOrganizations.PRIMARY));
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: el barrido busca los vencidos hace mas de la espera, en un lote del tamano configurado")
    void closeOverdue_looksForTheAttemptsOverdueBeyondTheGraceInOneBatch() {
        when(drafts.findSubmitOverdue(any(UUID.class), any(), any(), any())).thenReturn(List.of());

        assertThat(sweep.closeOverdue()).isZero();

        final ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(drafts).findSubmitOverdue(eq(TestOrganizations.PRIMARY), eq(Instant.parse("2026-10-20T11:55:00Z")),
                eq(TimeLimitSubmitSweep.FIRST), page.capture());
        assertThat(page.getValue().getPageNumber()).isZero();
        assertThat(page.getValue().getPageSize()).isEqualTo(20);
        verify(evaluations, never()).expireOverdue(any(), any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: solo cuenta los intentos que el cierre devolvio como cerrados")
    void closeOverdue_countsOnlyTheAttemptsThatWereReallyClosed() {
        final UUID closed = UUID.randomUUID();
        final UUID alreadySubmitted = UUID.randomUUID();
        when(drafts.findSubmitOverdue(any(UUID.class), any(), any(), any())).thenReturn(List.of(closed, alreadySubmitted));
        when(evaluations.expireOverdue(closed, NOW.minusSeconds(300))).thenReturn(true);
        when(evaluations.expireOverdue(alreadySubmitted, NOW.minusSeconds(300))).thenReturn(false);

        assertThat(sweep.closeOverdue()).isEqualTo(1);

        verify(evaluations).expireOverdue(closed, NOW.minusSeconds(300));
        verify(evaluations).expireOverdue(alreadySubmitted, NOW.minusSeconds(300));
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: un intento que falla no frena al resto del lote y no se cuenta")
    void closeOverdue_aFailingAttemptDoesNotStopTheBatch() {
        final UUID broken = UUID.randomUUID();
        final UUID healthy = UUID.randomUUID();
        when(drafts.findSubmitOverdue(any(UUID.class), any(), any(), any())).thenReturn(List.of(broken, healthy));
        when(evaluations.expireOverdue(broken, NOW.minusSeconds(300))).thenThrow(new IllegalStateException("contenido inexistente"));
        when(evaluations.expireOverdue(healthy, NOW.minusSeconds(300))).thenReturn(true);

        assertThat(sweep.closeOverdue()).isEqualTo(1);

        verify(evaluations).expireOverdue(healthy, NOW.minusSeconds(300));
    }
    @Test
    @DisplayName("INF-02: un lote completo fallido no impide cerrar el candidato siguiente, y despues se reintenta")
    void aFullFailedPageDoesNotStarveLaterCandidates() {
        final List<UUID> broken = IntStream.range(0, 20).mapToObj(i -> UUID.randomUUID()).toList();
        final UUID healthy = UUID.randomUUID();
        stubCursor(broken, healthy);
        for (final UUID id : broken) {
            when(evaluations.expireOverdue(id, NOW.minusSeconds(300))).thenThrow(new IllegalStateException("inconsistente"));
        }
        when(evaluations.expireOverdue(healthy, NOW.minusSeconds(300))).thenReturn(true);

        assertThat(sweep.closeOverdue()).isZero();
        assertThat(sweep.closeOverdue()).isOne();
        assertThat(sweep.closeOverdue()).isZero();
        verify(evaluations).expireOverdue(healthy, NOW.minusSeconds(300));
        verify(evaluations, times(2)).expireOverdue(broken.get(0), NOW.minusSeconds(300));
    }

    @Test
    @DisplayName("INF-02 (revision PR #187): un lote completo que expireOverdue rechaza sin error tampoco traba el barrido")
    void aFullRejectedPageDoesNotStarveLaterCandidates() {
        final List<UUID> rejected = IntStream.range(0, 20).mapToObj(i -> UUID.randomUUID()).toList();
        final UUID healthy = UUID.randomUUID();
        stubCursor(rejected, healthy);
        for (final UUID id : rejected) {
            when(evaluations.expireOverdue(id, NOW.minusSeconds(300))).thenReturn(false);
        }
        when(evaluations.expireOverdue(healthy, NOW.minusSeconds(300))).thenReturn(true);

        assertThat(sweep.closeOverdue()).isZero();
        assertThat(sweep.closeOverdue()).isOne();
    }

    /** Desde el principio devuelve el lote trabado, completo; despues de su ultimo id, el sano. */
    private void stubCursor(final List<UUID> stuck, final UUID healthy) {
        when(drafts.findSubmitOverdue(any(), any(), any(), any())).thenAnswer(call ->
                TimeLimitSubmitSweep.FIRST.equals(call.getArgument(2)) ? stuck
                        : stuck.get(stuck.size() - 1).equals(call.getArgument(2)) ? List.of(healthy) : List.of());
    }

    /**
     * HU102 - Casos borde del barrido de resguardo que cierra intentos SUBMIT que el motor no vencio:
     * corte con margen, cursor por organizacion, lotes incompletos y fallas.
     */
    @Nested
    @DisplayName("casos borde")
    class EdgeCases {

        private static final Instant NOW = Instant.parse("2026-11-05T12:00:00Z");
        private static final UUID ORG_A = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000000");
        private static final UUID ORG_B = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000000");


        private TimeLimitSubmitSweep sweep(final Duration grace, final int batch) {
            return new TimeLimitSubmitSweep(drafts, evaluations, Clock.fixed(NOW, ZoneOffset.UTC),
                    new TimeLimitSubmitSweepSettings(grace, batch), organizations);
        }

        private static UUID id(final int n) {
            return new UUID(0L, n);
        }

        private void pending(final UUID org, final UUID after, final List<UUID> ids) {
            when(drafts.findSubmitOverdue(eq(org), any(), eq(after), any())).thenReturn(ids);
        }

        @Nested
        @DisplayName("corte y paginado")
        class Cutoff {

            @Test
            @DisplayName("el corte es ahora menos el margen")
            void cutoffIsNowMinusGrace() {
                when(organizations.findAll()).thenReturn(List.of(ORG_A));
                pending(ORG_A, TimeLimitSubmitSweep.FIRST, List.of());
                sweep(Duration.ofMinutes(2), 10).closeOverdue();
                verify(drafts).findSubmitOverdue(eq(ORG_A), eq(NOW.minus(Duration.ofMinutes(2))),
                        eq(TimeLimitSubmitSweep.FIRST), any());
                assertThat(TimeLimitSubmitSweep.FIRST).isEqualTo(new UUID(0L, 0L));
            }

            @Test
            @DisplayName("con margen cero el corte es ahora")
            void zeroGrace() {
                when(organizations.findAll()).thenReturn(List.of(ORG_A));
                pending(ORG_A, TimeLimitSubmitSweep.FIRST, List.of(id(1)));
                sweep(Duration.ZERO, 10).closeOverdue();
                verify(evaluations).expireOverdue(id(1), NOW);
            }

            @Test
            @DisplayName("pide la primera pagina con el tamano de lote configurado")
            void pageRequest() {
                when(organizations.findAll()).thenReturn(List.of(ORG_A));
                pending(ORG_A, TimeLimitSubmitSweep.FIRST, List.of());
                sweep(Duration.ZERO, 7).closeOverdue();
                final ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
                verify(drafts).findSubmitOverdue(any(), any(), any(), page.capture());
                assertThat(page.getValue().getPageNumber()).isZero();
                assertThat(page.getValue().getPageSize()).isEqualTo(7);
            }
        }

        @Nested
        @DisplayName("cierre")
        class Closing {

            @Test
            @DisplayName("sin organizaciones no cierra ni consulta nada")
            void noOrganizations() {
                when(organizations.findAll()).thenReturn(List.of());
                assertThat(sweep(Duration.ZERO, 10).closeOverdue()).isZero();
                verify(drafts, never()).findSubmitOverdue(any(), any(), any(), any());
            }

            @Test
            @DisplayName("sin pendientes no cierra nada")
            void nothingPending() {
                when(organizations.findAll()).thenReturn(List.of(ORG_A));
                pending(ORG_A, TimeLimitSubmitSweep.FIRST, List.of());
                assertThat(sweep(Duration.ZERO, 10).closeOverdue()).isZero();
                verify(evaluations, never()).expireOverdue(any(), any());
            }

            @Test
            @DisplayName("cuenta solo los intentos que efectivamente cerro")
            void countsOnlyClosed() {
                when(organizations.findAll()).thenReturn(List.of(ORG_A));
                pending(ORG_A, TimeLimitSubmitSweep.FIRST, List.of(id(1), id(2), id(3)));
                when(evaluations.expireOverdue(id(1), NOW)).thenReturn(true);
                when(evaluations.expireOverdue(id(2), NOW)).thenReturn(false);
                when(evaluations.expireOverdue(id(3), NOW)).thenReturn(true);
                assertThat(sweep(Duration.ZERO, 10).closeOverdue()).isEqualTo(2);
            }

            @Test
            @DisplayName("un intento que falla no corta el resto del lote")
            void failureContinues() {
                when(organizations.findAll()).thenReturn(List.of(ORG_A));
                pending(ORG_A, TimeLimitSubmitSweep.FIRST, List.of(id(1), id(2), id(3)));
                when(evaluations.expireOverdue(id(1), NOW)).thenReturn(true);
                when(evaluations.expireOverdue(id(2), NOW)).thenThrow(new IllegalStateException("boom"));
                when(evaluations.expireOverdue(id(3), NOW)).thenReturn(true);
                assertThat(sweep(Duration.ZERO, 10).closeOverdue()).isEqualTo(2);
                verify(evaluations).expireOverdue(id(3), NOW);
            }

            @Test
            @DisplayName("si fallan todos los intentos devuelve cero sin lanzar")
            void allFail() {
                when(organizations.findAll()).thenReturn(List.of(ORG_A));
                pending(ORG_A, TimeLimitSubmitSweep.FIRST, List.of(id(1), id(2)));
                when(evaluations.expireOverdue(any(), any())).thenThrow(new RuntimeException("db down"));
                assertThat(sweep(Duration.ZERO, 10).closeOverdue()).isZero();
            }

            @Test
            @DisplayName("una falla en una organizacion no corta la siguiente")
            void failureAcrossOrganizations() {
                when(organizations.findAll()).thenReturn(List.of(ORG_A, ORG_B));
                pending(ORG_A, TimeLimitSubmitSweep.FIRST, List.of(id(1)));
                pending(ORG_B, TimeLimitSubmitSweep.FIRST, List.of(id(2)));
                when(evaluations.expireOverdue(id(1), NOW)).thenThrow(new RuntimeException("x"));
                when(evaluations.expireOverdue(id(2), NOW)).thenReturn(true);
                assertThat(sweep(Duration.ZERO, 10).closeOverdue()).isEqualTo(1);
            }

            @Test
            @DisplayName("un Error no se traga")
            void errorPropagates() {
                when(organizations.findAll()).thenReturn(List.of(ORG_A));
                pending(ORG_A, TimeLimitSubmitSweep.FIRST, List.of(id(1)));
                when(evaluations.expireOverdue(id(1), NOW)).thenThrow(new OutOfMemoryError("fake"));
                assertThatThrownBy(() -> sweep(Duration.ZERO, 10).closeOverdue()).isInstanceOf(OutOfMemoryError.class);
            }

            @Test
            @DisplayName("suma los intentos cerrados de todas las organizaciones")
            void sumsAcrossOrganizations() {
                when(organizations.findAll()).thenReturn(List.of(ORG_A, ORG_B));
                pending(ORG_A, TimeLimitSubmitSweep.FIRST, List.of(id(1), id(2)));
                pending(ORG_B, TimeLimitSubmitSweep.FIRST, List.of(id(3)));
                when(evaluations.expireOverdue(any(), any())).thenReturn(true);
                assertThat(sweep(Duration.ZERO, 10).closeOverdue()).isEqualTo(3);
            }
        }

        @Nested
        @DisplayName("cursor")
        class Cursor {

            @Test
            @DisplayName("un lote lleno mueve el cursor a su ultimo id")
            void fullBatchAdvances() {
                when(organizations.findAll()).thenReturn(List.of(ORG_A));
                pending(ORG_A, TimeLimitSubmitSweep.FIRST, List.of(id(1), id(2)));
                pending(ORG_A, id(2), List.of());
                final TimeLimitSubmitSweep sweep = sweep(Duration.ZERO, 2);
                sweep.closeOverdue();
                sweep.closeOverdue();
                verify(drafts).findSubmitOverdue(eq(ORG_A), any(), eq(id(2)), any());
            }

            @Test
            @DisplayName("un lote incompleto vuelve el cursor al principio")
            void partialBatchResets() {
                when(organizations.findAll()).thenReturn(List.of(ORG_A));
                pending(ORG_A, TimeLimitSubmitSweep.FIRST, List.of(id(1)));
                final TimeLimitSubmitSweep sweep = sweep(Duration.ZERO, 2);
                sweep.closeOverdue();
                sweep.closeOverdue();
                verify(drafts, times(2)).findSubmitOverdue(eq(ORG_A), any(), eq(TimeLimitSubmitSweep.FIRST), any());
            }

            @Test
            @DisplayName("un lote vacio despues de uno lleno vuelve al principio")
            void wrapsAround() {
                when(organizations.findAll()).thenReturn(List.of(ORG_A));
                pending(ORG_A, TimeLimitSubmitSweep.FIRST, List.of(id(1)));
                pending(ORG_A, id(1), List.of());
                final TimeLimitSubmitSweep sweep = sweep(Duration.ZERO, 1);
                sweep.closeOverdue();
                sweep.closeOverdue();
                sweep.closeOverdue();
                verify(drafts, times(2)).findSubmitOverdue(eq(ORG_A), any(), eq(TimeLimitSubmitSweep.FIRST), any());
                verify(drafts, times(1)).findSubmitOverdue(eq(ORG_A), any(), eq(id(1)), any());
            }

            @Test
            @DisplayName("el cursor avanza aunque fallen todos los intentos del lote lleno")
            void advancesPastFailures() {
                when(organizations.findAll()).thenReturn(List.of(ORG_A));
                pending(ORG_A, TimeLimitSubmitSweep.FIRST, List.of(id(1), id(2)));
                pending(ORG_A, id(2), List.of());
                when(evaluations.expireOverdue(any(), any())).thenThrow(new RuntimeException("x"));
                final TimeLimitSubmitSweep sweep = sweep(Duration.ZERO, 2);
                sweep.closeOverdue();
                sweep.closeOverdue();
                verify(drafts).findSubmitOverdue(eq(ORG_A), any(), eq(id(2)), any());
            }

            @Test
            @DisplayName("cada organizacion tiene su propio cursor")
            void perOrganization() {
                when(organizations.findAll()).thenReturn(List.of(ORG_A, ORG_B));
                pending(ORG_A, TimeLimitSubmitSweep.FIRST, List.of(id(1)));
                pending(ORG_A, id(1), List.of());
                pending(ORG_B, TimeLimitSubmitSweep.FIRST, List.of());
                final TimeLimitSubmitSweep sweep = sweep(Duration.ZERO, 1);
                sweep.closeOverdue();
                sweep.closeOverdue();
                verify(drafts).findSubmitOverdue(eq(ORG_A), any(), eq(id(1)), any());
                verify(drafts, times(2)).findSubmitOverdue(eq(ORG_B), any(), eq(TimeLimitSubmitSweep.FIRST), any());
            }

            @Test
            @DisplayName("una organizacion que desaparece y vuelve arranca desde el principio")
            void droppedOrganizationForgetsCursor() {
                when(organizations.findAll()).thenReturn(List.of(ORG_A), List.of(), List.of(ORG_A));
                pending(ORG_A, TimeLimitSubmitSweep.FIRST, List.of(id(1)));
                final TimeLimitSubmitSweep sweep = sweep(Duration.ZERO, 1);
                sweep.closeOverdue();
                sweep.closeOverdue();
                sweep.closeOverdue();
                verify(drafts, times(2)).findSubmitOverdue(eq(ORG_A), any(), eq(TimeLimitSubmitSweep.FIRST), any());
                verify(drafts, never()).findSubmitOverdue(eq(ORG_A), any(), eq(id(1)), any());
            }
        }
    }


}
