package ar.edu.utn.frc.tup.p4.events;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

/** HU107-CA1 · HU51 (CI-54): el listener de Cursos entrega el texto intacto al handler y conserva las fallas. */
class CourseLifecycleListenerTest {
    @Test
    @DisplayName("HU107-CA1 · HU51 · CI-54: delegar el mensaje de Cursos sin alterar su JSON")
    void forwardsMessageUnchanged() {
        final CourseCohortArchivedHandler handler = mock(CourseCohortArchivedHandler.class);
        final String message = "{\"event_version\":1,\"payload\":{}}";
        new CourseLifecycleListener(handler).onMessage(message, null);
        verify(handler).handle(message, null);
        verifyNoMoreInteractions(handler);
    }

    @Test
    @DisplayName("HU107-CA1 · HU51 · CI-54: propagar fallas del handler para que Kafka pueda reintentar")
    void propagatesHandlerFailure() {
        final CourseCohortArchivedHandler handler = mock(CourseCohortArchivedHandler.class);
        final IllegalStateException failure = new IllegalStateException("falla transitoria");
        doThrow(failure).when(handler).handle("mensaje", null);
        final CourseLifecycleListener listener = new CourseLifecycleListener(handler);
        assertSame(failure, assertThrows(IllegalStateException.class, () -> listener.onMessage("mensaje", null)));
        verify(handler).handle("mensaje", null);
        verifyNoMoreInteractions(handler);
    }
}
