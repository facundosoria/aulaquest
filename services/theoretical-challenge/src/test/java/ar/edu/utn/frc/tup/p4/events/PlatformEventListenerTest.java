package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

/** HU66 CA1: entregar el texto intacto al handler y conservar fallas para el reintento. */
class PlatformEventListenerTest {
    @Test
    @DisplayName("HU66 CA1: delegar el mensaje sin alterar su JSON")
    void forwardsMessageUnchanged() {
        final AttemptExpiredHandler handler = mock(AttemptExpiredHandler.class);
        final String message = "{\"event_version\":1,\"payload\":{}}";
        new PlatformEventListener(handler, mock(ChallengeArchivedHandler.class)).onMessage(message, null);
        verify(handler).handle(message, null);
        verifyNoMoreInteractions(handler);
    }

    @Test
    @DisplayName("HU112: el header organization_id viaja al handler junto con el sobre")
    void forwardsTheOrganizationHeader() {
        final AttemptExpiredHandler handler = mock(AttemptExpiredHandler.class);
        new PlatformEventListener(handler, mock(ChallengeArchivedHandler.class))
                .onMessage("{}", TestOrganizations.PRIMARY.toString());
        verify(handler).handle("{}", TestOrganizations.PRIMARY.toString());
        verifyNoMoreInteractions(handler);
    }

    @Test
    @DisplayName("HU66 CA1: propagar fallas del handler para que Kafka pueda reintentar")
    void propagatesHandlerFailure() {
        final AttemptExpiredHandler handler = mock(AttemptExpiredHandler.class);
        final IllegalStateException failure = new IllegalStateException("falla transitoria");
        doThrow(failure).when(handler).handle("mensaje", null);
        final PlatformEventListener listener = new PlatformEventListener(handler, mock(ChallengeArchivedHandler.class));
        assertSame(failure, assertThrows(IllegalStateException.class, () -> listener.onMessage("mensaje", null)));
        verify(handler).handle("mensaje", null);
        verifyNoMoreInteractions(handler);
    }
}
