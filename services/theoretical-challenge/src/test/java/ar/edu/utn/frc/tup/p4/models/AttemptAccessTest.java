package ar.edu.utn.frc.tup.p4.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU65, HU102 - Casos borde del intento resuelto del alumno: limites del plazo,
 * tabla de verdad de on_time_limit y semantica del record.
 */
class AttemptAccessTest {

    private static final Instant CLOSES_AT = Instant.parse("2026-11-05T12:00:00Z");
    private static final UUID CONTENT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ATTEMPT = UUID.fromString("00000000-0000-0000-0000-000000000002");

    private static AttemptAccess access(final Instant closesAt, final OnTimeLimit onTimeLimit) {
        return new AttemptAccess("student", CONTENT, ATTEMPT, closesAt, onTimeLimit);
    }

    @Nested
    @DisplayName("isOpenAt")
    class IsOpenAt {

        @Test
        @DisplayName("abierto un nanosegundo antes del plazo")
        void justBefore() {
            assertThat(access(CLOSES_AT, null).isOpenAt(CLOSES_AT.minusNanos(1))).isTrue();
        }

        @Test
        @DisplayName("cerrado justo en el plazo")
        void atDeadline() {
            assertThat(access(CLOSES_AT, null).isOpenAt(CLOSES_AT)).isFalse();
        }

        @Test
        @DisplayName("cerrado un nanosegundo despues del plazo")
        void justAfter() {
            assertThat(access(CLOSES_AT, null).isOpenAt(CLOSES_AT.plusNanos(1))).isFalse();
        }

        @Test
        @DisplayName("sin plazo siempre esta abierto, aun en los extremos")
        void noDeadline() {
            final AttemptAccess access = access(null, OnTimeLimit.CLOSE);
            assertThat(access.isOpenAt(Instant.MIN)).isTrue();
            assertThat(access.isOpenAt(Instant.EPOCH)).isTrue();
            assertThat(access.isOpenAt(Instant.MAX)).isTrue();
        }

        @Test
        @DisplayName("un plazo Instant.MIN nunca esta abierto")
        void minDeadline() {
            assertThat(access(Instant.MIN, null).isOpenAt(Instant.MIN)).isFalse();
            assertThat(access(Instant.MIN, null).isOpenAt(Instant.EPOCH)).isFalse();
        }

        @Test
        @DisplayName("un plazo Instant.MAX esta abierto hasta MAX")
        void maxDeadline() {
            assertThat(access(Instant.MAX, null).isOpenAt(Instant.MAX.minusNanos(1))).isTrue();
            assertThat(access(Instant.MAX, null).isOpenAt(Instant.MAX)).isFalse();
        }

        @Test
        @DisplayName("estar abierto no depende de on_time_limit")
        void independentOfAction() {
            for (final OnTimeLimit action : OnTimeLimit.values()) {
                assertThat(access(CLOSES_AT, action).isOpenAt(CLOSES_AT)).isFalse();
                assertThat(access(CLOSES_AT, action).isOpenAt(CLOSES_AT.minusSeconds(1))).isTrue();
            }
        }

        @Test
        @DisplayName("la respuesta es estable en llamadas repetidas")
        void stable() {
            final AttemptAccess access = access(CLOSES_AT, null);
            final Instant now = CLOSES_AT.minus(Duration.ofMinutes(5));
            for (int i = 0; i < 100; i++) {
                assertThat(access.isOpenAt(now)).isTrue();
            }
        }
    }

    @Nested
    @DisplayName("acceptsSubmissionAt")
    class AcceptsSubmission {

        @ParameterizedTest(name = "antes del plazo toda accion acepta: {0}")
        @EnumSource(OnTimeLimit.class)
        @NullSource
        void beforeDeadline(final OnTimeLimit action) {
            assertThat(access(CLOSES_AT, action).acceptsSubmissionAt(CLOSES_AT.minusMillis(1))).isTrue();
        }

        @Test
        @DisplayName("despues del plazo: SUBMIT rechaza")
        void submit() {
            assertThat(access(CLOSES_AT, OnTimeLimit.SUBMIT).acceptsSubmissionAt(CLOSES_AT)).isFalse();
        }

        @Test
        @DisplayName("despues del plazo: CLOSE rechaza")
        void close() {
            assertThat(access(CLOSES_AT, OnTimeLimit.CLOSE).acceptsSubmissionAt(CLOSES_AT.plusSeconds(1))).isFalse();
        }

        @Test
        @DisplayName("despues del plazo: MARK_LATE acepta")
        void markLate() {
            assertThat(access(CLOSES_AT, OnTimeLimit.MARK_LATE).acceptsSubmissionAt(CLOSES_AT.plusSeconds(1)))
                    .isTrue();
        }

        @Test
        @DisplayName("despues del plazo: sin accion (previo a HU102) acepta")
        void legacy() {
            assertThat(access(CLOSES_AT, null).acceptsSubmissionAt(Instant.MAX)).isTrue();
        }

        @ParameterizedTest(name = "sin plazo toda accion acepta: {0}")
        @EnumSource(OnTimeLimit.class)
        @NullSource
        void noDeadline(final OnTimeLimit action) {
            assertThat(access(null, action).acceptsSubmissionAt(Instant.MAX)).isTrue();
        }

        @ParameterizedTest(name = "aceptar la entrega no reabre el borrador despues del plazo: {0}")
        @EnumSource(OnTimeLimit.class)
        @NullSource
        void submissionDoesNotReopen(final OnTimeLimit action) {
            final AttemptAccess access = access(CLOSES_AT, action);
            assertThat(access.isOpenAt(CLOSES_AT)).isFalse();
        }

        @ParameterizedTest(name = "abierto implica que admite entrega: {0}")
        @EnumSource(OnTimeLimit.class)
        @NullSource
        void openImpliesSubmittable(final OnTimeLimit action) {
            final AttemptAccess access = access(CLOSES_AT, action);
            for (final Instant now : new Instant[]{Instant.EPOCH, CLOSES_AT.minusNanos(1), CLOSES_AT, Instant.MAX}) {
                if (access.isOpenAt(now)) {
                    assertThat(access.acceptsSubmissionAt(now)).isTrue();
                }
            }
        }
    }

    @Nested
    @DisplayName("semantica del record")
    class RecordSemantics {

        @Test
        @DisplayName("el constructor de 4 argumentos deja on_time_limit nulo")
        void legacyConstructor() {
            final AttemptAccess legacy = new AttemptAccess("student", CONTENT, ATTEMPT, CLOSES_AT);
            assertThat(legacy.onTimeLimit()).isNull();
            assertThat(legacy).isEqualTo(access(CLOSES_AT, null));
        }

        @Test
        @DisplayName("campos iguales dan records y hash iguales")
        void equality() {
            assertThat(access(CLOSES_AT, OnTimeLimit.SUBMIT))
                    .isEqualTo(access(CLOSES_AT, OnTimeLimit.SUBMIT))
                    .hasSameHashCodeAs(access(CLOSES_AT, OnTimeLimit.SUBMIT));
        }

        @Test
        @DisplayName("otra accion da otro record")
        void differentAction() {
            assertThat(access(CLOSES_AT, OnTimeLimit.SUBMIT)).isNotEqualTo(access(CLOSES_AT, OnTimeLimit.CLOSE));
        }

        @Test
        @DisplayName("otro plazo da otro record")
        void differentDeadline() {
            assertThat(access(CLOSES_AT, null)).isNotEqualTo(access(CLOSES_AT.plusNanos(1), null));
            assertThat(access(CLOSES_AT, null)).isNotEqualTo(access(null, null));
        }

        @Test
        @DisplayName("otro alumno da otro record")
        void differentStudent() {
            assertThat(new AttemptAccess("a", CONTENT, ATTEMPT, null))
                    .isNotEqualTo(new AttemptAccess("b", CONTENT, ATTEMPT, null));
        }

        @Test
        @DisplayName("el record en si admite todos los campos nulos")
        void allNull() {
            final AttemptAccess empty = new AttemptAccess(null, null, null, null, null);
            assertThat(empty.isOpenAt(Instant.EPOCH)).isTrue();
            assertThat(empty.acceptsSubmissionAt(Instant.EPOCH)).isTrue();
        }

        @Test
        @DisplayName("toString muestra los campos para los logs")
        void toStringHasFields() {
            assertThat(access(CLOSES_AT, OnTimeLimit.MARK_LATE).toString())
                    .contains("student", CONTENT.toString(), ATTEMPT.toString(), "MARK_LATE");
        }
    }
}
