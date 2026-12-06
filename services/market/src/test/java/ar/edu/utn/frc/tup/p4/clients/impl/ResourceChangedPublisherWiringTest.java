package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.ResourceChangedPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Wiring of {@link ResourceChangedPublisher} per transport (tpi-market#445):
 * the context starts with both, the mock decorator wins under {@code mock}
 * (and when the property is missing), and only the outbox bean exists under
 * {@code kafka}.
 */
@DisplayName("ResourceChangedPublisher wiring per transport")
class ResourceChangedPublisherWiringTest {

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withBean(OutboxWriter.class, () -> mock(OutboxWriter.class))
                .withBean(LoopbackDispatcher.class, () -> mock(LoopbackDispatcher.class))
                .withBean(OutboxEventRepository.class, () -> mock(OutboxEventRepository.class))
                .withBean(TransactionTemplate.class, () -> mock(TransactionTemplate.class))
                .withUserConfiguration(MessagingProperties.class, OutboxResourceChangedPublisher.class,
                        MockResourceChangedPublisher.class);
    }

    @Test
    @DisplayName("mock transport: the port resolves to the mock decorator")
    void mockTransport_resolvesToMock() {
        runner().withPropertyValues("market.messaging.transport=mock").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(ResourceChangedPublisher.class))
                    .isInstanceOf(MockResourceChangedPublisher.class);
        });
    }

    @Test
    @DisplayName("no transport property: the mock decorator is the default")
    void missingTransport_resolvesToMock() {
        runner().run(context -> assertThat(context.getBean(ResourceChangedPublisher.class))
                .isInstanceOf(MockResourceChangedPublisher.class));
    }

    @Test
    @DisplayName("kafka transport: the port resolves to the outbox publisher, without the mock")
    void kafkaTransport_resolvesToOutbox() {
        runner().withPropertyValues("market.messaging.transport=kafka").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(MockResourceChangedPublisher.class);
            assertThat(context.getBean(ResourceChangedPublisher.class))
                    .isInstanceOf(OutboxResourceChangedPublisher.class);
        });
    }
}
