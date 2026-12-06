package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Guards that a missing broker never takes the whole service down. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class KafkaListenerBootstrapTest {

    @Mock
    private KafkaListenerEndpointRegistry registry;

    @Mock
    private MessageListenerContainer container;

    private KafkaListenerBootstrap bootstrapWith(boolean autoStartup) {
        KafkaIntegrationProperties properties = new KafkaIntegrationProperties();
        properties.setListenerAutoStartup(autoStartup);
        when(registry.getListenerContainers()).thenReturn(List.of(container));
        return new KafkaListenerBootstrap(registry, properties);
    }

    @Test
    void startsTheListenersWhenConsumingIsEnabled() {
        bootstrapWith(true).startListeners();

        verify(container).start();
    }

    @Test
    void leavesThemStoppedWhenConsumingIsDisabled() {
        bootstrapWith(false).startListeners();

        verify(container, never()).start();
    }

    @Test
    void survivesABrokerThatDoesNotResolve() {
        KafkaListenerBootstrap bootstrap = bootstrapWith(true);
        doThrow(new IllegalStateException("No resolvable bootstrap urls"))
                .when(container).start();

        assertDoesNotThrow(bootstrap::startListeners);
    }
}
