package ar.edu.utn.frc.tup.p4.usersservice.users.courses;

import ar.edu.utn.frc.tup.p4.usersservice.auth.store.EphemeralTokenService;
import ar.edu.utn.frc.tup.p4.usersservice.shared.events.ParameterCatalog;
import ar.edu.utn.frc.tup.p4.usersservice.shared.parameters.DynamicParameters;
import ar.edu.utn.frc.tup.p4.usersservice.shared.parameters.DynamicParametersFixture;
import ar.edu.utn.frc.tup.p4.usersservice.shared.parameters.IntegerParameterValue;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InvitationCodeStoreTest {

    private final EphemeralTokenService ephemeral = mock(EphemeralTokenService.class);
    private final DynamicParameters parameters = DynamicParametersFixture.defaults();
    private final InvitationCodeStore store = new InvitationCodeStore(ephemeral, parameters);

    @Test
    void aMissingCounterReadsAsZero() {
        when(ephemeral.find("invitacion-intentos:platform:usuario36@example.com")).thenReturn(Optional.empty());

        assertThat(store.attempts("usuario36@example.com")).isZero();
    }

    @Test
    void aNonNumericCounterReadsAsZero() {
        when(ephemeral.find("invitacion-intentos:platform:usuario36@example.com")).thenReturn(Optional.of("not-a-number"));

        assertThat(store.attempts("usuario36@example.com")).isZero();
    }

    @Test
    void recordAttemptIncrementsAtomicallyWithTheInvitationWindow() {
        when(ephemeral.increment("invitacion-intentos:platform:usuario36@example.com", Duration.ofDays(7))).thenReturn(3L);

        assertThat(store.recordAttempt("usuario36@example.com")).hasValue(3L);
        verify(ephemeral, never()).find(anyString());
        verify(ephemeral, never()).save(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void theAttemptsCounterLivesAsLongAsTheInvitationBackofficeSets() {
        parameters.reconcile(ParameterCatalog.REGISTRATION_INVITATION_TTL_DAYS, new IntegerParameterValue(10, 2));
        when(ephemeral.increment("invitacion-intentos:platform:usuario36@example.com", Duration.ofDays(10))).thenReturn(1L);

        assertThat(store.recordAttempt("usuario36@example.com")).hasValue(1L);
    }

    @Test
    void recordAttemptReturnsEmptyWhenRedisIsDown() {
        when(ephemeral.increment(anyString(), any(Duration.class))).thenThrow(new RuntimeException("redis down"));

        assertThatCode(() -> store.recordAttempt("usuario36@example.com")).doesNotThrowAnyException();
        assertThat(store.recordAttempt("usuario36@example.com")).isEmpty();
    }

    @Test
    void refundAttemptDecrementsTheCounter() {
        store.refundAttempt("usuario36@example.com");

        verify(ephemeral).decrement("invitacion-intentos:platform:usuario36@example.com");
    }

    @Test
    void aRefundFailureDoesNotEscape() {
        when(ephemeral.decrement(anyString())).thenThrow(new RuntimeException("redis down"));

        assertThatCode(() -> store.refundAttempt("usuario36@example.com")).doesNotThrowAnyException();
    }
}
