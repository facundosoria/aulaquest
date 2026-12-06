package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsentRecord;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsentValidatorPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemote;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeIssueConflictException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeviceKeyParser;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SourceRateLimiter;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The unique active slot backs the attempt lock up: a collision is retried once.
 */
class SessionExchangeServiceRetryTest {

    private static final SessionExchangeResult RESULT = new SessionExchangeResult(UUID.randomUUID(), "token",
            Instant.parse("2026-10-03T12:30:00Z"), "attempt", Instant.parse("2026-10-03T13:00:00Z"), "key", "spki", 20, new GitRemote("http://proxy", "main"),
            "student", "student@example.edu", Map.of(), "AI",
            new SessionLimits(1, 1, 1, 1), "WORKSPACE", null, true, false, "NOT_REQUIRED", null, "PRACTICE", false);

    private final SessionExchangeTransaction transaction = mock(SessionExchangeTransaction.class);

    private final SourceRateLimiter rateLimiter = mock(SourceRateLimiter.class);

    private final SessionExchangeService service = new SessionExchangeService(mock(ContractVersionPolicy.class),
            rateLimiter, new DeviceKeyParser(), mock(ConsentValidatorPort.class), transaction,
            mock(SessionEvents.class));

    private final ExchangeCommand command = new ExchangeCommand("ABCD-2345", spki(new DeviceKeyFixture()),
            UUID.randomUUID().toString(), new ConsentRecord("1", Instant.now(), "hash"), "1.0.0", "Windows 11",
            false);

    private ExchangeOutcome outcome() {
        return new ExchangeOutcome(RESULT, new ConsumedPairingCode("attempt", "student"), Optional.empty());
    }

    private static String spki(DeviceKeyFixture device) {
        byte[] prefix = java.util.HexFormat.of().parseHex("302a300506032b6570032100");
        byte[] raw = java.util.Base64.getDecoder().decode(device.publicKeyBase64());
        byte[] encoded = java.util.Arrays.copyOf(prefix, prefix.length + raw.length);
        System.arraycopy(raw, 0, encoded, prefix.length, raw.length);
        return java.util.Base64.getEncoder().encodeToString(encoded);
    }

    @Test
    void aCollisionIsRetriedOnceAndTheSecondTryWins() {
        when(transaction.open(any())).thenThrow(new DataIntegrityViolationException("active slot"))
                .thenReturn(outcome());

        assertThat(service.exchange("1.0", "10.0.0.1", command)).isEqualTo(RESULT);
        verify(transaction, times(2)).open(any());
    }

    @Test
    void aSecondCollisionAnswersARetryableConflictInsteadOfAnUnmappedError() {
        when(transaction.open(any())).thenThrow(new DataIntegrityViolationException("active slot"));

        assertThatThrownBy(() -> service.exchange("1.0", "10.0.0.1", command))
                .isInstanceOf(PairingCodeIssueConflictException.class);
        verify(transaction, times(2)).open(any());
    }

    @Test
    void aRefusalThatIsNotACollisionIsNotRetried() {
        when(transaction.open(any())).thenThrow(new PairingCodeInvalidException());

        assertThatThrownBy(() -> service.exchange("1.0", "10.0.0.1", command))
                .isInstanceOf(PairingCodeInvalidException.class);
        verify(transaction, times(1)).open(any());
    }

    @Test
    void aSuccessfulExchangeGivesItsRequestBackToTheSourceAllowance() {
        when(transaction.open(any())).thenReturn(outcome());

        service.exchange("1.0", "10.0.0.1", command);

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(rateLimiter, transaction);
        order.verify(rateLimiter).acquire("10.0.0.1");
        order.verify(transaction).open(any());
        order.verify(rateLimiter).release("10.0.0.1");
    }

    @Test
    void aFailedExchangeKeepsItsRequestCounted() {
        when(transaction.open(any())).thenThrow(new PairingCodeInvalidException());

        assertThatThrownBy(() -> service.exchange("1.0", "10.0.0.1", command))
                .isInstanceOf(PairingCodeInvalidException.class);
        verify(rateLimiter).acquire("10.0.0.1");
        verify(rateLimiter, org.mockito.Mockito.never()).release(any());
    }

    @Test
    void aReleaseThatFailsDoesNotFailTheExchange() {
        when(transaction.open(any())).thenReturn(outcome());
        org.mockito.Mockito.doThrow(new IllegalStateException("db down")).when(rateLimiter).release(any());

        assertThat(service.exchange("1.0", "10.0.0.1", command)).isEqualTo(RESULT);
    }
}
