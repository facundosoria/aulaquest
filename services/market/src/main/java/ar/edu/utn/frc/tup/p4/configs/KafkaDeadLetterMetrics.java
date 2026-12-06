package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.core.convert.ConversionException;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.messaging.handler.invocation.MethodArgumentResolutionException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Counts the records the dead-letter recoverer publishes to
 * {@code <topic>.DLT}:
 * {@code market.kafka.dead_letters{topic, reason}}. Always registered, so
 * the series exist under the mock transport too. The tags carry no key,
 * offset or payload.
 *
 * <p>{@code reason} is {@code MALFORMED} when the cause chain (walked to
 * depth 10) holds {@link MalformedEventException} or an exception that
 * {@code DefaultErrorHandler} treats as fatal by default, and
 * {@code RETRIES_EXHAUSTED} otherwise. The {@code topic} values are the
 * names of the consumed topics, {@code accounting.events} and
 * {@code courses.events} by default: the alert selectors assume them.</p>
 */
@Component
public class KafkaDeadLetterMetrics {

    /** Records published to the dead-letter topic. */
    public static final String DEAD_LETTERS = "market.kafka.dead_letters";

    /** Reason of a record the listener could not even parse or convert. */
    public static final String MALFORMED = "MALFORMED";

    /** Reason of a record whose processing failed until the retries ended. */
    public static final String RETRIES_EXHAUSTED = "RETRIES_EXHAUSTED";

    /** Tag of the consumed topic. */
    private static final String TOPIC_TAG = "topic";

    /** Tag of the dead-letter reason. */
    private static final String REASON_TAG = "reason";

    /** Most causes inspected in one chain. */
    private static final int MAX_CAUSE_DEPTH = 10;

    /** Exceptions a record cannot recover from by retrying (fatal by default). */
    private static final List<Class<? extends Throwable>> FATAL = List.of(MalformedEventException.class,
            DeserializationException.class, MessageConversionException.class, ConversionException.class,
            MethodArgumentResolutionException.class, NoSuchMethodException.class, ClassCastException.class);

    /** Prometheus registry. */
    private final MeterRegistry meterRegistry;

    /**
     * Registers the four series at 0, by distinct consumed topic.
     *
     * @param registry metrics registry
     * @param properties messaging settings (consumed topic names)
     */
    public KafkaDeadLetterMetrics(MeterRegistry registry, MessagingProperties properties) {
        this.meterRegistry = registry;
        Set<String> topics = new TreeSet<>(List.of(properties.getTopics().getAccountingHoldsEvents(),
                properties.getTopics().getCoursesEvents()));
        for (String topic : topics) {
            meterRegistry.counter(DEAD_LETTERS, TOPIC_TAG, topic, REASON_TAG, MALFORMED);
            meterRegistry.counter(DEAD_LETTERS, TOPIC_TAG, topic, REASON_TAG, RETRIES_EXHAUSTED);
        }
    }

    /**
     * Wraps a dead-letter recoverer so each record it publishes counts once.
     * The count happens only after the delegate returned: a failed publish
     * propagates and is not counted, and the recoverer's outcome is never
     * changed.
     *
     * @param delegate the recoverer that publishes to the DLT
     * @return the recoverer that also counts
     */
    public ConsumerRecordRecoverer wrap(ConsumerRecordRecoverer delegate) {
        return (record, exception) -> {
            delegate.accept(record, exception);
            meterRegistry.counter(DEAD_LETTERS, TOPIC_TAG, record.topic(), REASON_TAG, reasonOf(exception))
                    .increment();
        };
    }

    private static String reasonOf(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (isFatal(current)) {
                return MALFORMED;
            }
            current = current.getCause();
        }
        return RETRIES_EXHAUSTED;
    }

    private static boolean isFatal(Throwable candidate) {
        return FATAL.stream().anyMatch(type -> type.isInstance(candidate));
    }
}
