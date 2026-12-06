package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.AttemptAccess;
import ar.edu.utn.frc.tup.p4.models.OnTimeLimit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU102 - Casos borde del plazo del intento aplicado a escrituras y entregas del alumno.
 *
 * <p>Nivel unidad, sin contexto de Spring: el instante limite exacto (sin tolerancia, H-23), el plazo
 * ausente y cada {@link OnTimeLimit} despues del plazo.</p>
 */
class AttemptDeadlineTest {

    private static final Instant CLOSES_AT = Instant.parse("2026-11-05T12:00:00Z");
    private static final Instant ONE_NANO_BEFORE = CLOSES_AT.minusNanos(1);
    private static final Instant ONE_NANO_AFTER = CLOSES_AT.plusNanos(1);

    private static AttemptAccess attempt(final Instant closesAt, final OnTimeLimit onTimeLimit) {
        return new AttemptAccess("student-1", UUID.randomUUID(), UUID.randomUUID(), closesAt, onTimeLimit);
    }

    private static void assertDeadlinePassed(final Runnable call) {
        assertThatThrownBy(call::run)
                .isInstanceOf(TheoryException.class)
                .satisfies(error -> assertThat(((TheoryException) error).code())
                        .isEqualTo(TheoryErrorCode.THEORY_ATTEMPT_DEADLINE_PASSED));
    }

    @Test
    @DisplayName("es una clase utilitaria no instanciable")
    void isUtilityClass() throws Exception {
        assertThat(Modifier.isFinal(AttemptDeadline.class.getModifiers())).isTrue();
        final Constructor<AttemptDeadline> constructor = AttemptDeadline.class.getDeclaredConstructor();
        assertThat(Modifier.isPrivate(constructor.getModifiers())).isTrue();
        constructor.setAccessible(true);
        assertThat(constructor.newInstance()).isNotNull();
    }

    @Test
    @DisplayName("los dos mensajes del 409 son distintos y estables")
    void messagesAreStable() {
        assertThat(AttemptDeadline.PASSED).isEqualTo("el plazo del intento ya paso");
        assertThat(AttemptDeadline.CLOSED_BY_ENGINE).isEqualTo("el motor cerro el intento sin entrega");
        assertThat(AttemptDeadline.PASSED).isNotEqualTo(AttemptDeadline.CLOSED_BY_ENGINE);
    }

    @Nested
    @DisplayName("requireWritable")
    class RequireWritable {

        @Test
        @DisplayName("admite escribir un nanosegundo antes del plazo")
        void allowsJustBefore() {
            assertThatCode(() -> AttemptDeadline.requireWritable(attempt(CLOSES_AT, null), ONE_NANO_BEFORE))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("rechaza escribir justo en el plazo (sin tolerancia)")
        void rejectsAtExactInstant() {
            assertDeadlinePassed(() -> AttemptDeadline.requireWritable(attempt(CLOSES_AT, null), CLOSES_AT));
        }

        @Test
        @DisplayName("rechaza escribir un nanosegundo despues del plazo")
        void rejectsJustAfter() {
            assertDeadlinePassed(() -> AttemptDeadline.requireWritable(attempt(CLOSES_AT, null), ONE_NANO_AFTER));
        }

        @ParameterizedTest(name = "rechaza despues del plazo aun con on_time_limit={0}")
        @EnumSource(OnTimeLimit.class)
        @NullSource
        void rejectsAfterDeadlineWhateverTheAction(final OnTimeLimit onTimeLimit) {
            assertDeadlinePassed(() ->
                    AttemptDeadline.requireWritable(attempt(CLOSES_AT, onTimeLimit), ONE_NANO_AFTER));
        }

        @ParameterizedTest(name = "sin plazo admite cualquier escritura, on_time_limit={0}")
        @EnumSource(OnTimeLimit.class)
        @NullSource
        void allowsWithoutDeadline(final OnTimeLimit onTimeLimit) {
            assertThatCode(() -> AttemptDeadline.requireWritable(attempt(null, onTimeLimit), Instant.MAX))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("admite escribir en el epoch si el plazo esta lejos")
        void allowsAtEpoch() {
            assertThatCode(() -> AttemptDeadline.requireWritable(attempt(CLOSES_AT, null), Instant.EPOCH))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("rechaza si el plazo es Instant.MIN")
        void rejectsWithMinDeadline() {
            assertDeadlinePassed(() -> AttemptDeadline.requireWritable(attempt(Instant.MIN, null), Instant.EPOCH));
        }

        @Test
        @DisplayName("admite si el plazo es Instant.MAX")
        void allowsWithMaxDeadline() {
            assertThatCode(() -> AttemptDeadline.requireWritable(attempt(Instant.MAX, null), CLOSES_AT))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("el constructor viejo de 4 argumentos equivale a on_time_limit=null")
        void legacyConstructor() {
            final AttemptAccess legacy = new AttemptAccess("s", UUID.randomUUID(), UUID.randomUUID(), CLOSES_AT);
            assertThat(legacy.onTimeLimit()).isNull();
            assertDeadlinePassed(() -> AttemptDeadline.requireWritable(legacy, CLOSES_AT));
        }

        @Test
        @DisplayName("cada rechazo es una excepcion nueva")
        void freshExceptionEachTime() {
            final AttemptAccess closed = attempt(CLOSES_AT, null);
            final Throwable first = catchThrowable(() -> AttemptDeadline.requireWritable(closed, CLOSES_AT));
            final Throwable second = catchThrowable(() -> AttemptDeadline.requireWritable(closed, CLOSES_AT));
            assertThat(first).isNotNull().isNotSameAs(second);
        }

        @Test
        @DisplayName("falla enseguida con un intento nulo")
        void nullAttempt() {
            assertThatThrownBy(() -> AttemptDeadline.requireWritable(null, CLOSES_AT))
                    .isInstanceOf(NullPointerException.class);
        }

        @Test
        @DisplayName("falla enseguida con un instante nulo si hay plazo")
        void nullNow() {
            assertThatThrownBy(() -> AttemptDeadline.requireWritable(attempt(CLOSES_AT, null), null))
                    .isInstanceOf(NullPointerException.class);
        }

        @Test
        @DisplayName("un instante nulo se ignora si no hay plazo")
        void nullNowWithoutDeadline() {
            assertThatCode(() -> AttemptDeadline.requireWritable(attempt(null, null), null))
                    .doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("requireSubmittable")
    class RequireSubmittable {

        @ParameterizedTest(name = "admite la entrega antes del plazo, on_time_limit={0}")
        @EnumSource(OnTimeLimit.class)
        @NullSource
        void allowsBeforeDeadline(final OnTimeLimit onTimeLimit) {
            assertThatCode(() ->
                    AttemptDeadline.requireSubmittable(attempt(CLOSES_AT, onTimeLimit), ONE_NANO_BEFORE))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("MARK_LATE acepta la entrega tarde justo en el plazo")
        void markLateAtDeadline() {
            assertThatCode(() ->
                    AttemptDeadline.requireSubmittable(attempt(CLOSES_AT, OnTimeLimit.MARK_LATE), CLOSES_AT))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("MARK_LATE acepta una entrega con anos de atraso")
        void markLateMuchLater() {
            assertThatCode(() -> AttemptDeadline.requireSubmittable(
                    attempt(CLOSES_AT, OnTimeLimit.MARK_LATE), CLOSES_AT.plusSeconds(10L * 365 * 24 * 3600)))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("sin on_time_limit se mantiene lo previo a HU102: se acepta la entrega tarde")
        void legacyAcceptsLate() {
            assertThatCode(() -> AttemptDeadline.requireSubmittable(attempt(CLOSES_AT, null), ONE_NANO_AFTER))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("SUBMIT rechaza al alumno justo en el plazo (entrega el motor)")
        void submitRejectsAtDeadline() {
            assertDeadlinePassed(() ->
                    AttemptDeadline.requireSubmittable(attempt(CLOSES_AT, OnTimeLimit.SUBMIT), CLOSES_AT));
        }

        @Test
        @DisplayName("CLOSE rechaza al alumno despues del plazo")
        void closeRejectsAfter() {
            assertDeadlinePassed(() ->
                    AttemptDeadline.requireSubmittable(attempt(CLOSES_AT, OnTimeLimit.CLOSE), ONE_NANO_AFTER));
        }

        @ParameterizedTest(name = "sin plazo toda accion acepta, on_time_limit={0}")
        @EnumSource(OnTimeLimit.class)
        @NullSource
        void allowsWithoutDeadline(final OnTimeLimit onTimeLimit) {
            assertThatCode(() -> AttemptDeadline.requireSubmittable(attempt(null, onTimeLimit), Instant.MAX))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("un intento que admite entrega tarde sigue sin admitir escritura (borrador congelado)")
        void lateSubmitButNoWrite() {
            final AttemptAccess late = attempt(CLOSES_AT, OnTimeLimit.MARK_LATE);
            assertThatCode(() -> AttemptDeadline.requireSubmittable(late, ONE_NANO_AFTER))
                    .doesNotThrowAnyException();
            assertDeadlinePassed(() -> AttemptDeadline.requireWritable(late, ONE_NANO_AFTER));
        }

        @Test
        @DisplayName("falla enseguida con un intento nulo")
        void nullAttempt() {
            assertThatThrownBy(() -> AttemptDeadline.requireSubmittable(null, CLOSES_AT))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    private static Throwable catchThrowable(final Runnable call) {
        try {
            call.run();
            return null;
        } catch (RuntimeException e) {
            return e;
        }
    }
}
