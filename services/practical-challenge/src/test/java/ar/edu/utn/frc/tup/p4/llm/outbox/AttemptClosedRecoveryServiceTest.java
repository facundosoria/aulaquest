package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.time.Instant;
import java.util.Optional;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AttemptClosedRecoveryServiceTest {
    @Mock private AttemptJpaRepository attempts;
    @Mock private AttemptClosedOutboxService outbox;
    private AttemptClosedRecoveryService service;

    @BeforeEach
    void setup() {
        service = new AttemptClosedRecoveryService(attempts, outbox);
    }

    @Test
    void recoversTheLockedFrozenEntityWithoutChangingItsSubmission() {
        var attempt = AttemptEntity.builder().id("attempt").submissionDatetime(Instant.EPOCH).build();
        when(attempts.findByIdForUpdate("attempt")).thenReturn(Optional.of(attempt));
        service.recover("attempt");
        verify(outbox).enqueue(attempt);
        verify(attempts).findByIdForUpdate("attempt");
    }

    @Test
    void skipsAnActiveCandidateAndOneThatNoLongerExists() {
        when(attempts.findByIdForUpdate("active")).thenReturn(Optional.of(AttemptEntity.builder().id("active").build()));
        when(attempts.findByIdForUpdate("deleted")).thenReturn(Optional.empty());
        service.recover("active");
        service.recover("deleted");
        verifyNoInteractions(outbox);
    }
}
