package ar.edu.utn.frc.tup.p4.events;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Con el publicador encendido el contexto arranca: Spring encuentra un
 * {@code KafkaTemplate<String, String>} en la configuracion automatica de Kafka.
 * No hay broker: la tabla esta vacia, asi que la primera vuelta no manda nada.
 */
@SpringBootTest(properties = {
    "app.events.publisher.enabled=true",
    "app.events.publisher.fixed-delay=PT24H"
})
class OutboxEventPublisherWiringTest {

    @Autowired
    private ApplicationContext context;

    @Test
    @DisplayName("enabled, the publisher bean exists and the context starts")
    void publisherIsWired() {
        assertThat(context.getBeansOfType(OutboxEventPublisher.class)).hasSize(1);
    }
}
