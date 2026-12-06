package com.utn.tpi.roadmap.services;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** Award failures remain isolated from the already committed reading. */
class StreakActivityBadgeListenerTest {
    @Test
    void confirmedActivityRequestsOnlyStreakEvaluation() {
        BadgeEvaluator badges = mock(BadgeEvaluator.class);
        UUID course = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        new StreakActivityBadgeListener(badges).onRegistered(new ActivityDayEventListener.Registered(student, course));
        verify(badges).awardActivityStreak(course, student);
    }

    @Test
    void awardFailureDoesNotEscapeTheAfterCommitListener() {
        BadgeEvaluator badges = mock(BadgeEvaluator.class);
        UUID course = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        doThrow(new IllegalStateException("unavailable")).when(badges).awardActivityStreak(course, student);
        StreakActivityBadgeListener listener = new StreakActivityBadgeListener(badges);
        assertThatCode(() -> listener.onRegistered(new ActivityDayEventListener.Registered(student, course)))
                .doesNotThrowAnyException();
    }
}
