package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockAttemptDeadlineAdapter;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RecordedAttemptDeadlineAdapterTest {

    private static final Instant CREATED = Instant.parse("2026-10-07T10:00:00Z");
    private static final Instant FROM_MOTOR = Instant.parse("2026-10-07T13:30:00Z");
    private static final Instant MOCKED = CREATED.plus(Duration.ofHours(2));

    private static AttemptEntity attempt(Instant deadline) {
        return AttemptEntity.builder().id("attempt-1").creationDatetime(CREATED).studentId("student")
                .deadline(deadline).build();
    }

    @SuppressWarnings("unchecked")
    private static RecordedAttemptDeadlineAdapter adapterWith(MockAttemptDeadlineAdapter mocked) {
        ObjectProvider<MockAttemptDeadlineAdapter> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(mocked);
        return new RecordedAttemptDeadlineAdapter(provider);
    }

    private static MockAttemptDeadlineAdapter mocked(Optional<Instant> moved) {
        MockAttemptDeadlineAdapter mocked = mock(MockAttemptDeadlineAdapter.class);
        when(mocked.overrideOf("attempt-1")).thenReturn(moved);
        when(mocked.deadlineOf(any())).thenReturn(Optional.of(MOCKED));
        return mocked;
    }

    @Test
    void theDeadlineMotorSentIsTheDeadline() {
        assertThat(adapterWith(null).deadlineOf(attempt(FROM_MOTOR))).contains(FROM_MOTOR);
        assertThat(adapterWith(mocked(Optional.empty())).deadlineOf(attempt(FROM_MOTOR))).contains(FROM_MOTOR);
    }

    @Test
    void withoutADeadlineFromMotorTheMocksFallBackToTheMockedOne() {
        assertThat(adapterWith(mocked(Optional.empty())).deadlineOf(attempt(null))).contains(MOCKED);
    }

    @Test
    void aDeadlineMovedOnTheDevEndpointWinsToDemonstrateAnExpiry() {
        Instant moved = CREATED.plus(Duration.ofMinutes(5));

        assertThat(adapterWith(mocked(Optional.of(moved))).deadlineOf(attempt(FROM_MOTOR))).contains(moved);
    }

    @Test
    void withoutADeadlineAndWithoutMocksTheAttemptIsUnlimited() {
        assertThat(adapterWith(null).deadlineOf(attempt(null))).isEmpty();
    }
}
