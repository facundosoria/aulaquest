package ar.edu.utn.frc.tup.p4.listeners;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the precondition of the parameter catalog event (tpi-market#273,
 * sections 3 and 7): {@code PARAMETER_CATALOG_DECLARED} travels on
 * {@code market.events} keyed {@code T09_MARKET}, which is not a course id,
 * so no Mercado consumer may read {@code market.events} and take its key as
 * a business id. Today Mercado only publishes there.
 */
@DisplayName("market.events: Mercado has no consumer that could misread the catalog key")
class MarketEventsConsumersTest {

    private static final String BASE_PACKAGE = "ar.edu.utn.frc.tup.p4";
    private static final List<String> MARKET_TOPIC_REFERENCES = List.of(
            "market.events", "topics.market-events", "topics.order-events");

    @Test
    @DisplayName("no @KafkaListener subscribes to market.events or to the order events topic")
    void noKafkaListenerReadsMarketEvents() throws ClassNotFoundException {
        // The listeners exist only under the kafka transport; the scanner evaluates their conditions.
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false,
                new MockEnvironment().withProperty("market.messaging.transport", "kafka"));
        scanner.addIncludeFilter(new AnnotationTypeFilter(Component.class));

        List<String> topics = new ArrayList<>();
        for (BeanDefinition definition : scanner.findCandidateComponents(BASE_PACKAGE)) {
            Class<?> type = Class.forName(definition.getBeanClassName());
            if (isTestClass(type)) {
                continue;
            }
            for (Method method : type.getDeclaredMethods()) {
                KafkaListener listener = method.getAnnotation(KafkaListener.class);
                if (listener != null) {
                    topics.addAll(Arrays.asList(listener.topics()));
                }
            }
        }

        assertThat(topics).as("subscribed topics").contains(
                "${market.messaging.topics.accounting-holds-events}",
                "${market.messaging.topics.courses-events}");
        assertThat(topics).noneMatch(topic -> MARKET_TOPIC_REFERENCES.stream().anyMatch(topic::contains));
    }

    /**
     * Fakes of other services in the Kafka integration tests (the fake
     * Accounting reads {@code market.events}, filtering by
     * {@code event_type}) are not Mercado consumers.
     */
    private static boolean isTestClass(Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation().getPath().contains("test-classes");
    }
}
