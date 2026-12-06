package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.events.market.ChestXpCreditPayload;
import com.utn.tpi.roadmap.models.XpSourceType;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.support.StaticMessageSource;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.ChestXpFixtures.credit;
import static com.utn.tpi.roadmap.support.ChestXpFixtures.enrollment;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * #476, DEC-033: el premio de un cofre se asienta tal cual, una sola vez por
 * evento y por orden, suma a {@code total_xp} y evalúa solo las insignias de
 * umbral. Sin matrícula no hay a quién acreditar y el evento va a la DLT.
 */
@ExtendWith(MockitoExtension.class)
class ChestXpCreditServiceTest {

    @Mock
    private StudentCourseRepository studentCourses;

    @Mock
    private XpMovementRepository movements;

    @Mock
    private BadgeEvaluator badgeEvaluator;

    private ChestXpCreditService service;

    private final UUID eventId = UUID.randomUUID();

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private final String orderId = UUID.randomUUID().toString();

    @BeforeEach
    void setUp() {
        StaticMessageSource messages = new StaticMessageSource();
        messages.setUseCodeAsDefaultMessage(true);
        messages.addMessage("error.event.chest-xp-not-enrolled", Locale.getDefault(),
                "Evento {0}: el alumno {1} no tiene matrícula en la cohorte {2}");
        service = new ChestXpCreditService(studentCourses, movements, badgeEvaluator, messages);
    }

    private ChestXpCreditPayload prize(long amount) {
        return credit(student, course, orderId, amount);
    }

    private StudentCourseEntity enrolledWith(long totalXp) {
        StudentCourseEntity state = enrollment(course, student, totalXp);
        when(studentCourses.findWithLockByCourseCohortIdAndStudentId(course, student))
                .thenReturn(Optional.of(state));
        return state;
    }

    @Nested
    @DisplayName("un premio nuevo")
    class NewPrize {

        @Test
        @DisplayName("deja un movimiento MARKET_CHEST con la orden y sin datos de desafío")
        void storesAMarketChestMovement() {
            enrolledWith(0L);

            assertTrue(service.credit(eventId, prize(150L)));

            ArgumentCaptor<XpMovementEntity> saved = ArgumentCaptor.forClass(XpMovementEntity.class);
            verify(movements).saveAndFlush(saved.capture());
            XpMovementEntity row = saved.getValue();
            assertEquals(eventId, row.getEventId());
            assertEquals(XpSourceType.MARKET_CHEST, row.getSourceType());
            assertEquals(orderId, row.getReferenceId());
            assertEquals(150L, row.getXp());
            assertEquals(course, row.getCourseCohortId());
            assertEquals(student, row.getStudentId());
            assertTrue(row.isCountedInCourse());
            assertNull(row.getChallengeId());
            assertNull(row.getRoadmapId());
            assertNull(row.getNodeId());
            assertNull(row.getAttemptId());
            assertNull(row.getScore());
        }

        @Test
        @DisplayName("suma el XP nominal a total_xp, sin multiplicadores")
        void addsTheNominalAmountToTheCourseXp() {
            StudentCourseEntity state = enrolledWith(480L);

            service.credit(eventId, prize(150L));

            assertEquals(630L, state.getTotalXp());
        }

        @Test
        @DisplayName("evalúa las insignias de umbral con el XP ya sumado")
        void evaluatesThresholdBadgesAfterAddingTheXp() {
            enrolledWith(480L);

            service.credit(eventId, prize(20L));

            InOrder order = inOrder(movements, badgeEvaluator);
            order.verify(movements).saveAndFlush(any());
            order.verify(badgeEvaluator).awardXpThresholds(course, student, 500L);
            verify(badgeEvaluator, never()).awardEarned(any(), any(), anyLong(), any(), anyBoolean());
        }

        @Test
        @DisplayName("acepta el máximo de un premio")
        void acceptsTheLargestPrize() {
            StudentCourseEntity state = enrolledWith(0L);

            assertTrue(service.credit(eventId, prize(999_999L)));
            assertEquals(999_999L, state.getTotalXp());
        }
    }

    @Nested
    @DisplayName("idempotencia")
    class Idempotency {

        @Test
        @DisplayName("un event_id ya asentado no vuelve a tomar el lock ni a sumar")
        void aRepeatedEventIsSkippedBeforeTheLock() {
            when(movements.existsByEventId(eventId)).thenReturn(true);

            assertFalse(service.credit(eventId, prize(150L)));

            verifyNoInteractions(studentCourses, badgeEvaluator);
            verify(movements, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("la misma orden con otro event_id no paga dos veces")
        void theSameOrderWithAnotherEventIsSkipped() {
            when(movements.existsBySourceTypeAndReferenceId(XpSourceType.MARKET_CHEST, orderId)).thenReturn(true);

            assertFalse(service.credit(eventId, prize(150L)));

            verifyNoInteractions(studentCourses, badgeEvaluator);
            verify(movements, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("si otra réplica lo asentó mientras esperaba el lock, no suma")
        void aCreditAppliedWhileWaitingForTheLockIsSkipped() {
            StudentCourseEntity state = enrolledWith(100L);
            when(movements.existsByEventId(eventId)).thenReturn(false, true);

            assertFalse(service.credit(eventId, prize(150L)));

            assertEquals(100L, state.getTotalXp());
            verify(movements, never()).saveAndFlush(any());
            verifyNoInteractions(badgeEvaluator);
        }

        @Test
        @DisplayName("si la orden se pagó mientras esperaba el lock, tampoco suma")
        void anOrderPaidWhileWaitingForTheLockIsSkipped() {
            StudentCourseEntity state = enrolledWith(100L);
            when(movements.existsBySourceTypeAndReferenceId(XpSourceType.MARKET_CHEST, orderId))
                    .thenReturn(false, true);

            assertFalse(service.credit(eventId, prize(150L)));

            assertEquals(100L, state.getTotalXp());
            verify(movements, never()).saveAndFlush(any());
        }
    }

    @Nested
    @DisplayName("sin matrícula")
    class WithoutEnrollment {

        @Test
        @DisplayName("lanza NonRetryableEventException para que el evento quede en la DLT")
        void aMissingEnrollmentGoesToTheDlt() {
            when(studentCourses.findWithLockByCourseCohortIdAndStudentId(course, student))
                    .thenReturn(Optional.empty());

            NonRetryableEventException error = assertThrows(NonRetryableEventException.class,
                    () -> service.credit(eventId, prize(150L)));

            assertTrue(error.getMessage().contains(student.toString()));
            assertTrue(error.getMessage().contains(course.toString()));
            verify(movements, never()).saveAndFlush(any());
            verifyNoInteractions(badgeEvaluator);
        }
    }
}
