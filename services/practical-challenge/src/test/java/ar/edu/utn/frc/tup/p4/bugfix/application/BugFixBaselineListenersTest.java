package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.workspace.application.TemplateCommittedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class BugFixBaselineListenersTest {

    @Mock
    private BugFixBaselineService service;

    @InjectMocks
    private BugFixBaselineListeners listeners;

    @Test
    void requestsARunWhenATemplateIsSaved() {
        listeners.onTemplateCommitted(new TemplateCommittedEvent("challenge-1"));

        verify(service).requestFor("challenge-1");
    }

    @Test
    void startsARequestedRun() {
        listeners.onRequested(new BugFixBaselineRequested("run-1"));

        verify(service).dispatch("run-1");
    }

    @Test
    void neverLetsAFailureReachTheSave() {
        doThrow(new IllegalStateException("db down")).when(service).requestFor("challenge-1");
        doThrow(new IllegalStateException("db down")).when(service).dispatch("run-1");

        assertThatCode(() -> listeners.onTemplateCommitted(new TemplateCommittedEvent("challenge-1")))
                .doesNotThrowAnyException();
        assertThatCode(() -> listeners.onRequested(new BugFixBaselineRequested("run-1"))).doesNotThrowAnyException();
    }
}
