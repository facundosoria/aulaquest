package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.reporting.consumers.IngestionListenerProbe.ListenerState;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionConnectionState;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.MessageListenerContainer;

import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@Tag("unit")
class IngestionListenerProbeTest {

    private static final String GROUP = "tema-12-backoffice-group";

    @Mock
    private KafkaListenerEndpointRegistry registry;

    private static MessageListenerContainer container(String group, String topic, boolean running,
            Collection<TopicPartition> assigned) {
        MessageListenerContainer container = mock(MessageListenerContainer.class);
        lenient().when(container.getGroupId()).thenReturn(group);
        lenient().when(container.getContainerProperties()).thenReturn(new ContainerProperties(topic));
        lenient().when(container.isRunning()).thenReturn(running);
        lenient().when(container.getAssignedPartitions()).thenReturn(assigned);
        return container;
    }

    @Test
    @DisplayName("A running listener holding partitions of the topic is CONNECTED with their count")
    void stateOf_runningWithPartitions_isConnected() {
        // GIVEN
        MessageListenerContainer container = container(GROUP, "courses.events", true,
                List.of(new TopicPartition("courses.events", 0), new TopicPartition("courses.events", 1)));
        when(registry.getListenerContainers()).thenReturn(List.of(container));

        // WHEN
        ListenerState state = new IngestionListenerProbe(registry, GROUP).stateOf("courses.events");

        // THEN
        assertEquals(IngestionConnectionState.CONNECTED, state.state());
        assertEquals(2, state.assignedPartitions());
    }

    @Test
    @DisplayName("A running listener without partitions is NO_PARTITIONS")
    void stateOf_runningWithoutPartitions_isNoPartitions() {
        // GIVEN
        MessageListenerContainer container = container(GROUP, "roadmap.events", true, List.of());
        when(registry.getListenerContainers()).thenReturn(List.of(container));

        // WHEN / THEN
        assertEquals(IngestionConnectionState.NO_PARTITIONS,
                new IngestionListenerProbe(registry, GROUP).stateOf("roadmap.events").state());
    }

    @Test
    @DisplayName("Partitions not yet reported (null) count as none")
    void stateOf_nullAssignment_isNoPartitions() {
        // GIVEN
        MessageListenerContainer container = container(GROUP, "llm.events", true, null);
        when(registry.getListenerContainers()).thenReturn(List.of(container));

        // WHEN / THEN
        assertEquals(IngestionConnectionState.NO_PARTITIONS,
                new IngestionListenerProbe(registry, GROUP).stateOf("llm.events").state());
    }

    @Test
    @DisplayName("A listener that is not running is STOPPED")
    void stateOf_stopped_isStopped() {
        // GIVEN
        MessageListenerContainer container = container(GROUP, "courses.events", false,
                List.of(new TopicPartition("courses.events", 0)));
        when(registry.getListenerContainers()).thenReturn(List.of(container));

        // WHEN / THEN
        assertEquals(IngestionConnectionState.STOPPED,
                new IngestionListenerProbe(registry, GROUP).stateOf("courses.events").state());
    }

    @Test
    @DisplayName("A listener of another group on the same topic does not count: NO_LISTENER")
    void stateOf_otherGroupOnly_isNoListener() {
        // GIVEN
        MessageListenerContainer container = container("tema-12-backoffice-catalog-group",
                "courses.events", true, List.of(new TopicPartition("courses.events", 0)));
        when(registry.getListenerContainers()).thenReturn(List.of(container));

        // WHEN / THEN
        assertEquals(IngestionConnectionState.NO_LISTENER,
                new IngestionListenerProbe(registry, GROUP).stateOf("courses.events").state());
    }

    @Test
    @DisplayName("Partitions of another topic held by the same listener are not counted")
    void stateOf_partitionsOfOtherTopic_areNotCounted() {
        // GIVEN
        MessageListenerContainer container = container(GROUP, "courses.events", true,
                List.of(new TopicPartition("challenges.events", 0)));
        when(registry.getListenerContainers()).thenReturn(List.of(container));

        // WHEN / THEN
        assertEquals(IngestionConnectionState.NO_PARTITIONS,
                new IngestionListenerProbe(registry, GROUP).stateOf("courses.events").state());
    }
}
