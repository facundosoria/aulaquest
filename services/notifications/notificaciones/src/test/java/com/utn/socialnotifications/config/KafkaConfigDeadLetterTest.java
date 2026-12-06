package com.utn.socialnotifications.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.security.MissingEventOrganizationException;
import com.utn.socialnotifications.notifications.dlt.DeadLetterAuditService;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.SendResult;

/** Where a failed record lands, what the audit keeps of it, and the factories around the consumers. */
class KafkaConfigDeadLetterTest {

    private final KafkaConfig config = new KafkaConfig();
    private KafkaTemplate<String, String> template;
    private final DeadLetterTopicResolver resolver = mock(DeadLetterTopicResolver.class);
    private final DeadLetterAuditService audit = mock(DeadLetterAuditService.class);

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        template = mock(KafkaTemplate.class);
        when(resolver.resolveFor("chat.events")).thenReturn("chat.events.DLT");
        final RecordMetadata metadata = new RecordMetadata(new TopicPartition("chat.events.DLT", 1), 0L, 0, 0L, 0, 0);
        when(template.send(any(ProducerRecord.class))).thenAnswer(invocation -> CompletableFuture.completedFuture(
                new SendResult<>(invocation.getArgument(0), metadata)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aFatalRecordGoesToItsDeadLetterTopicAndIsAudited() {
        final DefaultErrorHandler handler = config.kafkaErrorHandler(template, resolver, audit);

        handler.handleOne(fatal(), record("k", "{}"), mock(Consumer.class), mock(MessageListenerContainer.class));

        final ArgumentCaptor<ProducerRecord<String, String>> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(template).send(sent.capture());
        assertThat(sent.getValue().topic()).isEqualTo("chat.events.DLT");
        verify(audit).record(eq("chat.events"), eq(1), eq(7L), eq("k"), eq("{}"), any(), eq(true));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aRecordWithoutKeyOrValueIsAuditedAsSuch() {
        final DefaultErrorHandler handler = config.kafkaErrorHandler(template, resolver, audit);

        handler.handleOne(fatal(), record(null, null), mock(Consumer.class), mock(MessageListenerContainer.class));

        verify(audit).record(eq("chat.events"), anyInt(), anyLong(), isNull(), isNull(), any(), anyBoolean());
    }

    @Test
    @SuppressWarnings("unchecked")
    void withoutAnAuditTheRecordIsStillDeadLettered() {
        final DefaultErrorHandler handler = config.kafkaErrorHandler(template, resolver, null);

        handler.handleOne(fatal(), record("k", "{}"), mock(Consumer.class), mock(MessageListenerContainer.class));

        verify(template).send(any(ProducerRecord.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void courseGroupPostsHaveTheirOwnFactoryThatDeadLettersToo() {
        final ConsumerFactory<String, String> consumers = config.consumerFactory("localhost:9094");

        final ConcurrentKafkaListenerContainerFactory<String, String> factory =
                config.externalGroupListenerContainerFactory(consumers, template, resolver, audit);

        assertThat(factory.getContainerProperties().getAckMode()).isEqualTo(ContainerProperties.AckMode.MANUAL);
    }

    @Test
    void theConsumersCommitByHandAndStartFromTheBeginning() {
        final Map<String, Object> properties =
                ((DefaultKafkaConsumerFactory<String, String>) config.consumerFactory("localhost:9094"))
                        .getConfigurationProperties();

        assertThat(properties).containsEntry(ConsumerConfig.GROUP_ID_CONFIG, KafkaConfig.GROUP_ID)
                .containsEntry(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false)
                .containsEntry(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    }

    @Test
    void theTemplateUsesTheProducerFactory() {
        assertThat(config.kafkaTemplate(config.producerFactory("localhost:9094", 1000L, 2000, 3000))
                .getProducerFactory()).isNotNull();
    }

    private static ListenerExecutionFailedException fatal() {
        return new ListenerExecutionFailedException("failed", new MissingEventOrganizationException());
    }

    private static ConsumerRecord<String, String> record(final String key, final String value) {
        return new ConsumerRecord<>("chat.events", 1, 7L, key, value);
    }
}
