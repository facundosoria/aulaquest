package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockAttemptDeadlineAdapter;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

/**
 * The deadline of an attempt as Motor (T03) sent it when it opened the attempt
 * ({@code deadline} of {@code POST /attempts}, stored in {@code attempts.deadline}).
 *
 * <p>Motor does not send one for every attempt, so this adapter falls back: with the
 * mocks on, a deadline moved by hand on the dev endpoint wins (to demonstrate an
 * expiry), then the stored one, then the mocked one (M2). With the mocks off and
 * nothing stored the attempt is unlimited: an empty answer, never an error.
 */
@Component
@Primary
@SuppressWarnings("PMD.CommentSize")
public final class RecordedAttemptDeadlineAdapter implements AttemptDeadlinePort {

    /** The mocked deadline (M2), present only with the mocks on. */
    private final ObjectProvider<MockAttemptDeadlineAdapter> mock;

    /**
     * Creates the adapter.
     * @param mockDeadlines the mocked deadline, when the mocks are on
     */
    public RecordedAttemptDeadlineAdapter(ObjectProvider<MockAttemptDeadlineAdapter> mockDeadlines) {
        this.mock = mockDeadlines;
    }

    @Override
    public Optional<Instant> deadlineOf(AttemptEntity attempt) {
        MockAttemptDeadlineAdapter mocked = mock.getIfAvailable();
        Optional<Instant> moved = mocked == null ? Optional.empty() : mocked.overrideOf(attempt.getId());
        if (moved.isPresent()) {
            return moved;
        }
        if (attempt.getDeadline() != null) {
            return Optional.of(attempt.getDeadline());
        }
        if (mocked != null) {
            return mocked.deadlineOf(attempt);
        }
        return Optional.empty();
    }
}
