package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit tests for {@link PairingCodeStore} with mocked repository and hasher. */
@ExtendWith(MockitoExtension.class)
class PairingCodeStoreTest {

    private static final String ATTEMPT_ID = "attempt-1";
    private static final String STUDENT_ID = "student-1";
    private static final String CODE = "ABCD1234";
    private static final String CODE_HASH = "hashed-code";
    private static final Instant NOW = Instant.parse("2024-01-01T00:00:00Z");
    private static final Instant EXPIRES = NOW.plusSeconds(300);

    @Mock
    private PairingCodeJpaRepository codes;

    @Mock
    private PairingCodeHasher hasher;

    @InjectMocks
    private PairingCodeStore store;

    @Test
    void countIssuedSinceDelegatesToRepository() {
        when(codes.countByAttemptIdAndCreatedAtAfter(ATTEMPT_ID, NOW)).thenReturn(5L);

        var count = store.countIssuedSince(ATTEMPT_ID, NOW);

        assertThat(count).isEqualTo(5L);
    }

    @Test
    void oldestIssuedSinceReturnsCreatedAtWhenFound() {
        var entity = PairingCodeEntity.builder().createdAt(NOW).build();
        when(codes.findFirstByAttemptIdAndCreatedAtAfterOrderByCreatedAtAsc(ATTEMPT_ID, NOW))
                .thenReturn(Optional.of(entity));

        var result = store.oldestIssuedSince(ATTEMPT_ID, NOW);

        assertThat(result).contains(NOW);
    }

    @Test
    void oldestIssuedSinceReturnsEmptyWhenNotFound() {
        when(codes.findFirstByAttemptIdAndCreatedAtAfterOrderByCreatedAtAsc(ATTEMPT_ID, NOW))
                .thenReturn(Optional.empty());

        var result = store.oldestIssuedSince(ATTEMPT_ID, NOW);

        assertThat(result).isEmpty();
    }

    @Test
    void storeReplacingLiveSavesWhenNoHashCollision() {
        when(hasher.hash(CODE)).thenReturn(CODE_HASH);
        when(codes.existsByCodeHash(CODE_HASH)).thenReturn(false);

        var stored = store.storeReplacingLive(ATTEMPT_ID, STUDENT_ID, CODE, NOW, EXPIRES);

        assertThat(stored).isTrue();
        verify(codes).invalidateLive(ATTEMPT_ID, NOW);
        verify(codes).saveAndFlush(any(PairingCodeEntity.class));
    }

    @Test
    void storeReplacingLiveReturnsFalseOnHashCollision() {
        when(hasher.hash(CODE)).thenReturn(CODE_HASH);
        when(codes.existsByCodeHash(CODE_HASH)).thenReturn(true);

        var stored = store.storeReplacingLive(ATTEMPT_ID, STUDENT_ID, CODE, NOW, EXPIRES);

        assertThat(stored).isFalse();
        verify(codes, never()).saveAndFlush(any());
    }

    @Test
    void consumeReturnsCodeWhenConsumed() {
        when(hasher.hash(CODE)).thenReturn(CODE_HASH);
        when(codes.consume(CODE_HASH, NOW)).thenReturn(1);
        when(codes.findByCodeHash(CODE_HASH))
                .thenReturn(Optional.of(PairingCodeEntity.builder().build()));

        var result = store.consume(CODE, NOW);

        assertThat(result).isPresent();
    }

    @Test
    void consumeReturnsEmptyWhenNotConsumed() {
        when(hasher.hash(CODE)).thenReturn(CODE_HASH);
        when(codes.consume(CODE_HASH, NOW)).thenReturn(0);

        var result = store.consume(CODE, NOW);

        assertThat(result).isEmpty();
    }

    @Test
    void consumeReturnsEmptyWhenHashNotFound() {
        when(hasher.hash(CODE)).thenReturn(CODE_HASH);
        when(codes.consume(CODE_HASH, NOW)).thenReturn(0);

        var result = store.consume(CODE, NOW);

        assertThat(result).isEmpty();
    }
}
