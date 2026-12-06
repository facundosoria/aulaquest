package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionConnectionState;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;

// Only the containers of the ingestion group count: the parameter catalog
// consumer reads some of the same topics with a group of its own.
/**
 * Reads the state of the reporting ingestion listeners in this instance
 * (ingestion monitor): whether one reads a topic, runs and holds partitions
 * of it, so a quiet topic can be told apart from one nobody is reading.
 */
@Component
public class IngestionListenerProbe {

    /** Registry of every @KafkaListener container. */
    private final KafkaListenerEndpointRegistry registry;

    /** Group of the reporting ingestion consumers. */
    private final String ingestionGroupId;

    /**
     * Creates the probe.
     *
     * @param listenerRegistry registry of every @KafkaListener container
     * @param groupId value of {@code ingestion.consumer.group-id}
     */
    public IngestionListenerProbe(KafkaListenerEndpointRegistry listenerRegistry,
            @Value("${ingestion.consumer.group-id}") String groupId) {
        this.registry = listenerRegistry;
        this.ingestionGroupId = groupId;
    }

    // A running container that holds partitions wins over the others; a
    // running one without partitions over a stopped one.
    /**
     * State of the ingestion listener of a topic.
     *
     * @param topic topic of the source
     * @return its state; NO_LISTENER when no ingestion container reads it
     */
    public ListenerState stateOf(String topic) {
        List<MessageListenerContainer> containers = registry.getListenerContainers().stream()
                .filter(container -> ingestionGroupId.equals(container.getGroupId()))
                .filter(container -> readsTopic(container, topic))
                .toList();
        if (containers.isEmpty()) {
            return new ListenerState(IngestionConnectionState.NO_LISTENER, 0);
        }
        int partitions = 0;
        boolean running = false;
        for (MessageListenerContainer container : containers) {
            if (container.isRunning()) {
                running = true;
                partitions += partitionsOf(container, topic);
            }
        }
        if (!running) {
            return new ListenerState(IngestionConnectionState.STOPPED, 0);
        }
        return partitions > 0
                ? new ListenerState(IngestionConnectionState.CONNECTED, partitions)
                : new ListenerState(IngestionConnectionState.NO_PARTITIONS, 0);
    }

    private static boolean readsTopic(MessageListenerContainer container, String topic) {
        String[] topics = container.getContainerProperties().getTopics();
        return topics != null && Arrays.asList(topics).contains(topic);
    }

    private static int partitionsOf(MessageListenerContainer container, String topic) {
        Collection<TopicPartition> assigned = container.getAssignedPartitions();
        if (assigned == null) {
            return 0;
        }
        return (int) assigned.stream().filter(partition -> topic.equals(partition.topic())).count();
    }

    /**
     * State of the listener of one topic in this instance.
     *
     * @param state connection state
     * @param assignedPartitions partitions of the topic it holds
     */
    public record ListenerState(IngestionConnectionState state, int assignedPartitions) {
    }
}
